package com.aitravelplanner.notification.application;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.chat.application.ChatNotificationQueries;
import com.aitravelplanner.collab.application.CollabNotificationQueries;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.application.CommunityNotificationQueries;
import com.aitravelplanner.community.domain.PostKind;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.notification.domain.NotificationRules;
import com.aitravelplanner.notification.domain.NotificationTexts;
import com.aitravelplanner.notification.domain.NotificationType;
import com.aitravelplanner.notification.domain.TargetKind;
import com.aitravelplanner.notification.persistence.NotificationRepository;
import com.aitravelplanner.notification.persistence.NotificationRepository.Row;
import com.aitravelplanner.planner.application.PlanOptionService;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.MemberRole;
import com.aitravelplanner.trip.persistence.TripMemberStore.Membership;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Hộp thông báo ({@code notification-api.md} §2.1–2.4, TASK-068). Mọi đọc bỏ thông báo quá 90 ngày và người làm chặn
 * hai chiều với người nhận. Chữ dựng lúc trả, có tên người nên không ghi log.
 */
@Service
public class NotificationService {

    private final NotificationRepository notifications;
    private final CommunityNotificationQueries community;
    private final ChatNotificationQueries chat;
    private final CollabNotificationQueries collab;
    private final TripService trips;
    private final PlanOptionService planOptions;
    private final AccountService accounts;
    private final TransactionTemplate tx;
    private final Clock clock;

    public NotificationService(NotificationRepository notifications, CommunityNotificationQueries community,
                               ChatNotificationQueries chat, CollabNotificationQueries collab,
                               TripService trips, PlanOptionService planOptions,
                               AccountService accounts, TransactionTemplate tx, Clock clock) {
        this.notifications = notifications;
        this.community = community;
        this.chat = chat;
        this.collab = collab;
        this.trips = trips;
        this.planOptions = planOptions;
        this.accounts = accounts;
        this.tx = tx;
        this.clock = clock;
    }

    public Page list(AccountRef caller, boolean unreadOnly, int limit, int offset) {
        UUID me = caller.id();
        Set<UUID> hidden = community.blockedEitherWay(me);
        Instant since = since();
        List<Row> rows = tx.execute(s -> notifications.page(me, hidden, since, unreadOnly, limit, offset));
        long total = Objects.requireNonNull(tx.execute(s -> notifications.count(me, hidden, since, unreadOnly)));
        return new Page(views(rows, me, hidden), limit, offset, total);
    }

    /** Đã đọc ⇒ giữ {@code readAt} cũ. Không có, của người khác, quá hạn, bị ẩn vì chặn ⇒ {@code 404}. */
    public ReadResult read(AccountRef caller, String rawId) {
        UUID me = caller.id();
        UUID id = parse(rawId);
        Set<UUID> hidden = community.blockedEitherWay(me);
        Instant since = since();
        Row row = tx.execute(s -> {
            notifications.findVisible(me, id, hidden, since)
                    .orElseThrow(() -> new ApiException(ErrorCode.NOTIFICATION_NOT_FOUND));
            notifications.markRead(id, now());
            return notifications.findVisible(me, id, hidden, since).orElseThrow();
        });
        return new ReadResult(views(List.of(row), me, hidden).get(0), unread(me, hidden, since));
    }

    public ReadAllResult readAll(AccountRef caller) {
        UUID me = caller.id();
        Set<UUID> hidden = community.blockedEitherWay(me);
        Instant since = since();
        int marked = Objects.requireNonNull(tx.execute(s -> notifications.markAllRead(me, hidden, since, now())));
        return new ReadAllResult(marked, unread(me, hidden, since));
    }

    public long unreadCount(AccountRef caller) {
        UUID me = caller.id();
        return unread(me, community.blockedEitherWay(me), since());
    }

    private long unread(UUID me, Set<UUID> hidden, Instant since) {
        return Objects.requireNonNull(tx.execute(s -> notifications.count(me, hidden, since, true)));
    }

    private List<View> views(List<Row> rows, UUID me, Set<UUID> hidden) {
        List<UUID> actorIds = rows.stream().map(Row::latestActorId).filter(Objects::nonNull).distinct().toList();
        Map<UUID, ProfileSummary> actors = actorIds.isEmpty() ? Map.of() : community.summaries(actorIds, me);
        Set<UUID> visiblePosts = community.visiblePosts(rows.stream()
                .filter(r -> r.targetKind() == TargetKind.POST).map(Row::postId).distinct().toList(), me);
        Set<UUID> pendingJobs = planOptions.jobsWithPendingOptions(rows.stream()
                .filter(r -> r.targetKind() == TargetKind.PLAN_OPTIONS).map(Row::jobId).distinct().toList());
        Set<UUID> openChats = chat.openable(rows.stream()
                .filter(r -> r.targetKind() == TargetKind.CHAT_CONVERSATION).map(Row::conversationId).distinct()
                .toList(), me);
        Set<UUID> inviting = collab.tripsInviting(me, tripIds(rows, TargetKind.TRIP_INVITATIONS));
        Map<UUID, Membership> joined = trips.memberships(new AccountRef(me), rows.stream()
                .filter(r -> r.targetKind() == TargetKind.TRIP || r.targetKind() == TargetKind.TRIP_MEMBERS
                        || r.targetKind() == TargetKind.PLAN_OPTIONS)
                .map(Row::tripId).distinct().toList());
        return rows.stream().map(r -> {
            ProfileSummary actor = r.latestActorId() == null ? null : actors.get(r.latestActorId());
            boolean available = switch (r.targetKind()) {
                case POST -> visiblePosts.contains(r.postId());
                case PLAN_OPTIONS -> pendingJobs.contains(r.jobId()) && joined.containsKey(r.tripId());
                case CHAT_CONVERSATION -> openChats.contains(r.conversationId());
                case TRIP_INVITATIONS -> inviting.contains(r.tripId());
                case TRIP_MEMBERS -> joined.containsKey(r.tripId())
                        && joined.get(r.tripId()).role() == MemberRole.OWNER;
                case TRIP -> joined.containsKey(r.tripId());
                case PROFILE -> !hidden.contains(r.targetAccountId()) && accounts.exists(r.targetAccountId());
            };
            int grouped = switch (r.type()) {
                case PLAN_JOB_COMPLETED -> 1;
                case CHAT_MESSAGE_RECEIVED -> r.messageCount();
                default -> Math.max(1, r.actorCount());
            };
            NotificationTexts.Text text = NotificationTexts.inbox(r.type(),
                    actor == null ? null : actor.displayName(), grouped, r.optionCount(), r.destinationLabel(),
                    r.postKind() == PostKind.CHECK_IN);
            return new View(r.id(), r.type(), text.title(), text.body(), actor, grouped,
                    new Target(r.targetKind(), available,
                            // Người được mời chưa ở trong chuyến: không đưa id chuyến ra ngoài.
                            r.targetKind() == TargetKind.TRIP_INVITATIONS ? null : r.tripId(), r.jobId(), r.postId(), r.commentId(),
                            r.targetAccountId(), r.conversationId()),
                    r.readAt(), r.createdAt());
        }).toList();
    }

    private static List<UUID> tripIds(List<Row> rows, TargetKind kind) {
        return rows.stream().filter(r -> r.targetKind() == kind).map(Row::tripId).distinct().toList();
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }

    private Instant since() {
        return clock.instant().minus(NotificationRules.RETENTION);
    }

    private static UUID parse(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            throw new ApiException(ErrorCode.NOTIFICATION_NOT_FOUND);
        }
    }

    /** {@code Notification} (§3.1). */
    public record View(UUID id, NotificationType type, String title, String body, ProfileSummary actor,
                       int groupedCount, Target target, Instant readAt, Instant createdAt) {
    }

    /** {@code NotificationTarget} (§3.2); field không dùng là {@code null}. */
    public record Target(TargetKind kind, boolean available, UUID tripId, UUID jobId, UUID postId, UUID commentId,
                         UUID accountId, UUID conversationId) {
    }

    public record Page(List<View> items, int limit, int offset, long total) {
    }

    public record ReadResult(View notification, long unreadCount) {
    }

    public record ReadAllResult(int markedCount, long unreadCount) {
    }
}
