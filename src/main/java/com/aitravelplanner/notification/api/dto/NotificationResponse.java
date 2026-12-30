package com.aitravelplanner.notification.api.dto;

import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.media.domain.MediaRef;
import com.aitravelplanner.notification.application.NotificationService;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.UUID;

/** {@code Notification} ({@code notification-api.md} §3.1). */
public record NotificationResponse(UUID id, String type, String title, String body, Actor actor, int groupedCount,
                                   Target target, Instant readAt, Instant createdAt) {

    public static NotificationResponse from(NotificationService.View v) {
        ProfileSummary a = v.actor();
        NotificationService.Target t = v.target();
        return new NotificationResponse(v.id(), v.type().value(), v.title(), v.body(),
                a == null ? null : new Actor(a.accountId(), a.displayName(), a.username(), a.avatar(),
                        a.isFollowing()),
                v.groupedCount(),
                new Target(t.kind().value(), t.available(), t.tripId(), t.jobId(), t.postId(), t.commentId(),
                        t.accountId(), t.conversationId()),
                v.readAt(), v.createdAt());
    }

    /** {@code ProfileSummary} ({@code community-api.md} §3.2). */
    public record Actor(UUID accountId, String displayName, String username, MediaRef avatar, boolean isFollowing) {
    }

    /** {@code NotificationTarget} (§3.2); {@code conversationId} chỉ có ở đích tin nhắn, loại khác không có field này. */
    public record Target(String kind, boolean available, UUID tripId, UUID jobId, UUID postId, UUID commentId,
                         UUID accountId, @JsonInclude(JsonInclude.Include.NON_NULL) UUID conversationId) {
    }
}
