package com.aitravelplanner.realtime.application;

import com.aitravelplanner.account.application.SignedOutEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Đăng xuất ⇒ đóng kết nối và bỏ vé của đúng lần đăng nhập đó, kể cả khi App đã làm mới token sau lúc nối: đăng xuất chỉ
 * thu hồi token đang trình, còn kết nối giữ token cũ hơn ({@code realtime-api.md} v0.1 §1, TASK-202).
 */
@Component
public class RealtimeSignOut {

    private final RealtimeSessions sessions;
    private final RealtimeTickets tickets;
    private final RealtimeSessionCheck check;

    public RealtimeSignOut(RealtimeSessions sessions, RealtimeTickets tickets, RealtimeSessionCheck check) {
        this.sessions = sessions;
        this.tickets = tickets;
        this.check = check;
    }

    @TransactionalEventListener
    public void on(SignedOutEvent e) {
        tickets.discard(e.accountId(), token -> check.isSameSignIn(token, e.token()));
        sessions.of(e.accountId()).stream().filter(c -> check.isSameSignIn(c.token(), e.token()))
                .forEach(c -> c.close(RealtimeConnection.CLOSE_SESSION_ENDED));
    }
}
