package com.aitravelplanner.trip.application;

import com.aitravelplanner.account.application.AccountDeletionParticipant;
import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.common.idempotency.IdempotencyService;
import com.aitravelplanner.trip.domain.MemberRole;
import com.aitravelplanner.trip.domain.Trip;
import com.aitravelplanner.trip.domain.TripMember;
import com.aitravelplanner.trip.domain.TripMemberEvents;
import com.aitravelplanner.trip.persistence.TripMemberStore;
import com.aitravelplanner.trip.persistence.TripRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Ghi thành viên của chuyến (TASK-212). Mọi hàm ghi nhận chuyến đã khoá bằng {@link TripService#lockForPlanning} hoặc
 * {@link TripService#lockForRead} trong giao dịch của người gọi. Thêm người luôn cần khoá ghi, nên đếm không sót khi
 * nhiều người vào cùng lúc. Log chỉ id.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class TripMemberService implements AccountDeletionParticipant {

    /** Tính cả Trưởng nhóm và người chỉ có tên (CQ-D05). */
    public static final int MAX_MEMBERS = 10;

    private static final Logger log = LoggerFactory.getLogger(TripMemberService.class);
    private static final Set<String> RUNNING = Set.of("queued", "running");

    private final TripMemberStore members;
    private final TripRepository trips;
    private final TripPlanningPort planning;
    private final AccountService accounts;
    private final IdempotencyService idempotency;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public TripMemberService(TripMemberStore members, TripRepository trips, TripPlanningPort planning,
                             AccountService accounts,
                             IdempotencyService idempotency, ApplicationEventPublisher events, Clock clock) {
        this.members = members;
        this.trips = trips;
        this.planning = planning;
        this.accounts = accounts;
        this.idempotency = idempotency;
        this.events = events;
        this.clock = clock;
    }

    /** Trưởng nhóm đứng đầu, còn lại theo lúc vào. */
    public List<TripMember> all(Trip trip) {
        List<TripMember> out = new ArrayList<>();
        out.add(owner(trip));
        out.addAll(members.ofTrip(trip.id()));
        return out;
    }

    /** Tài khoản của mọi thành viên, Trưởng nhóm đứng đầu. */
    public List<UUID> accountsOf(UUID tripId) {
        return members.accountsOf(tripId);
    }

    public boolean isMember(UUID tripId, UUID account) {
        return members.roleOf(tripId, account).isPresent();
    }

    /** @throws ApiException {@code TRIP_MEMBER_LIMIT_REACHED} */
    public void requireRoom(UUID tripId) {
        if (1 + members.count(tripId) >= MAX_MEMBERS) {
            throw new ApiException(ErrorCode.TRIP_MEMBER_LIMIT_REACHED);
        }
    }

    /**
     * Giữ tài khoản tới hết giao dịch. Gọi trước khi khoá dòng lời mời, yêu cầu, thành viên của người đó: xoá tài khoản khoá
     * theo thứ tự tài khoản rồi tới các dòng đó. @return còn tài khoản
     */
    public boolean hold(UUID account) {
        return !accounts.holdExisting(List.of(account)).isEmpty();
    }

    /** Thêm người có tài khoản, chưa ở trong chuyến. Người gọi đang giữ khoá ghi dòng chuyến. */
    public TripMember join(UUID tripId, UUID account, MemberRole role) {
        if (!hold(account)) {
            throw new ApiException(ErrorCode.TRIP_MEMBER_NOT_FOUND);
        }
        requireRoom(tripId);
        TripMember m = new TripMember(UuidV7.next(), tripId, account, null, role, now());
        members.insert(m);
        events.publishEvent(new TripMemberEvents.Joined(tripId, account));
        log.info("trip member joined tripId={} memberId={}", tripId, m.id());
        return m;
    }

    public TripMember addNamed(Trip trip, String name) {
        if (members.hasName(trip.id(), name)) {
            throw new ApiException(ErrorCode.TRIP_MEMBER_NAME_DUPLICATE);
        }
        requireRoom(trip.id());
        TripMember m = new TripMember(UuidV7.next(), trip.id(), null, name, MemberRole.NAMED_ONLY, now());
        members.insert(m);
        return m;
    }

    /** {@code memberId} hỏng hoặc không thuộc chuyến ⇒ {@code TRIP_MEMBER_NOT_FOUND}. */
    public TripMember require(Trip trip, String memberId) {
        UUID id;
        try {
            id = UUID.fromString(memberId);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            throw new ApiException(ErrorCode.TRIP_MEMBER_NOT_FOUND);
        }
        return id.equals(trip.accountId()) ? owner(trip) : members.find(trip.id(), id)
                .orElseThrow(() -> new ApiException(ErrorCode.TRIP_MEMBER_NOT_FOUND));
    }

    public TripMember changeRole(Trip trip, String memberId, MemberRole role) {
        TripMember m = require(trip, memberId);
        requireAssignable(m);
        members.updateRole(m.id(), role);
        return new TripMember(m.id(), m.tripId(), m.accountId(), null, role, m.joinedAt());
    }

    /** Trưởng nhóm đưa một người ra. @return người vừa ra */
    public TripMember remove(Trip trip, String memberId) {
        TripMember m = require(trip, memberId);
        if (m.role() == MemberRole.OWNER) {
            throw new ApiException(ErrorCode.TRIP_MEMBER_ROLE_FIXED);
        }
        delete(m);
        return m;
    }

    public void leave(Trip trip, AccountRef account) {
        if (account.id().equals(trip.accountId())) {
            throw new ApiException(ErrorCode.TRIP_OWNER_CANNOT_LEAVE);
        }
        delete(members.ofTrip(trip.id()).stream().filter(m -> account.id().equals(m.accountId())).findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.TRIP_NOT_FOUND)));
    }

    /** Người cũ thành Người sửa. Đang tạo phương án ⇒ {@code PLANNER_JOB_ALREADY_RUNNING}. */
    public void transfer(Trip trip, String memberId) {
        TripMember next = require(trip, memberId);
        requireAssignable(next);
        // Giữ tài khoản trước khi đụng dòng thành viên: người đó đang xoá tài khoản thì chờ họ xong, không khoá chéo.
        if (!hold(next.accountId())) {
            throw new ApiException(ErrorCode.TRIP_MEMBER_NOT_FOUND);
        }
        planning.planningOf(trip.id()).filter(p -> RUNNING.contains(p.jobStatus())).ifPresent(p -> {
            throw new ApiException(ErrorCode.PLANNER_JOB_ALREADY_RUNNING, java.util.Map.of("activeJobId", p.jobId()));
        });
        changeOwner(trip.id(), trip.accountId(), next);
        members.insert(new TripMember(UuidV7.next(), trip.id(), trip.accountId(), null, MemberRole.EDITOR, now()));
        log.info("trip ownership transferred tripId={}", trip.id());
    }

    /**
     * Trưởng nhóm xoá tài khoản (AC-TK-08.1): chuyến có Người sửa ⇒ giao cho người vào sớm nhất; không có ⇒ chuyến đi
     * theo khoá ngoại, xoá luôn kết quả đã lưu theo {@code Idempotency-Key} của các thành viên. Dòng thành
     * viên ở chuyến khác đi theo khoá ngoại.
     */
    @Override
    public void beforeAccountRowDeleted(UUID accountId) {
        for (UUID tripId : members.lockOwnedBy(accountId)) {
            List<TripMember> others = members.ofTrip(tripId);
            // Giữ tài khoản người thừa kế trước khi đụng dòng thành viên; họ vừa xoá tài khoản thì tới người kế tiếp.
            TripMember heir = others.stream().filter(m -> m.role() == MemberRole.EDITOR && hold(m.accountId()))
                    .findFirst().orElse(null);
            if (heir != null) {
                changeOwner(tripId, accountId, heir);
                log.info("trip inherited on account deletion tripId={}", tripId);
            } else {
                others.stream().filter(m -> m.accountId() != null).forEach(this::forgetStoredResults);
            }
        }
    }

    private void changeOwner(UUID tripId, UUID from, TripMember next) {
        members.delete(next.id());
        trips.changeOwner(tripId, next.accountId(), now());
        events.publishEvent(new TripMemberEvents.OwnerChanged(tripId, from, next.accountId()));
    }

    private void delete(TripMember m) {
        members.delete(m.id());
        if (m.accountId() != null) {
            forgetStoredResults(m);
            events.publishEvent(new TripMemberEvents.Left(m.tripId(), m.accountId()));
        }
        log.info("trip member left tripId={} memberId={}", m.tripId(), m.id());
    }

    /** Gửi lại khoá cũ sau khi ra khỏi chuyến không được đọc lại dữ liệu của chuyến (TASK-213 FR-T213-5). */
    private void forgetStoredResults(TripMember m) {
        accounts.subjectOf(m.accountId()).ifPresent(who -> idempotency.deleteForResource(who, m.tripId()));
    }

    private static void requireAssignable(TripMember m) {
        if (!m.role().isAssignable()) {
            throw new ApiException(ErrorCode.TRIP_MEMBER_ROLE_FIXED);
        }
    }

    private static TripMember owner(Trip trip) {
        return new TripMember(trip.accountId(), trip.id(), trip.accountId(), null, MemberRole.OWNER, trip.createdAt());
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }
}
