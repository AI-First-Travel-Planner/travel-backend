package com.aitravelplanner.collab.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.collab.application.CollabViews.Member;
import com.aitravelplanner.collab.application.CollabViews.TripMembers;
import com.aitravelplanner.collab.domain.TripInvitation;
import com.aitravelplanner.collab.persistence.CollabRepository;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.community.application.CommunityCollabQueries;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.common.text.SearchText;
import com.aitravelplanner.trip.application.TripMemberService;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.MemberRole;
import com.aitravelplanner.trip.domain.Trip;
import com.aitravelplanner.trip.domain.TripMember;
import com.aitravelplanner.trip.domain.TripMemberEvents;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/** Xem và quản lý thành viên ({@code collab-api.md} §2.1, §2.5 → §2.9, TASK-212). */
@Service
public class TripCollabService {

    static final int NAME_MAX = 30;

    /** Lời mời đã từ chối hoặc hết hạn còn hiện ở RD-13 trong bấy lâu (§3.7). */
    static final Duration INVITATION_KEPT = Duration.ofDays(30);

    private final TripService trips;
    private final TripMemberService members;
    private final CollabRepository repository;
    private final CommunityCollabQueries community;
    private final TransactionTemplate tx;
    private final Clock clock;

    public TripCollabService(TripService trips, TripMemberService members, CollabRepository repository,
                             CommunityCollabQueries community, TransactionTemplate tx, Clock clock) {
        this.trips = trips;
        this.members = members;
        this.repository = repository;
        this.community = community;
        this.tx = tx;
        this.clock = clock;
    }

    public TripMembers members(AccountRef caller, String tripId) {
        return tx.execute(s -> view(caller, trips.lockForRead(caller, tripId)));
    }

    public Member addNamed(AccountRef caller, String tripId, String rawName) {
        String name = rawName == null ? "" : rawName.strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > NAME_MAX
                || !SearchText.isStorable(name)) {
            throw invalid("name");
        }
        return tx.execute(s -> member(members.addNamed(trips.lockForPlanning(caller, tripId), name), Map.of(),
                caller.id()));
    }

    public Member changeRole(AccountRef caller, String tripId, String memberId, String rawRole) {
        MemberRole role = role(rawRole, null);
        return tx.execute(s -> member(members.changeRole(trips.lockForPlanning(caller, tripId), memberId, role),
                caller.id()));
    }

    /** @return id thành viên vừa ra */
    public UUID remove(AccountRef caller, String tripId, String memberId) {
        return tx.execute(s -> members.remove(trips.lockForPlanning(caller, tripId), memberId).id());
    }

    /** @return id chuyến */
    public UUID leave(AccountRef caller, String tripId) {
        return tx.execute(s -> {
            // Khoá ghi như mọi lần đổi thành viên; ai trong chuyến cũng gọi được.
            UUID id = trips.get(caller, tripId).id();
            Trip trip = trips.lockForJoin(id).orElseThrow(() -> new ApiException(ErrorCode.TRIP_NOT_FOUND));
            members.leave(trip, caller);
            return trip.id();
        });
    }

    public TripMembers transfer(AccountRef caller, String tripId, String memberId) {
        tx.executeWithoutResult(s -> members.transfer(trips.lockForPlanning(caller, tripId), memberId));
        return members(caller, tripId);
    }

    /** Ra khỏi chuyến thì lời mời cũ không dùng lại được. */
    @EventListener
    public void onLeft(TripMemberEvents.Left e) {
        repository.deleteInvitationOf(e.tripId(), e.accountId());
    }

    private TripMembers view(AccountRef caller, Trip trip) {
        UUID me = caller.id();
        Instant now = clock.instant();
        List<TripMember> all = members.all(trip);
        MemberRole mine = all.stream().filter(m -> me.equals(m.accountId())).map(TripMember::role).findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.TRIP_NOT_FOUND));
        boolean owner = mine == MemberRole.OWNER;
        Set<UUID> hidden = owner ? community.blockedEitherWay(me) : Set.of();
        List<TripInvitation> invitations = owner
                ? repository.invitationsOf(trip.id(), now.minus(INVITATION_KEPT), now) : List.of();
        List<CollabRepository.JoinRequest> requests = owner ? repository.requestsOf(trip.id()).stream()
                .filter(r -> !hidden.contains(r.applicantId())).toList() : List.of();
        Map<UUID, ProfileSummary> people = community.summaries(Stream.of(
                        all.stream().map(TripMember::accountId).filter(Objects::nonNull),
                        invitations.stream().map(TripInvitation::inviteeId),
                        requests.stream().map(CollabRepository.JoinRequest::applicantId))
                .flatMap(x -> x).distinct().toList(), me);
        return new TripMembers(mine, all.stream().map(m -> member(m, people, me)).toList(),
                invitations.stream().map(i -> new CollabViews.Invitation(i.id(), people.get(i.inviteeId()), i.role(),
                        i.shownStatus(now), i.createdAt(), i.expiresAt())).toList(),
                requests.stream().map(r -> new CollabViews.JoinRequest(r.id(), people.get(r.applicantId()),
                        r.createdAt())).toList(), TripMemberService.MAX_MEMBERS);
    }

    Member member(TripMember m, UUID me) {
        return member(m, m.accountId() == null ? Map.of() : community.summaries(List.of(m.accountId()), me), me);
    }

    private static Member member(TripMember m, Map<UUID, ProfileSummary> people, UUID me) {
        ProfileSummary profile = m.accountId() == null ? null : people.get(m.accountId());
        return new Member(m.id(), m.role(), m.accountId() == null ? m.name() : CollabViews.nameOf(profile), profile,
                me.equals(m.accountId()), m.joinedAt());
    }

    /** {@code null} ⇒ {@code whenAbsent}; chỉ nhận {@code editor}, {@code viewer}. */
    static MemberRole role(String raw, MemberRole whenAbsent) {
        if (raw == null && whenAbsent != null) {
            return whenAbsent;
        }
        for (MemberRole r : MemberRole.values()) {
            if (r.isAssignable() && r.value().equals(raw)) {
                return r;
            }
        }
        throw invalid("role");
    }

    static ApiException invalid(String... fields) {
        return new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS,
                Stream.of(fields).map(f -> new FieldErrorItem(f, ErrorCode.COMMON_VALIDATION_FAILED.name(),
                        ErrorCode.COMMON_VALIDATION_FAILED.messageVi())).toList()));
    }

    /** Id hỏng ⇒ như không có. */
    static UUID id(String raw, ErrorCode notFound) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            throw new ApiException(notFound);
        }
    }
}
