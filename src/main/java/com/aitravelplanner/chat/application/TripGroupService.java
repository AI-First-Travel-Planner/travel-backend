package com.aitravelplanner.chat.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.chat.application.ChatService.OpenResult;
import com.aitravelplanner.chat.persistence.ChatConversationRepository;
import com.aitravelplanner.chat.persistence.ChatConversationRepository.Opened;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.trip.application.TripMemberService;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.TripMemberEvents;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Nhóm chat của chuyến ({@code chat-api.md} v0.3 §1.5, §2.12, TASK-214). Người trong nhóm đi theo thành viên chuyến, ghi
 * trong cùng giao dịch với việc vào, ra. Thứ tự khoá: chuyến → cuộc. Xoá chuyến thì nhóm và tin đi theo khoá ngoại, ảnh
 * trong tin hết người giữ nên bộ dọn ảnh tự xoá.
 */
@Service
public class TripGroupService {

    private final ChatConversationRepository conversations;
    private final ChatAccess access;
    private final ChatViews views;
    private final TripService trips;
    private final TripMemberService members;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final Clock clock;

    public TripGroupService(ChatConversationRepository conversations, ChatAccess access, ChatViews views,
                            TripService trips, TripMemberService members, ApplicationEventPublisher events,
                            TransactionTemplate tx, Clock clock) {
        this.conversations = conversations;
        this.access = access;
        this.views = views;
        this.trips = trips;
        this.members = members;
        this.events = events;
        this.tx = tx;
        this.clock = clock;
    }

    /** Không phải thành viên ⇒ {@code TRIP_NOT_FOUND}. */
    public OpenResult open(AccountRef me, String tripId) {
        return tx.execute(s -> {
            // Khoá chia sẻ dòng chuyến: không ai vào hoặc ra giữa lúc lập nhóm.
            Opened group = ensure(trips.lockForRead(me, tripId).id());
            return new OpenResult(views.conversation(access.require(group.id(), me.id()), me.id()), group.created());
        });
    }

    @EventListener
    public void on(TripMemberEvents.Joined e) {
        Opened group = ensure(e.tripId());
        if (!group.created()) {
            add(group.id(), e.accountId());
        }
    }

    @EventListener
    public void on(TripMemberEvents.Left e) {
        conversations.groupOf(e.tripId()).filter(id -> conversations.removeFromGroup(id, e.accountId()))
                .ifPresent(id -> events.publishEvent(new ChatEvents.GroupLeft(id, e.accountId())));
    }

    private Opened ensure(UUID tripId) {
        Opened group = conversations.openGroup(tripId, now(), UuidV7.next());
        if (group.created()) {
            members.accountsOf(tripId).forEach(account -> add(group.id(), account));
        }
        return group;
    }

    private void add(UUID group, UUID account) {
        if (conversations.addToGroup(group, account, now())) {
            events.publishEvent(new ChatEvents.GroupJoined(group, account));
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }
}
