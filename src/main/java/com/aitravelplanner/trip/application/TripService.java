package com.aitravelplanner.trip.application;

import com.aitravelplanner.trip.persistence.TripMemberStore.Membership;
import com.aitravelplanner.trip.persistence.TripMemberStore;
import com.aitravelplanner.trip.domain.TripMember;
import com.aitravelplanner.trip.domain.MemberRole;
import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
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

import java.util.function.Consumer;
import java.util.function.BiFunction;
import java.util.Optional;
import java.util.ArrayList;
import java.util.Collection;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tạo, đọc, liệt kê, sửa, xoá chuyến đi (FR-BE-15, 16, 17, 18, 19). Người gọi phải là
 * thành viên (R-03); mức quyền theo {@code collab-api.md} §1.2 (TASK-213). Module khác hỏi quyền ở đây, không tự so chủ.
 * Không đọc hồ sơ du lịch ở đây — giá trị hiệu lực (FR-BE-20) thuộc nhóm Luồng AI.
 */
@Service
public class TripService {

    private static final Logger log = LoggerFactory.getLogger(TripService.class);

    static final String DETAIL_CURRENT_VERSION = "currentVersion";

    private final TripRepository trips;
    private final TripMemberStore members;
    private final DestinationService destinations;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final TripPlanningPort planning;
    private final TripItineraryPort itineraries;
    private final IdempotencyService idempotency;
    private final AccountService accounts;

    public TripService(TripRepository trips, TripMemberStore members, DestinationService destinations, TransactionTemplate tx, Clock clock,
                       TripPlanningPort planning, TripItineraryPort itineraries, IdempotencyService idempotency,
                       AccountService accounts) {
        this.trips = trips;
        this.members = members;
        this.destinations = destinations;
        this.planning = planning;
        this.itineraries = itineraries;
        this.idempotency = idempotency;
        this.accounts = accounts;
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

    /** {@code tripId} không phải UUID, không có, hoặc không phải thành viên ⇒ {@code TRIP_NOT_FOUND} (R-03). */
    public Trip get(AccountRef account, String tripId) {
        UUID id = parseId(tripId);
        Map<UUID, String> names = names(destinations.all());
        return tx.execute(s -> trips.findViewable(id, account.id())
                .map(e -> e.toDomain(names))
                .orElseThrow(() -> new ApiException(ErrorCode.TRIP_NOT_FOUND)));
    }

    /**
     * Đọc chuyến đi và khoá dòng tới hết giao dịch của người gọi (TASK-012, BUG-005): dùng khi tạo lượt lập kế hoạch để
     * không đua với {@link #update}. Phải gọi trong giao dịch đang mở. Không phải thành viên ⇒ {@code TRIP_NOT_FOUND},
     * không phải Trưởng nhóm ⇒ {@code TRIP_NOT_OWNER}.
     */
    public Trip lockForPlanning(AccountRef account, String tripId) {
        return locked(account, tripId, trips::lockViewable, TripService::requireOwner);
    }

    /**
     * Như {@link #lockForPlanning} nhưng cho cả Người sửa: mọi lần ghi lịch trình (TASK-213). Người xem ⇒
     * {@code TRIP_NOT_EDITOR}.
     */
    public Trip lockForEdit(AccountRef account, String tripId) {
        return locked(account, tripId, trips::lockViewable, role -> {
            if (!role.canEditItinerary()) {
                throw new ApiException(ErrorCode.TRIP_NOT_EDITOR);
            }
        });
    }

    /**
     * Đọc chuyến đi với khoá chia sẻ tới hết giao dịch của người gọi (TASK-016): đọc lịch trình đi kèm không xen giữa
     * lần chọn phương án đang ghi. Phải gọi trong giao dịch đang mở. Không phải thành viên ⇒ {@code TRIP_NOT_FOUND}.
     */
    public Trip lockForRead(AccountRef account, String tripId) {
        return locked(account, tripId, trips::lockSharedViewable, role -> { });
    }

    /** Như {@link #lockForRead} nhưng chỉ cho Trưởng nhóm: chia sẻ chuyến, báo phương án. */
    public Trip lockForOwnerRead(AccountRef account, String tripId) {
        return locked(account, tripId, trips::lockSharedViewable, TripService::requireOwner);
    }

    /**
     * Khoá ghi dòng chuyến cho người <b>chưa</b> là thành viên: nhận lời mời, xin vào bằng mã (TASK-212). Chỉ gọi sau khi
     * đã kiểm lời mời hoặc mã. Phải gọi trong giao dịch đang mở. Chuyến đã xoá ⇒ rỗng.
     */
    public Optional<Trip> lockForJoin(UUID tripId) {
        Map<UUID, String> names = names(destinations.all());
        TransactionTemplate mandatory = new TransactionTemplate(java.util.Objects.requireNonNull(tx.getTransactionManager()));
        mandatory.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_MANDATORY);
        return mandatory.execute(s -> trips.lockById(tripId).map(e -> e.toDomain(names)));
    }

    /**
     * Khoá ghi dòng chuyến để gỡ hoặc sửa thứ chính người gọi đã thêm vào chuyến, kể cả khi họ đã rời chuyến hoặc chỉ còn
     * quyền xem (bài check-in, TASK-220). Người gọi tự kiểm chủ của thứ đó. Chuyến đã xoá ⇒ rỗng.
     */
    public Optional<Trip> lockForOwnContent(UUID tripId) {
        return lockForJoin(tripId);
    }

    private static void requireOwner(MemberRole role) {
        if (role != MemberRole.OWNER) {
            throw new ApiException(ErrorCode.TRIP_NOT_OWNER);
        }
    }

    private Trip locked(AccountRef account, String tripId, BiFunction<UUID, UUID, Optional<TripEntity>> lock,
                        Consumer<MemberRole> check) {
        UUID id = parseId(tripId);
        Map<UUID, String> names = names(destinations.all());
        // MANDATORY: gọi ngoài giao dịch thì khoá nhả ngay khi trả về, mất bảo đảm thứ tự (review BUG-005) ⇒ báo lỗi.
        TransactionTemplate mandatory = new TransactionTemplate(java.util.Objects.requireNonNull(tx.getTransactionManager()));
        mandatory.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_MANDATORY);
        return mandatory.execute(s -> {
            // Lần đầu có thể chờ đúng lúc đổi Trưởng nhóm: câu đó chưa thấy dòng thành viên mới, nên hỏi lại một lần.
            TripEntity entity = lock.apply(id, account.id()).or(() -> lock.apply(id, account.id()))
                    .orElseThrow(() -> new ApiException(ErrorCode.TRIP_NOT_FOUND));
            // Đọc vai trò sau khi có khoá: câu khoá thấy dữ liệu từ trước lúc chờ, có thể đã bị hạ quyền hoặc đưa ra.
            check.accept(members.roleOf(id, account.id())
                    .orElseThrow(() -> new ApiException(ErrorCode.TRIP_NOT_FOUND)));
            return entity.toDomain(names);
        });
    }

    /** Vai trò của người gọi và số thành viên ({@code trip-api.md} §3.4); vừa rời chuyến ⇒ {@code TRIP_NOT_FOUND}. */
    public Membership membershipOf(AccountRef account, UUID tripId) {
        return java.util.Optional.ofNullable(memberships(account, List.of(tripId)).get(tripId))
                .orElseThrow(() -> new ApiException(ErrorCode.TRIP_NOT_FOUND));
    }

    /** Như {@link #membershipOf} theo lô, một truy vấn; chuyến không tham gia ⇒ không có khoá. */
    public Map<UUID, Membership> memberships(AccountRef account, Collection<UUID> tripIds) {
        return tx.execute(s -> members.memberships(tripIds, account.id()));
    }

    /** Mọi chuyến của mình hoặc được mời (danh sách cuộc La Cà theo chuyến, TASK-206). */
    public List<Trip> all(AccountRef account) {
        return list(account, Integer.MAX_VALUE, 0).items();
    }

    /** Một trang chuyến đi của mình hoặc được mời, sửa gần nhất trước (CQ-TR-02). */
    public Page list(AccountRef account, int limit, int offset) {
        Map<UUID, String> names = names(destinations.all());
        return tx.execute(s -> new Page(
                trips.findViewablePage(account.id(), limit, offset).stream().map(e -> e.toDomain(names)).toList(),
                limit, offset, trips.countViewable(account.id())));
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
            lockForPlanning(account, tripId);
            idempotency.deleteForResource(subject, id);
            members.ofTrip(id).stream().map(TripMember::accountId).filter(java.util.Objects::nonNull)
                    .forEach(m -> accounts.subjectOf(m).ifPresent(who -> idempotency.deleteForResource(who, id)));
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
                TripEntity entity = trips.lockViewable(id, account.id()).or(() -> trips.lockViewable(id, account.id()))
                        .orElseThrow(() -> new ApiException(ErrorCode.TRIP_NOT_FOUND));
                requireOwner(members.roleOf(id, account.id())
                        .orElseThrow(() -> new ApiException(ErrorCode.TRIP_NOT_FOUND)));
                if (entity.getVersion() != patch.version()) {
                    throw conflict(entity.getVersion());
                }
                Trip current = entity.toDomain(names);
                TripValidator.Result result = TripValidator.validate(patch.mergeInto(current), supported, clock,
                        patch.checksStartDate());
                List<FieldErrorItem> errors = new ArrayList<>(
                        result instanceof TripValidator.Invalid invalid ? invalid.fieldErrors() : List.of());
                Long spendingBudget = patch.spendingBudgetVnd().or(current.spendingBudgetVnd());
                if (spendingBudget != null && spendingBudget <= 0) {
                    errors.add(TripValidator.error("spendingBudgetVnd", ErrorCode.TRIP_BUDGET_NOT_POSITIVE));
                }
                if (!errors.isEmpty()) {
                    throw new ApiException(ErrorCode.TRIP_VALIDATION_FAILED,
                            Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
                }
                Trip.Draft draft = ((TripValidator.Valid) result).draft();
                ItineraryMismatch.State mismatch = ItineraryMismatch.merge(itineraries.hasItinerary(id), current.itineraryMismatch(),
                        current.itineraryMismatchReasons(), ItineraryMismatch.reasons(current, draft));
                entity.apply(draft, mismatch, Instant.now(clock).truncatedTo(ChronoUnit.MILLIS));
                entity.setSpendingBudgetVnd(spendingBudget);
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
            Integer currentVersion = tx.execute(s -> trips.findViewable(id, account.id())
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
