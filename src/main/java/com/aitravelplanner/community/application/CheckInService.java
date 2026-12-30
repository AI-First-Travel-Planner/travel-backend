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
import com.aitravelplanner.media.application.MediaService;
import com.aitravelplanner.media.domain.MediaKind;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place.Coordinates;
import com.aitravelplanner.place.domain.GeoDistance;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Đăng, sửa, xoá bài check-in ({@code community-api.md} v0.3 §2.12, TASK-187). Khoá theo thứ tự người đăng hoặc bài →
 * ảnh theo id. Vị trí chỉ dùng để tính "đã xác thực", không lưu, không ghi log.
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
    private final TransactionTemplate tx;
    private final Clock clock;

    public CheckInService(CheckInRepository checkIns, CheckInQueryService queries, PlaceService places,
                          MediaService media, TransactionTemplate tx, Clock clock) {
        this.checkIns = checkIns;
        this.queries = queries;
        this.places = places;
        this.media = media;
        this.tx = tx;
        this.clock = clock;
    }

    /** Trường của body đăng bài, chưa kiểm. */
    public record NewFields(JsonNode placeId, JsonNode mediaIds, JsonNode story, JsonNode ratings, JsonNode costVnd,
                            JsonNode visibility, JsonNode visitedOn, JsonNode location) {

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
        in.rejectIfAny();

        Place place = places.activePlace(placeId)
                .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_PLACE_NOT_FOUND));
        requireFoodRatingAllowed(ratings, place);
        boolean verified = visitedOn.equals(today) && location != null && place.coordinates() != null
                && GeoDistance.meters(location, place.coordinates()) <= VERIFIED_WITHIN_METERS;
        return tx.execute(s -> {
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
                    visibility, verified, visitedOn, 1, now, now);
            insert(row);
            checkIns.replacePhotos(row.id(), photos);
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
            Row old = checkIns.lockOwned(id, author.id())
                    .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND));
            if (old.version() != version) {
                throw new ApiException(ErrorCode.COMMUNITY_POST_VERSION_CONFLICT,
                        Map.of(DETAIL_CURRENT_VERSION, old.version()));
            }
            if (ratings.food() != null) {
                requireFoodRatingAllowed(ratings, places.placesById(List.of(old.destinationId())).get(old.placeId()));
            }
            Instant now = now();
            checkIns.update(new Row(old.id(), old.ownerId(), old.placeId(), old.destinationId(),
                    f.story() == null ? old.story() : story, f.ratings() == null ? old.ratings() : ratings,
                    f.costVnd() == null ? old.costVnd() : cost, visibility == null ? old.visibility() : visibility,
                    old.isVerified(), old.visitedOn(), old.version() + 1, old.createdAt(), now));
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
            checkIns.lockOwned(id, author.id())
                    .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND));
            Instant now = now();
            checkIns.photosOf(List.of(id)).getOrDefault(id, List.of()).stream().sorted()
                    .forEach(m -> media.release(m, now));
            checkIns.delete(id);
            return now;
        });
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
