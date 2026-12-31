package com.aitravelplanner.collab.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.collab.application.CollabViews.JoinCode;
import com.aitravelplanner.collab.application.CollabViews.Member;
import com.aitravelplanner.collab.application.CollabViews.MyJoinRequest;
import com.aitravelplanner.collab.application.CollabViews.Page;
import com.aitravelplanner.collab.application.CollabViews.Saved;
import com.aitravelplanner.collab.domain.CollabEvents;
import com.aitravelplanner.collab.domain.JoinCodes;
import com.aitravelplanner.collab.persistence.CollabRepository;
import com.aitravelplanner.collab.persistence.CollabRepository.Code;
import com.aitravelplanner.collab.persistence.CollabRepository.JoinRequest;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.common.web.WebLinks;
import com.aitravelplanner.community.application.CommunityCollabQueries;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.trip.application.TripDirectory;
import com.aitravelplanner.trip.application.TripMemberService;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.MemberRole;
import com.aitravelplanner.trip.domain.Trip;
import com.aitravelplanner.trip.domain.TripMember;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Mã tham gia và yêu cầu vào chuyến ({@code collab-api.md} §2.4, §2.12 → §2.14, TASK-212). Không log mã. */
@Service
public class JoinRequestService {

    static final Duration CODE_LIFETIME = Duration.ofDays(7);
    static final Duration ATTEMPT_WINDOW = Duration.ofMinutes(10);
    static final int MAX_ATTEMPTS = 10;
    private static final int CODE_TRIES = 5;

    private static final Logger log = LoggerFactory.getLogger(JoinRequestService.class);

    private final TripService trips;
    private final TripDirectory directory;
    private final TripMemberService members;
    private final TripCollabService collab;
    private final CollabRepository repository;
    private final CommunityCollabQueries community;
    private final ApplicationEventPublisher events;
    private final WebLinks links;
    private final TransactionTemplate tx;
    private final Clock clock;

    public JoinRequestService(TripService trips, TripDirectory directory, TripMemberService members,
                              TripCollabService collab, CollabRepository repository, CommunityCollabQueries community,
                              ApplicationEventPublisher events, WebLinks links, TransactionTemplate tx, Clock clock) {
        this.trips = trips;
        this.directory = directory;
        this.members = members;
        this.collab = collab;
        this.repository = repository;
        this.community = community;
        this.events = events;
        this.links = links;
        this.tx = tx;
        this.clock = clock;
    }

    /** @param renew bỏ mã đang dùng, tạo mã khác */
    public JoinCode code(AccountRef caller, String tripId, boolean renew) {
        return tx.execute(s -> {
            Trip trip = trips.lockForPlanning(caller, tripId);
            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            Code current = renew ? null : repository.findCode(trip.id(), now).orElse(null);
            for (int i = 0; current == null && i < CODE_TRIES; i++) {
                Code next = new Code(trip.id(), JoinCodes.next(), now.plus(CODE_LIFETIME));
                current = repository.replaceCode(next) ? next : null;
            }
            if (current == null) {
                throw new IllegalStateException("no free join code");
            }
            return new JoinCode(current.code(), links.shareUrl(ApiPaths.JOIN_LINK_PAGE, current.code()),
                    current.expiresAt());
        });
    }

    /**
     * Ghi một lần nhập mã, trong giao dịch riêng để lần sai vẫn được đếm. Gọi trước {@link #request}, ngoài giao dịch.
     *
     * @throws ApiException {@code COMMON_RATE_LIMITED} kèm {@code Retry-After}
     */
    public void countAttempt(AccountRef caller) {
        tx.executeWithoutResult(s -> {
            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            List<Instant> recent = repository.lockAttempts(caller.id(), now.minus(ATTEMPT_WINDOW));
            if (recent.size() >= MAX_ATTEMPTS) {
                IdempotencyInterceptor.doNotStoreResult(); // lỗi tự hết: gọi lại cùng khoá phải chạy lại
                Instant free = recent.get(recent.size() - MAX_ATTEMPTS).plus(ATTEMPT_WINDOW);
                throw new ApiException(ErrorCode.COMMON_RATE_LIMITED, Map.of(),
                        Math.max(1, Duration.between(now, free).toSeconds() + 1));
            }
            repository.insertAttempt(caller.id(), now);
        });
    }

    public Saved<MyJoinRequest> request(AccountRef caller, String rawCode) {
        UUID me = caller.id();
        String code = JoinCodes.normalize(rawCode);
        if (code == null) {
            throw invalidCode();
        }
        return tx.execute(s -> {
            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            UUID tripId = repository.findCode(code, now).map(Code::tripId).orElseThrow(JoinRequestService::invalidCode);
            Trip trip = trips.lockForJoin(tripId).orElseThrow(JoinRequestService::invalidCode);
            // Đọc lại sau khi có khoá: Trưởng nhóm có thể vừa đổi mã.
            if (repository.findCode(code, now).filter(c -> c.tripId().equals(tripId)).isEmpty()
                    || community.isBlockedEitherWay(me, trip.accountId())) {
                throw invalidCode();
            }
            if (members.isMember(tripId, me)) {
                throw new ApiException(ErrorCode.TRIP_MEMBER_ALREADY_EXISTS);
            }
            members.requireRoom(tripId);
            JoinRequest old = repository.findRequest(tripId, me).orElse(null);
            JoinRequest saved = old != null ? old : new JoinRequest(UuidV7.next(), tripId, me, now);
            if (old == null) {
                repository.insertRequest(saved);
                events.publishEvent(new CollabEvents.JoinRequested(tripId, me, trip.accountId(), now));
                log.info("trip join requested tripId={} requestId={}", tripId, saved.id());
            }
            return new Saved<>(view(saved, community.summaries(List.of(trip.accountId()), me)
                    .get(trip.accountId())), old == null);
        });
    }

    public Page<MyJoinRequest> mine(AccountRef caller, int limit, int offset) {
        UUID me = caller.id();
        return tx.execute(s -> {
            List<JoinRequest> rows = repository.requestsBy(me, limit, offset);
            Map<UUID, Trip> found = directory.findAll(rows.stream().map(JoinRequest::tripId).toList());
            Map<UUID, ProfileSummary> owners = community.summaries(found.values().stream().map(Trip::accountId)
                    .distinct().toList(), me);
            return new Page<>(rows.stream().filter(r -> found.containsKey(r.tripId()))
                    .map(r -> view(r, owners.get(found.get(r.tripId()).accountId()))).toList(), limit, offset,
                    repository.countRequestsBy(me));
        });
    }

    public UUID withdraw(AccountRef caller, String requestId) {
        UUID id = TripCollabService.id(requestId, ErrorCode.TRIP_JOIN_REQUEST_NOT_FOUND);
        if (!Boolean.TRUE.equals(tx.execute(s -> repository.withdrawRequest(id, caller.id()) > 0))) {
            throw new ApiException(ErrorCode.TRIP_JOIN_REQUEST_NOT_FOUND);
        }
        return id;
    }

    /** @param rawRole {@code null} ⇒ Người xem; Trưởng nhóm cấp quyền sửa khi muốn */
    public Member approve(AccountRef caller, String tripId, String requestId, String rawRole) {
        MemberRole role = TripCollabService.role(rawRole, MemberRole.VIEWER);
        return tx.execute(s -> {
            Trip trip = trips.lockForPlanning(caller, tripId);
            // Giữ tài khoản người xin trước khi khoá yêu cầu: họ đang xoá tài khoản thì chờ họ xong, không khoá chéo.
            repository.applicantOf(trip.id(), TripCollabService.id(requestId, ErrorCode.TRIP_JOIN_REQUEST_NOT_FOUND))
                    .ifPresent(members::hold);
            JoinRequest r = require(trip, requestId);
            if (community.isBlockedEitherWay(caller.id(), r.applicantId())) {
                throw new ApiException(ErrorCode.TRIP_JOIN_REQUEST_NOT_FOUND);
            }
            TripMember joined = members.join(trip.id(), r.applicantId(), role);
            repository.deleteRequestOf(trip.id(), r.applicantId());
            repository.deleteInvitationOf(trip.id(), r.applicantId());
            events.publishEvent(new CollabEvents.JoinApproved(trip.id(), caller.id(), r.applicantId(),
                    joined.joinedAt()));
            return collab.member(joined, caller.id());
        });
    }

    public UUID reject(AccountRef caller, String tripId, String requestId) {
        return tx.execute(s -> {
            Trip trip = trips.lockForPlanning(caller, tripId);
            JoinRequest r = require(trip, requestId);
            repository.deleteRequestOf(trip.id(), r.applicantId());
            return r.id();
        });
    }

    private JoinRequest require(Trip trip, String requestId) {
        return repository.lockRequest(trip.id(), TripCollabService.id(requestId, ErrorCode.TRIP_JOIN_REQUEST_NOT_FOUND))
                .orElseThrow(() -> new ApiException(ErrorCode.TRIP_JOIN_REQUEST_NOT_FOUND));
    }

    private static MyJoinRequest view(JoinRequest r, ProfileSummary owner) {
        return new MyJoinRequest(r.id(), CollabViews.nameOf(owner), r.createdAt());
    }

    private static ApiException invalidCode() {
        return new ApiException(ErrorCode.TRIP_JOIN_CODE_INVALID);
    }
}
