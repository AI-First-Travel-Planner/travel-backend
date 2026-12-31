package com.aitravelplanner.notification.domain;

/** Loại thông báo v0.3 ({@code notification-api.md} §1.1). */
public enum NotificationType {

    PLAN_JOB_COMPLETED("plan.job.completed", Group.TRIP_CHANGES, TargetKind.PLAN_OPTIONS),
    PROFILE_FOLLOWER_NEW("profile.follower.new", Group.COMMUNITY, TargetKind.PROFILE),
    FEED_LIKE_RECEIVED("feed.like.received", Group.COMMUNITY, TargetKind.POST),
    FEED_COMMENT_RECEIVED("feed.comment.received", Group.COMMUNITY, TargetKind.POST),
    FEED_REPLY_RECEIVED("feed.reply.received", Group.COMMUNITY, TargetKind.POST),
    CHAT_MESSAGE_RECEIVED("chat.message.received", Group.MESSAGES, TargetKind.CHAT_CONVERSATION),
    TRIP_INVITATION_RECEIVED("trip.invitation.received", Group.TRIP_CHANGES, TargetKind.TRIP_INVITATIONS),
    TRIP_JOIN_REQUEST_RECEIVED("trip.join_request.received", Group.TRIP_CHANGES, TargetKind.TRIP_MEMBERS),
    TRIP_JOIN_REQUEST_APPROVED("trip.join_request.approved", Group.TRIP_CHANGES, TargetKind.TRIP);

    /** Nhóm công tắc (§3.4); chỉ điều khiển đẩy, hộp luôn ghi (CQ-NT-01). */
    public enum Group { TRIP_CHANGES, COMMUNITY, MESSAGES }

    private final String value;
    private final Group group;
    private final TargetKind targetKind;

    NotificationType(String value, Group group, TargetKind targetKind) {
        this.value = value;
        this.group = group;
        this.targetKind = targetKind;
    }

    public String value() {
        return value;
    }

    public Group group() {
        return group;
    }

    public TargetKind targetKind() {
        return targetKind;
    }

    public static NotificationType fromValue(String value) {
        for (NotificationType t : values()) {
            if (t.value.equals(value)) {
                return t;
            }
        }
        throw new IllegalArgumentException("unknown notification type " + value);
    }
}
