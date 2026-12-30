package com.aitravelplanner.trip.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.common.idempotency.IdempotencyService;
import com.aitravelplanner.common.time.ClockConfig;
import com.aitravelplanner.trip.domain.Destination;
import com.aitravelplanner.trip.domain.ItineraryMismatch;
import com.aitravelplanner.trip.domain.PlanningSummary;
import com.aitravelplanner.trip.domain.Trip;
import com.aitravelplanner.trip.persistence.TripEntity;
import com.aitravelplanner.trip.persistence.TripRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tạo, đọc, liệt kê, sửa, xoá chuyến đi (FR-BE-15, 16, 17, 18, 19). Chỉ đọc/ghi chuyến đi của tài khoản trong token (R-03).
 * Không đọc hồ sơ du lịch ở đây — giá trị hiệu lực (FR-BE-20) thuộc nhóm Luồng AI.
 */
@Service
public class TripService {

    private static final Logger log = LoggerFactory.getLogger(TripService.class);

    static final String DETAIL_CURRENT_VERSION = "currentVersion";

    private final TripRepository trips;
    private final DestinationService destinations;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final TripPlanningPort planning;
    private final TripItineraryPort itineraries;
    private final IdempotencyService idempotency;

    public TripService(TripRepository trips, DestinationService destinations, TransactionTemplate tx, Clock clock,
                       TripPlanningPort planning, TripItineraryPort itineraries, IdempotencyService idempotency) {
        this.trips = trips;
        this.destinations = destinations;
        this.planning = planning;
        this.itineraries = itineraries;
        this.idempotency = idempotency;
        this.tx = tx;
        this.clock = clock;
    }

    /** @throws ApiException {@code TRIP_VALIDATION_FAILED} kèm mọi lỗi trường; không ghi gì khi lỗi */
    public Trip create(AccountRef account, TripValidator.Input input) {
        List<Destination> catalog = destinations.all();
        Set<UUID> supported = catalog.stream().map(Destination::id).collect(Collectors.toSet());
        TripValidator.Result result = TripValidator.validate(input, supported, clock);
        if (result instanceof TripValidator.Invalid invalid) {
            throw new ApiException(ErrorCode.TRIP_VALIDATION_FAILED,
                    Map.of(ApiError.DETAIL_FIELD_ERRORS, invalid.fieldErrors()));
        }
        Trip.Draft draft = ((TripValidator.Valid) result).draft();
        Instant now = Instant.now(clock).truncatedTo(ChronoUnit.MILLIS);
        TripEntity saved = tx.execute(s -> trips.saveAndFlush(
                TripEntity.create(UuidV7.next(), account.id(), draft, ClockConfig.BUSINESS_ZONE.getId(), now)));
        log.info("Trip created tripId={}", saved.getId());
        return saved.toDomain(names(catalog));
    }

    /** {@code tripId} không phải UUID, không có, hoặc của người khác ⇒ {@code TRIP_NOT_FOUND} (R-03). */
    public Trip get(AccountRef account, String tripId) {
        UUID id = parseId(tripId);
        Map<UUID, String> names = names(destinations.all());
        return tx.execute(s -> trips.findByIdAndAccountId(id, account.id())
                .map(e -> e.toDomain(names))
                .orElseThrow(() -> new ApiException(ErrorCode.TRIP_NOT_FOUND)));
    }

    /**
     * Đọc chuyến đi và khoá dòng tới hết giao dịch của người gọi (TASK-012, BUG-005): dùng khi tạo lượt lập kế hoạch để
     * không đua với {@link #update}. Phải gọi trong giao dịch đang mở. Không có / của người khác ⇒ {@code TRIP_NOT_FOUND}.
     */
    public Trip lockForPlanning(AccountRef account, String tripId) {
        UUID id = parseId(tripId);
        Map<UUID, String> names = names(destinations.all());
        // MANDATORY: gọi ngoài giao dịch thì khoá nhả ngay khi trả về, mất bảo đảm thứ tự (review BUG-005) ⇒ báo lỗi.
        TransactionTemplate mandatory = new TransactionTemplate(java.util.Objects.requireNonNull(tx.getTransactionManager()));
        mandatory.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_MANDATORY);
        return mandatory.execute(s -> trips.lockByIdAndAccountId(id, account.id())
                .map(e -> e.toDomain(names))
                .orElseThrow(() -> new ApiException(ErrorCode.TRIP_NOT_FOUND)));
    }

    /**
     * Đọc chuyến đi với khoá chia sẻ tới hết giao dịch của người gọi (TASK-016): đọc lịch trình đi kèm không xen giữa
     * lần chọn phương án đang ghi. Phải gọi trong giao dịch đang mở. Không có / của người khác ⇒ {@code TRIP_NOT_FOUND}.
     */
    public Trip lockForRead(AccountRef account, String tripId) {
        UUID id = parseId(tripId);
        Map<UUID, String> names = names(destinations.all());
        TransactionTemplate mandatory = new TransactionTemplate(java.util.Objects.requireNonNull(tx.getTransactionManager()));
        mandatory.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_MANDATORY);
        return mandatory.execute(s -> trips.lockSharedByIdAndAccountId(id, account.id())
                .map(e -> e.toDomain(names))
                .orElseThrow(() -> new ApiException(ErrorCode.TRIP_NOT_FOUND)));
    }

    /** Mọi chuyến của tài khoản (danh sách cuộc La Cà theo chuyến, TASK-206). */
    public List<Trip> all(AccountRef account) {
        return list(account, Integer.MAX_VALUE, 0).items();
    }

    /** Một trang chuyến đi của tài khoản, sửa gần nhất trước (CQ-TR-02). */
    public Page list(AccountRef account, int limit, int offset) {
        Map<UUID, String> names = names(destinations.all());
        return tx.execute(s -> new Page(
                trips.findPageByAccountId(account.id(), limit, offset).stream().map(e -> e.toDomain(names)).toList(),
                limit, offset, trips.countByAccountId(account.id())));
    }

    /**
     * Xoá hẳn chuyến đi và điểm đến của nó (FK cascade). Không có, đã xoá, của người khác, hoặc id hỏng
     * ⇒ {@code TRIP_NOT_FOUND}, không xoá gì (R-03). Lịch trình/lượt tạo phương án nối khi có module đó (TASK-006 §11).
     * Kết quả lưu theo {@code Idempotency-Key} của chuyến mất cùng giao dịch: khoá chuyến trước, để lần ghi đang chạy hoặc
     * đã chốt xong, hoặc nhận {@code TRIP_NOT_FOUND} (TASK-171 §6.3).
     *
     * @param subject danh tính đang đăng nhập, cùng phạm vi với khoá idempotency
     * @return thời điểm xoá (UTC, mili-giây)
     */
    public Instant delete(AccountRef account, String subject, String tripId) {
        UUID id = parseId(tripId);
        tx.executeWithoutResult(s -> {
            trips.lockByIdAndAccountId(id, account.id())
                    .orElseThrow(() -> new ApiException(ErrorCode.TRIP_NOT_FOUND));
            idempotency.deleteForResource(subject, id);
            trips.deleteByIdAndAccountId(id, account.id());
        });
        log.info("Trip deleted tripId={}", id);
        return Instant.now(clock).truncatedTo(ChronoUnit.MILLIS);
    }

    /**
     * Sửa chuyến đi theo merge-patch ({@code trip-api.md} §2.5): so {@code version} ⇒ gộp ⇒ kiểm trên chuyến đi sau khi
     * sửa ⇒ lưu, trong một giao dịch. Không có / của người khác / id hỏng ⇒ {@code TRIP_NOT_FOUND}; {@code version}
     * lệch (kể cả thua cuộc khi ghi đồng thời) ⇒ {@code TRIP_VERSION_CONFLICT} + {@code currentVersion}; dữ liệu sau
     * khi sửa sai ⇒ {@code TRIP_VALIDATION_FAILED}. Huỷ lượt tạo phương án nối khi có module planner (TASK-007 §11).
     */
    public Trip update(AccountRef account, String tripId, TripPatch patch) {
        UUID id = parseId(tripId);
        List<Destination> catalog = destinations.all();
        Map<UUID, String> names = names(catalog);
        Set<UUID> supported = names.keySet();
        Trip updated;
        try {
            updated = tx.execute(s -> {
                // FOR UPDATE: không đua với chọn phương án (TASK-016 §6) — cờ lệch đọc hasItinerary trong khoá.
                TripEntity entity = trips.lockByIdAndAccountId(id, account.id())
                        .orElseThrow(() -> new ApiException(ErrorCode.TRIP_NOT_FOUND));
                if (entity.getVersion() != patch.version()) {
                    throw conflict(entity.getVersion());
                }
                Trip current = entity.toDomain(names);
                TripValidator.Result result = TripValidator.validate(patch.mergeInto(current), supported, clock,
                        patch.checksStartDate());
                if (result instanceof TripValidator.Invalid invalid) {
                    throw new ApiException(ErrorCode.TRIP_VALIDATION_FAILED,
                            Map.of(ApiError.DETAIL_FIELD_ERRORS, invalid.fieldErrors()));
                }
                Trip.Draft draft = ((TripValidator.Valid) result).draft();
                ItineraryMismatch.State mismatch = ItineraryMismatch.merge(itineraries.hasItinerary(id), current.itineraryMismatch(),
                        current.itineraryMismatchReasons(), ItineraryMismatch.reasons(current, draft));
                entity.apply(draft, mismatch, Instant.now(clock).truncatedTo(ChronoUnit.MILLIS));
                trips.flush();
                if (changesPlanningInputs(current, draft)) {
                    // Đổi ngày, điểm đến, ngân sách, số người ⇒ huỷ lượt tạo đang chạy + bỏ phương án chờ chọn,
                    // cùng giao dịch (trip-api.md §2.5, AC-BE-18.5). Giờ, sở thích, phương tiện ⏳ không huỷ (CQ-TR-04).
                    planning.cancelActive(id);
                }
                return entity.toDomain(names);
            });
        } catch (OptimisticLockingFailureException lost) {
            // Lệnh khác cùng version đã ghi trước (NFR-GD1-06): báo version hiện tại, không ghi đè.
            Integer currentVersion = tx.execute(s -> trips.findByIdAndAccountId(id, account.id())
                    .map(TripEntity::getVersion).orElse(null));
            if (currentVersion == null) {
                throw new ApiException(ErrorCode.TRIP_NOT_FOUND);
            }
            throw conflict(currentVersion);
        }
        log.info("Trip updated tripId={} version={}", id, updated.version());
        return updated;
    }

    /** {@code planning} của một chuyến đi ({@code trip-api.md} §3.4); {@code null} khi không có lượt nào chưa kết thúc. */
    public PlanningSummary planningOf(UUID tripId) {
        return tx.execute(s -> planning.planningOf(tripId).orElse(null));
    }

    /** {@code planning} của cả trang chuyến đi, một truy vấn. */
    public Map<UUID, PlanningSummary> planningOfAll(List<Trip> page) {
        if (page.isEmpty()) {
            return Map.of();
        }
        return tx.execute(s -> planning.planningOfAll(page.stream().map(Trip::id).toList()));
    }

    /** {@code hasItinerary} của một chuyến đi ({@code trip-api.md} §3.4, TASK-016). */
    public boolean hasItinerary(UUID tripId) {
        return Boolean.TRUE.equals(tx.execute(s -> itineraries.hasItinerary(tripId)));
    }

    /** Chuyến đi đã có lịch trình trong cả trang, một truy vấn. */
    public Set<UUID> withItinerary(List<Trip> page) {
        if (page.isEmpty()) {
            return Set.of();
        }
        return tx.execute(s -> itineraries.withItinerary(page.stream().map(Trip::id).toList()));
    }

    /**
     * Chọn phương án làm lịch trình ⇒ xoá cờ lệch (AC-BE-36.5). Không tăng {@code version}, không đổi
     * {@code updatedAt} của chuyến đi. Gọi trong giao dịch đang giữ khoá chuyến đi ({@link #lockForPlanning}).
     */
    public void clearItineraryMismatch(UUID tripId) {
        TransactionTemplate mandatory = new TransactionTemplate(java.util.Objects.requireNonNull(tx.getTransactionManager()));
        mandatory.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_MANDATORY);
        mandatory.executeWithoutResult(s -> trips.clearItineraryMismatch(tripId));
    }

    static boolean changesPlanningInputs(Trip current, Trip.Draft draft) {
        List<UUID> before = current.destinations().stream()
                .sorted(java.util.Comparator.comparingInt(Trip.Stop::order))
                .map(Trip.Stop::destinationId)
                .toList();
        return !current.startDate().equals(draft.startDate())
                || !current.endDate().equals(draft.endDate())
                || !before.equals(draft.destinationIds())
                || current.budgetVnd() != draft.budgetVnd()
                || !java.util.Objects.equals(current.travelerCount(), draft.travelerCount());
    }

    private static ApiException conflict(int currentVersion) {
        return new ApiException(ErrorCode.TRIP_VERSION_CONFLICT, Map.of(DETAIL_CURRENT_VERSION, currentVersion));
    }

    public record Page(List<Trip> items, int limit, int offset, long total) {
    }

    private static UUID parseId(String tripId) {
        try {
            if (tripId != null && tripId.length() == 36) {
                return UUID.fromString(tripId);
            }
        } catch (IllegalArgumentException ignored) {
            // rơi xuống TRIP_NOT_FOUND
        }
        throw new ApiException(ErrorCode.TRIP_NOT_FOUND);
    }

    private static Map<UUID, String> names(List<Destination> catalog) {
        return catalog.stream().collect(Collectors.toMap(Destination::id, Destination::name));
    }
}
