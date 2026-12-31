package com.aitravelplanner.notification.application;

import com.aitravelplanner.collab.domain.CollabEvents;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.community.application.CommunityNotificationQueries;
import com.aitravelplanner.community.domain.CommunityEvents;
import com.aitravelplanner.community.domain.PostKind;
import com.aitravelplanner.notification.domain.NotificationRules;
import com.aitravelplanner.notification.domain.NotificationType;
import com.aitravelplanner.notification.persistence.NotificationRepository;
import com.aitravelplanner.planner.domain.PlanJobSucceeded;
import com.aitravelplanner.trip.application.TripDirectory;
import com.aitravelplanner.trip.domain.Trip;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Ghi hộp thông báo từ sự kiện của module khác ({@code notification-api.md} §1.1, §1.3; TASK-068). Chạy sau khi giao
 * dịch gốc commit, trong giao dịch riêng: lỗi ở đây chỉ ghi log, không làm hỏng việc của người dùng (thích, bình luận,
 * lượt tạo phương án). Mọi loại luôn ghi hộp; công tắc chỉ điều khiển đẩy (CQ-NT-01). Log chỉ id.
 */
@Component
public class NotificationRecorder {

    private static final Logger log = LoggerFactory.getLogger(NotificationRecorder.class);

    private final NotificationRepository notifications;
    private final CommunityNotificationQueries community;
    private final TripDirectory trips;
    private final PushEnqueuer push;
    private final TransactionTemplate tx;

    public NotificationRecorder(NotificationRepository notifications, CommunityNotificationQueries community,
                                TripDirectory trips, PushEnqueuer push, PlatformTransactionManager txManager) {
        this.push = push;
        this.notifications = notifications;
        this.community = community;
        this.trips = trips;
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onFollow(CommunityEvents.FollowCreated e) {
        safely("follow", () -> recordActed(e.followeeId(), e.followerId(), NotificationType.PROFILE_FOLLOWER_NEW,
                e.followerId(), e.at()));
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onLike(CommunityEvents.PostLiked e) {
        safely("like", () -> {
            UUID recipient = e.ownerId();
            UUID actor = e.likerId();
            if (recipient.equals(actor) || community.isBlockedEitherWay(recipient, actor)) {
                return;
            }
            tx.executeWithoutResult(s -> {
                notifications.lockRecipient(recipient);
                if (notifications.actedSince(recipient, NotificationType.FEED_LIKE_RECEIVED, e.postId(), null, actor,
                        e.at().minus(NotificationRules.DEDUPE_WINDOW))) {
                    return;
                }
                UUID group = notifications.findLikeGroup(recipient, e.postId(),
                        e.at().minus(NotificationRules.LIKE_GROUP_WINDOW)).orElse(null);
                if (group != null) {
                    notifications.addActor(group, actor, e.at());
                    return;
                }
                insert(recipient, NotificationType.FEED_LIKE_RECEIVED, e.postId(), e.kind(), null, null, actor,
                        e.at());
            });
        });
    }

    /**
     * Trả lời ⇒ {@code feed.reply.received} cho người viết bình luận được trả lời (còn xem được bài); bình luận ⇒
     * {@code feed.comment.received} cho chủ bài, trừ khi chủ bài đã nhận thông báo trả lời của chính bình luận này.
     */
    @TransactionalEventListener(fallbackExecution = true)
    public void onComment(CommunityEvents.CommentCreated e) {
        safely("comment", () -> {
            UUID author = e.authorId();
            UUID repliedTo = e.repliedToAuthorId();
            if (repliedTo != null && !repliedTo.equals(author) && !community.isBlockedEitherWay(repliedTo, author)
                    && community.canViewPost(e.postId(), repliedTo)) {
                tx.executeWithoutResult(s -> {
                    notifications.lockRecipient(repliedTo);
                    insert(repliedTo, NotificationType.FEED_REPLY_RECEIVED, e.postId(), e.kind(), e.commentId(),
                            null, author, e.at());
                });
            }
            UUID owner = e.ownerId();
            if (!owner.equals(author) && !owner.equals(repliedTo) && !community.isBlockedEitherWay(owner, author)) {
                tx.executeWithoutResult(s -> {
                    notifications.lockRecipient(owner);
                    insert(owner, NotificationType.FEED_COMMENT_RECEIVED, e.postId(), e.kind(), e.commentId(), null,
                            author, e.at());
                });
            }
        });
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onPlanJobSucceeded(PlanJobSucceeded e) {
        safely("plan", () -> {
            Trip trip = trips.findAll(List.of(e.tripId())).get(e.tripId());
            if (trip == null) {
                return; // chuyến vừa bị xoá
            }
            String destination = destinationLabel(trip);
            tx.executeWithoutResult(s -> {
                notifications.lockRecipient(trip.accountId());
                UUID id = UuidV7.next();
                notifications.insert(new NotificationRepository.New(id, trip.accountId(),
                        NotificationType.PLAN_JOB_COMPLETED, e.tripId(), e.jobId(), null, null, null, null,
                        e.optionCount(), destination,
                        e.at()));
                push.enqueue(id, trip.accountId(), NotificationType.PLAN_JOB_COMPLETED, e.at());
                notifications.trim(trip.accountId(), NotificationRules.MAX_PER_RECIPIENT);
            });
        });
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onInvited(CollabEvents.Invited e) {
        safely("invitation", () -> recordTrip(e.inviteeId(), e.inviterId(), NotificationType.TRIP_INVITATION_RECEIVED,
                e.tripId(), e.at()));
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onJoinRequested(CollabEvents.JoinRequested e) {
        safely("join-request", () -> recordTrip(e.ownerId(), e.applicantId(),
                NotificationType.TRIP_JOIN_REQUEST_RECEIVED, e.tripId(), e.at()));
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onJoinApproved(CollabEvents.JoinApproved e) {
        safely("join-approved", () -> recordTrip(e.applicantId(), e.ownerId(),
                NotificationType.TRIP_JOIN_REQUEST_APPROVED, e.tripId(), e.at()));
    }

    /** Mỗi người làm, mỗi chuyến, mỗi loại: tối đa một thông báo trong 24 giờ. */
    private void recordTrip(UUID recipient, UUID actor, NotificationType type, UUID tripId, Instant at) {
        Trip trip = trips.findAll(List.of(tripId)).get(tripId);
        if (trip == null || recipient.equals(actor) || community.isBlockedEitherWay(recipient, actor)) {
            return;
        }
        String destination = destinationLabel(trip);
        tx.executeWithoutResult(s -> {
            notifications.lockRecipient(recipient);
            if (notifications.actedOnTripSince(recipient, type, tripId, actor,
                    at.minus(NotificationRules.DEDUPE_WINDOW))) {
                return;
            }
            UUID id = UuidV7.next();
            notifications.insert(new NotificationRepository.New(id, recipient, type, tripId, null, null, null, null,
                    null, null, destination, at));
            notifications.addActor(id, actor, at);
            push.enqueue(id, recipient, type, at);
            notifications.trim(recipient, NotificationRules.MAX_PER_RECIPIENT);
        });
    }

    private static String destinationLabel(Trip trip) {
        String names = trip.destinations().stream().sorted(Comparator.comparingInt(Trip.Stop::order))
                .map(Trip.Stop::name).collect(Collectors.joining(", "));
        return names.length() > 300 ? names.substring(0, 300) : names;
    }

    /** Theo dõi: không tự báo mình, không khi chặn hai chiều, chống lặp 24 giờ. */
    private void recordActed(UUID recipient, UUID actor, NotificationType type, UUID targetAccountId,
                             Instant at) {
        if (recipient.equals(actor) || community.isBlockedEitherWay(recipient, actor)) {
            return;
        }
        tx.executeWithoutResult(s -> {
            notifications.lockRecipient(recipient);
            if (notifications.actedSince(recipient, type, null, targetAccountId, actor,
                    at.minus(NotificationRules.DEDUPE_WINDOW))) {
                return;
            }
            insert(recipient, type, null, null, null, targetAccountId, actor, at);
        });
    }

    /** Gọi trong giao dịch đang giữ khoá người nhận. */
    private void insert(UUID recipient, NotificationType type, UUID postId, PostKind postKind, UUID commentId,
                        UUID targetAccountId, UUID actor, Instant at) {
        UUID id = UuidV7.next();
        notifications.insert(new NotificationRepository.New(id, recipient, type, null, null, postId, postKind,
                commentId, targetAccountId, null, null, at));
        notifications.addActor(id, actor, at);
        // Lượt thích gộp vào thông báo có sẵn không đẩy lại: chỉ đẩy lần đầu (§1.3).
        push.enqueue(id, recipient, type, at);
        notifications.trim(recipient, NotificationRules.MAX_PER_RECIPIENT);
    }

    private static void safely(String kind, Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            // Người nhận hoặc người làm vừa xoá tài khoản (khoá ngoại), CSDL lỗi...: bỏ thông báo, giữ việc gốc.
            log.warn("notification not recorded kind={} error={}", kind, e.getClass().getSimpleName());
        }
    }
}
