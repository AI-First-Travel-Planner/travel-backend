package com.aitravelplanner.collab.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.collab.application.CollabViews.MyInvitation;
import com.aitravelplanner.collab.application.CollabViews.Page;
import com.aitravelplanner.collab.application.CollabViews.Saved;
import com.aitravelplanner.collab.domain.CollabEvents;
import com.aitravelplanner.collab.domain.TripInvitation;
import com.aitravelplanner.collab.domain.TripInvitation.Status;
import com.aitravelplanner.collab.persistence.CollabRepository;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.community.application.CommunityCollabQueries;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.trip.application.TripDirectory;
import com.aitravelplanner.trip.application.TripMemberService;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.MemberRole;
import com.aitravelplanner.trip.domain.Trip;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Lời mời ({@code collab-api.md} §2.2, §2.3, §2.10, §2.11, TASK-212). Log chỉ id. */
@Service
public class InvitationService {

    static final Duration LIFETIME = Duration.ofDays(7);

    private static final Logger log = LoggerFactory.getLogger(InvitationService.class);

    private final TripService trips;
    private final TripDirectory directory;
    private final TripMemberService members;
    private final CollabRepository repository;
    private final CommunityCollabQueries community;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final Clock clock;

    public InvitationService(TripService trips, TripDirectory directory, TripMemberService members,
                             CollabRepository repository, CommunityCollabQueries community,
                             ApplicationEventPublisher events, TransactionTemplate tx, Clock clock) {
        this.trips = trips;
        this.directory = directory;
        this.members = members;
        this.repository = repository;
        this.community = community;
        this.events = events;
        this.tx = tx;
        this.clock = clock;
    }

    public Saved<CollabViews.Invitation> invite(AccountRef caller, String tripId, UUID accountId, String username,
                                                String rawRole) {
        if ((accountId == null) == (username == null)) {
            throw TripCollabService.invalid("accountId", "username");
        }
        MemberRole role = TripCollabService.role(rawRole, MemberRole.VIEWER);
        UUID me = caller.id();
        return tx.execute(s -> {
            Trip trip = trips.lockForPlanning(caller, tripId);
            UUID invitee = community.findPerson(accountId, username)
                    .filter(id -> !community.isBlockedEitherWay(me, id))
                    .orElseThrow(() -> new ApiException(ErrorCode.TRIP_INVITEE_NOT_FOUND));
            if (members.isMember(trip.id(), invitee)) {
                throw new ApiException(ErrorCode.TRIP_MEMBER_ALREADY_EXISTS);
            }
            members.requireRoom(trip.id());
            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            Optional<TripInvitation> old = repository.lockInvitation(trip.id(), invitee);
            boolean renew = old.filter(i -> i.isOpen(now)).isPresent();
            TripInvitation saved = new TripInvitation(renew ? old.get().id() : UuidV7.next(), trip.id(), invitee, me,
                    role, Status.PENDING, renew ? old.get().createdAt() : now, now.plus(LIFETIME));
            if (renew) {
                repository.renewInvitation(saved.id(), me, role, saved.expiresAt());
            } else {
                old.ifPresent(i -> repository.deleteInvitation(i.id()));
                repository.insertInvitation(saved);
            }
            events.publishEvent(new CollabEvents.Invited(trip.id(), me, invitee, now));
            log.info("trip invitation saved tripId={} invitationId={} renewed={}", trip.id(), saved.id(), renew);
            return new Saved<>(new CollabViews.Invitation(saved.id(),
                    community.summaries(List.of(invitee), me).get(invitee), role, saved.shownStatus(now),
                    saved.createdAt(), saved.expiresAt()), !renew);
        });
    }

    public UUID withdraw(AccountRef caller, String tripId, String invitationId) {
        return tx.execute(s -> {
            Trip trip = trips.lockForPlanning(caller, tripId);
            UUID id = TripCollabService.id(invitationId, ErrorCode.TRIP_INVITATION_NOT_FOUND);
            if (repository.withdrawInvitation(trip.id(), id) == 0) {
                throw new ApiException(ErrorCode.TRIP_INVITATION_NOT_FOUND);
            }
            return id;
        });
    }

    public Page<MyInvitation> mine(AccountRef caller, int limit, int offset) {
        UUID me = caller.id();
        return tx.execute(s -> {
            Instant now = clock.instant();
            Set<UUID> hidden = community.blockedEitherWay(me);
            List<TripInvitation> rows = repository.openInvitationsFor(me, hidden, now, limit, offset);
            Map<UUID, Trip> found = directory.findAll(rows.stream().map(TripInvitation::tripId).toList());
            Map<UUID, ProfileSummary> inviters = community.summaries(rows.stream().map(TripInvitation::inviterId)
                    .distinct().toList(), me);
            return new Page<>(rows.stream().filter(i -> found.containsKey(i.tripId())).map(i -> {
                Trip trip = found.get(i.tripId());
                return new MyInvitation(i.id(), CollabViews.titleOf(trip), trip.startDate(), trip.endDate(),
                        inviters.get(i.inviterId()), i.role(), i.createdAt(), i.expiresAt());
            }).toList(), limit, offset, repository.countOpenInvitationsFor(me, hidden, now));
        });
    }

    public record Accepted(UUID tripId, MemberRole role) {
    }

    /** Nhận lại lời đã nhận khi vẫn ở trong chuyến ⇒ kết quả như cũ. */
    public Accepted accept(AccountRef caller, String invitationId) {
        UUID me = caller.id();
        UUID id = TripCollabService.id(invitationId, ErrorCode.TRIP_INVITATION_NOT_FOUND);
        return tx.execute(s -> {
            TripInvitation seen = visible(id, me);
            // Khoá chuyến trước rồi mới đọc lại lời mời: thu hồi, mời lại đều giữ khoá này.
            Trip trip = trips.lockForJoin(seen.tripId()).orElseThrow(InvitationService::gone);
            members.hold(me);
            TripInvitation i = repository.lockInvitation(trip.id(), me).filter(x -> x.id().equals(id))
                    .orElseThrow(InvitationService::gone);
            Map<UUID, com.aitravelplanner.trip.persistence.TripMemberStore.Membership> mine =
                    trips.memberships(caller, List.of(trip.id()));
            if (mine.containsKey(trip.id()) && i.status() != Status.DECLINED) {
                repository.setInvitationStatus(id, Status.ACCEPTED);
                return new Accepted(trip.id(), mine.get(trip.id()).role());
            }
            requireOpen(i);
            members.join(trip.id(), me, i.role());
            repository.setInvitationStatus(id, Status.ACCEPTED);
            repository.deleteRequestOf(trip.id(), me);
            return new Accepted(trip.id(), i.role());
        });
    }

    public UUID decline(AccountRef caller, String invitationId) {
        UUID me = caller.id();
        UUID id = TripCollabService.id(invitationId, ErrorCode.TRIP_INVITATION_NOT_FOUND);
        return tx.execute(s -> {
            TripInvitation i = repository.lockInvitation(visible(id, me).tripId(), me).filter(x -> x.id().equals(id))
                    .orElseThrow(InvitationService::gone);
            if (i.status() != Status.DECLINED) {
                requireOpen(i);
                repository.setInvitationStatus(id, Status.DECLINED);
            }
            return id;
        });
    }

    private TripInvitation visible(UUID id, UUID me) {
        return repository.findInvitation(id, me).filter(i -> !community.isBlockedEitherWay(me, i.inviterId()))
                .orElseThrow(InvitationService::gone);
    }

    private void requireOpen(TripInvitation i) {
        if (i.status() != Status.PENDING) {
            throw gone();
        }
        if (!i.isOpen(clock.instant())) {
            throw new ApiException(ErrorCode.TRIP_INVITATION_EXPIRED);
        }
    }

    private static ApiException gone() {
        return new ApiException(ErrorCode.TRIP_INVITATION_NOT_FOUND);
    }
}
