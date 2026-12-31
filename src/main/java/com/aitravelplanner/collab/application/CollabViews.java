package com.aitravelplanner.collab.application;

import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.trip.domain.MemberRole;
import com.aitravelplanner.trip.domain.Trip;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/** Kiểu trả về của {@code collab-api.md} §3. Có tên người: không đưa vào log. */
public final class CollabViews {

    /** Tài khoản chưa đặt tên hiển thị. */
    static final String UNNAMED = "Một người dùng";

    private CollabViews() {
    }

    static String nameOf(ProfileSummary p) {
        return p == null || p.displayName() == null || p.displayName().isBlank() ? UNNAMED : p.displayName();
    }

    /** Tên các điểm đến theo thứ tự đi. */
    static String titleOf(Trip trip) {
        return trip.destinations().stream().sorted(Comparator.comparingInt(Trip.Stop::order)).map(Trip.Stop::name)
                .collect(Collectors.joining(" · "));
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record TripMembers(MemberRole myRole, List<Member> members, List<Invitation> invitations,
                              List<JoinRequest> joinRequests, int memberLimit) {

        @Override
        public String toString() {
            return "TripMembers[]";
        }
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Member(UUID id, MemberRole role, String name, ProfileSummary profile, boolean isMe,
                         Instant joinedAt) {

        @Override
        public String toString() {
            return "Member[id=" + id + "]";
        }
    }

    public record Invitation(UUID id, ProfileSummary invitee, MemberRole role, String status, Instant createdAt,
                             Instant expiresAt) {

        @Override
        public String toString() {
            return "Invitation[id=" + id + "]";
        }
    }

    public record JoinRequest(UUID id, ProfileSummary applicant, Instant createdAt) {

        @Override
        public String toString() {
            return "JoinRequest[id=" + id + "]";
        }
    }

    public record MyInvitation(UUID id, String tripTitle, LocalDate startDate, LocalDate endDate,
                               ProfileSummary inviter, MemberRole role, Instant createdAt, Instant expiresAt) {

        @Override
        public String toString() {
            return "MyInvitation[id=" + id + "]";
        }
    }

    public record MyJoinRequest(UUID id, String ownerName, Instant createdAt) {

        @Override
        public String toString() {
            return "MyJoinRequest[id=" + id + "]";
        }
    }

    public record JoinCode(String code, String joinUrl, Instant expiresAt) {

        @Override
        public String toString() {
            return "JoinCode[]";
        }
    }

    public record Page<T>(List<T> items, int limit, int offset, long total) {
    }

    /** {@code created}: {@code 201}, còn lại {@code 200}. */
    public record Saved<T>(T value, boolean created) {
    }
}
