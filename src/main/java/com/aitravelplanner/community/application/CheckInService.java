package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.common.time.ClockConfig;
import com.aitravelplanner.community.domain.CheckIn;
import com.aitravelplanner.community.domain.CheckInVisibility;
import com.aitravelplanner.community.domain.FourRatings;
import com.aitravelplanner.community.persistence.CheckInRepository;
import com.aitravelplanner.community.persistence.CheckInRepository.Row;
import com.aitravelplanner.expense.application.CheckInExpenses;
import com.aitravelplanner.expense.domain.ExpenseCategory;
import com.aitravelplanner.media.application.MediaService;
import com.aitravelplanner.media.domain.MediaKind;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place.Coordinates;
import com.aitravelplanner.place.domain.GeoDistance;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.trip.application.TripService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Đăng, sửa, xoá, gắn chuyến bài check-in ({@code community-api.md} v0.6 §2.12, TASK-187, 220). Khoá theo thứ tự chuyến
 * theo id → người đăng hoặc bài → ảnh theo id; xoá chuyến cũng khoá chuyến trước bài. Vị trí chỉ dùng để
 * tính "đã xác thực", không lưu, không ghi log.
 */
@Service
public class CheckInService {

    static final int VERIFIED_WITHIN_METERS = 1000;
    /** ⏳ CQ-CM-07. */
    static final int MAX_PER_DAY = 20;
    static final String DETAIL_CURRENT_VERSION = "currentVersion";
    private static final Set<ErrorCode> TEMPORARY = Set.of(ErrorCode.MEDIA_NOT_READY, ErrorCode.COMMON_RATE_LIMITED);
    private static final String FOREIGN_KEY_VIOLATION = "23503";

    private final CheckInRepository checkIns;
    private final CheckInQueryService queries;
    private final PlaceService places;
    private final MediaService media;
    private final TripService trips;
    private final CheckInExpenses expenses;
    private final TransactionTemplate tx;
    private final Clock clock;

    public CheckInService(CheckInRepository checkIns, CheckInQueryService queries, PlaceService places,
                          MediaService media, TripService trips, CheckInExpenses expenses, TransactionTemplate tx,
                          Clock clock) {
        this.checkIns = checkIns;
        this.queries = queries;
        this.places = places;
        this.media = media;
        this.trips = trips;
        this.expenses = expenses;
        this.tx = tx;
        this.clock = clock;
    }

    /** Trường của body đăng bài, chưa kiểm. */
    public record NewFields(JsonNode placeId, JsonNode mediaIds, JsonNode story, JsonNode ratings, JsonNode costVnd,
                            JsonNode visibility, JsonNode visitedOn, JsonNode location, JsonNode tripId) {

        @Override
        public String toString() {
            return "NewFields[]";
        }
    }

    /** Trường của body sửa bài, chưa kiểm; {@code null} ⇒ không gửi, nút JSON {@code null} ⇒ xoá giá trị. */
    public record EditFields(JsonNode version, JsonNode story, JsonNode ratings, JsonNode costVnd, JsonNode visibility,
                             JsonNode mediaIds) {

        @Override
        public String toString() {
            return "EditFields[]";
        }
    }

    /** Gọi trong giao dịch của {@code Idempotency-Key}. */
    public CheckIn create(AccountRef author, NewFields f) {
        LocalDate today = LocalDate.now(clock.withZone(ClockConfig.BUSINESS_ZONE));
        CheckInInput.requirePhotoLimit(f.mediaIds());
        CheckInInput in = new CheckInInput();
        UUID placeId = in.placeId(f.placeId());
        List<UUID> photos = in.mediaIds(f.mediaIds());
        String story = in.story(f.story());
        FourRatings ratings = in.ratings(f.ratings());
        Long cost = in.costVnd(f.costVnd());
        CheckInVisibility visibility = in.visibility(f.visibility());
        LocalDate visitedOn = in.visitedOn(f.visitedOn(), today);
        Coordinates location = in.location(f.location());
        UUID tripId = in.optionalTripId(f.tripId());
        in.rejectIfAny();

        Place place = places.activePlace(placeId)
                .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_PLACE_NOT_FOUND));
        requireFoodRatingAllowed(ratings, place);
        boolean verified = visitedOn.equals(today) && location != null && place.coordinates() != null
                && GeoDistance.meters(location, place.coordinates()) <= VERIFIED_WITHIN_METERS;
        return tx.execute(s -> {
            if (tripId != null) {
                lockStarted(author, tripId, today);
            }
            checkIns.lockAuthor(author.id());
            Instant now = now();
            try {
                requireDailyRoom(author.id(), today, now);
                attach(author.id(), photos);
            } catch (ApiException e) {
                if (TEMPORARY.contains(e.code())) {
                    // community-api.md §2.12: lỗi tự hết, gọi lại cùng khoá phải chạy lại
                    IdempotencyInterceptor.doNotStoreResult();
                }
                throw e;
            }
            Row row = new Row(UuidV7.next(), author.id(), place.id(), place.destinationId(), story, ratings, cost,
                    visibility, verified, visitedOn, 1, now, now, tripId);
            insert(row);
            checkIns.replacePhotos(row.id(), photos);
            if (tripId != null) {
                expenses.add(source(row, place), cost);
            }
            return queries.view(author, row.id());
        });
    }

    /** Sửa phần được gửi khi {@code version} khớp (FR-T187-5). */
    public CheckIn edit(AccountRef author, String rawPostId, EditFields f) {
        CheckInInput.requirePhotoLimit(f.mediaIds());
        CheckInInput in = new CheckInInput();
        int version = in.version(f.version());
        String story = in.story(f.story());
        FourRatings ratings = in.ratings(f.ratings());
        Long cost = in.costVnd(f.costVnd());
        CheckInVisibility visibility = f.visibility() == null ? null : in.visibility(f.visibility());
        List<UUID> photos = f.mediaIds() == null ? null : in.mediaIds(f.mediaIds());
        in.rejectIfAny();
        UUID id = parse(rawPostId);
        return tx.execute(s -> {
            Row old = lockWithTrip(author, id);
            if (old.version() != version) {
                throw new ApiException(ErrorCode.COMMUNITY_POST_VERSION_CONFLICT,
                        Map.of(DETAIL_CURRENT_VERSION, old.version()));
            }
            if (ratings.food() != null) {
                requireFoodRatingAllowed(ratings, placeOf(old));
            }
            Instant now = now();
            checkIns.update(new Row(old.id(), old.ownerId(), old.placeId(), old.destinationId(),
                    f.story() == null ? old.story() : story, f.ratings() == null ? old.ratings() : ratings,
                    f.costVnd() == null ? old.costVnd() : cost, visibility == null ? old.visibility() : visibility,
                    old.isVerified(), old.visitedOn(), old.version() + 1, old.createdAt(), now, old.tripId()));
            if (f.costVnd() != null && old.tripId() != null) {
                expenses.costChanged(source(old, placeOf(old)), old.costVnd(), cost);
            }
            if (photos != null) {
                swapPhotos(author.id(), id, photos, now);
            }
            return queries.view(author, id);
        });
    }

    /** Xoá cứng, thôi giữ ảnh trong cùng giao dịch; trả lúc xoá (FR-T187-6). */
    public Instant delete(AccountRef author, String rawPostId) {
        UUID id = parse(rawPostId);
        return tx.execute(s -> {
            Row old = lockWithTrip(author, id);
            Instant now = now();
            if (old.tripId() != null) {
                expenses.remove(id);
            }
            checkIns.photosOf(List.of(id)).getOrDefault(id, List.of()).stream().sorted()
                    .forEach(m -> media.release(m, now));
            checkIns.delete(id);
            return now;
        });
    }

    /**
     * Gắn bài vào chuyến đã bắt đầu mà người gọi sửa được; đang gắn chuyến khác thì chuyển sang chuyến này. Đã gắn đúng
     * chuyến ⇒ không đổi gì.
     */
    public CheckIn attachTrip(AccountRef author, String rawPostId, JsonNode rawTripId) {
        CheckInInput in = new CheckInInput();
        UUID tripId = in.tripId(rawTripId);
        in.rejectIfAny();
        UUID id = parse(rawPostId);
        LocalDate today = LocalDate.now(clock.withZone(ClockConfig.BUSINESS_ZONE));
        return tx.execute(s -> {
            UUID current = checkIns.tripOf(id, author.id()).orElse(null);
            // Hai chuyến khoá theo id để hai lần chuyển ngược chiều nhau không khoá chéo.
            Stream.of(tripId, current).filter(Objects::nonNull).distinct().sorted().forEach(t -> {
                if (t.equals(tripId)) {
                    lockStarted(author, t, today);
                } else {
                    trips.lockForOwnContent(t);
                }
            });
            Row old = lockOwned(author, id, tripId, current);
            if (!tripId.equals(old.tripId())) {
                if (old.tripId() != null) {
                    expenses.remove(id);
                }
                Row next = old.withTrip(tripId, now());
                checkIns.update(next);
                if (next.costVnd() != null) {
                    expenses.add(source(next, placeOf(next)), next.costVnd());
                }
            }
            return queries.view(author, id);
        });
    }

    /** Gỡ bài khỏi chuyến cùng khoản chi bài đã tạo; chưa gắn ⇒ không đổi gì. */
    public CheckIn detachTrip(AccountRef author, String rawPostId) {
        UUID id = parse(rawPostId);
        return tx.execute(s -> {
            Row old = lockWithTrip(author, id);
            if (old.tripId() != null) {
                expenses.remove(id);
                checkIns.update(old.withTrip(null, now()));
            }
            return queries.view(author, id);
        });
    }

    private void lockStarted(AccountRef author, UUID tripId, LocalDate today) {
        if (trips.lockForEdit(author, tripId.toString()).startDate().isAfter(today)) {
            throw new ApiException(ErrorCode.COMMUNITY_TRIP_NOT_STARTED);
        }
    }

    /** Khoá chuyến đang gắn rồi khoá bài của {@code author}. */
    private Row lockWithTrip(AccountRef author, UUID id) {
        UUID trip = checkIns.tripOf(id, author.id()).orElse(null);
        if (trip != null) {
            trips.lockForOwnContent(trip);
        }
        return lockOwned(author, id, trip);
    }

    /** Bài vừa được gắn sang chuyến chưa khoá ⇒ báo xung đột thay vì khoá ngược thứ tự. */
    private Row lockOwned(AccountRef author, UUID id, UUID... lockedTrips) {
        Row row = checkIns.lockOwned(id, author.id())
                .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND));
        if (row.tripId() != null && Arrays.stream(lockedTrips).noneMatch(row.tripId()::equals)) {
            throw new ApiException(ErrorCode.COMMUNITY_POST_VERSION_CONFLICT,
                    Map.of(DETAIL_CURRENT_VERSION, row.version()));
        }
        return row;
    }

    private Place placeOf(Row row) {
        return queries.placesOf(List.of(row)).get(row.placeId());
    }

    /** Nơi không còn trong nguồn địa điểm ⇒ nhóm Khác, mô tả là tên nhóm. */
    private static CheckInExpenses.Source source(Row row, Place place) {
        ExpenseCategory category = place == null ? ExpenseCategory.OTHER : switch (place.type()) {
            case DINING -> ExpenseCategory.FOOD;
            case LODGING -> ExpenseCategory.LODGING;
            case ATTRACTION -> ExpenseCategory.TICKETS;
        };
        return new CheckInExpenses.Source(row.id(), row.tripId(), row.ownerId(), category,
                place == null ? category.nameVi() : place.name(), row.visitedOn());
    }

    private void insert(Row row) {
        try {
            checkIns.insert(row);
        } catch (DataIntegrityViolationException e) {
            if (e.getMostSpecificCause() instanceof SQLException sql
                    && FOREIGN_KEY_VIOLATION.equals(sql.getSQLState())) {
                // Nơi bị xoá giữa lúc kiểm và lúc ghi.
                throw new ApiException(ErrorCode.COMMUNITY_PLACE_NOT_FOUND);
            }
            throw e;
        }
    }

    private void swapPhotos(UUID author, UUID id, List<UUID> photos, Instant now) {
        List<UUID> old = checkIns.photosOf(List.of(id)).getOrDefault(id, List.of());
        attach(author, photos.stream().filter(m -> !old.contains(m)).toList());
        checkIns.replacePhotos(id, photos);
        old.stream().filter(m -> !photos.contains(m)).sorted().forEach(m -> media.release(m, now));
    }

    /** Bắt đầu giữ ảnh, khoá dòng ảnh theo id; sau khi khoá mới hỏi ảnh đã ở bài nào chưa nên hai bài không giành nhau. */
    private void attach(UUID author, List<UUID> photos) {
        photos.stream().sorted().forEach(m -> media.attach(author, m, MediaKind.CHECKIN));
        if (!checkIns.photosAmong(photos).isEmpty()) {
            throw new ApiException(ErrorCode.MEDIA_IN_USE);
        }
    }

    private void requireDailyRoom(UUID author, LocalDate today, Instant now) {
        if (checkIns.countSince(author, today.atStartOfDay(ClockConfig.BUSINESS_ZONE).toInstant()) >= MAX_PER_DAY) {
            Instant tomorrow = today.plusDays(1).atStartOfDay(ClockConfig.BUSINESS_ZONE).toInstant();
            throw new ApiException(ErrorCode.COMMON_RATE_LIMITED, Map.of(),
                    Math.max(1, Duration.between(now, tomorrow).toSeconds() + 1));
        }
    }

    private static void requireFoodRatingAllowed(FourRatings ratings, Place place) {
        if (ratings.food() != null && (place == null || place.type() != PlaceType.DINING)) {
            throw CheckInInput.error("ratings.food");
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }

    private static UUID parse(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            throw new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND);
        }
    }
}
