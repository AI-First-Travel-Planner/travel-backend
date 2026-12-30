package com.aitravelplanner.realtime.application;

import com.aitravelplanner.common.id.UuidV7;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Hàng gửi có giới hạn của một socket ({@code realtime-api.md} v0.1 §3). Mỗi lúc chỉ một luồng gửi, theo thứ tự xếp
 * hàng. Nội dung dựng ngay trước khi gửi, sau khi kiểm lại phiên, nên quyền mất giữa chừng thì không phát. Biết mất khung
 * ⇒ {@code resync}; không gửi được ⇒ đóng {@code 1011}. Log chỉ loại lỗi, không khung, không token.
 */
public final class RealtimeConnection {

    public static final int MAX_FRAME_BYTES = 16 * 1024;
    static final int MAX_QUEUED = 64;
    static final Duration MAX_SILENCE = Duration.ofSeconds(60);
    static final int HEARTBEAT_SECONDS = 25;

    static final int CLOSE_GOING_AWAY = 1001;
    static final int CLOSE_CANNOT_SYNC = 1011;
    static final int CLOSE_SESSION_ENDED = 4401;
    static final int CLOSE_ACCOUNT_GONE = 4403;
    static final int CLOSE_SILENT = 4408;
    static final int CLOSE_REPLACED = 4409;

    private static final String HELLO = "hello";
    private static final String PONG = "pong";
    private static final String RESYNC = "resync";
    private static final Logger log = LoggerFactory.getLogger(RealtimeConnection.class);

    /** Đường dây thật, để phần này không phụ thuộc thư viện WebSocket. */
    public interface Socket {

        void send(String frame) throws IOException;

        void close(int code);
    }

    private record Hello(Instant serverTime, int heartbeatSeconds) {
    }

    private record Resync(String scope) {
    }

    private record Frame(String type, UUID id, Object data) {
    }

    /** {@code data} rỗng lúc gửi ⇒ người nhận không còn quyền, bỏ khung. */
    private record Item(String type, boolean isChat, Supplier<Optional<Object>> data) {
    }

    private final RealtimeTickets.Grant grant;
    private final Socket socket;
    private final RealtimeSessionCheck check;
    private final ObjectMapper json;
    private final Clock clock;
    private final Executor executor;
    private final Semaphore builders;
    private final Consumer<RealtimeConnection> onClose;

    private final Deque<Item> queue = new ArrayDeque<>();
    private boolean draining = true;
    private boolean closed;
    private volatile Instant lastSeen;

    /** Hàng đã có sẵn {@code hello}; chưa gửi gì tới khi {@link #start()}. */
    RealtimeConnection(RealtimeTickets.Grant grant, Socket socket, RealtimeSessionCheck check, ObjectMapper json,
                       Clock clock, Executor executor, Semaphore builders, Consumer<RealtimeConnection> onClose) {
        this.grant = grant;
        this.socket = socket;
        this.check = check;
        this.json = json;
        this.clock = clock;
        this.executor = executor;
        this.builders = builders;
        this.onClose = onClose;
        this.lastSeen = clock.instant();
        queue.add(new Item(HELLO, false, () -> Optional.of(
                new Hello(clock.instant().truncatedTo(ChronoUnit.MILLIS), HEARTBEAT_SECONDS))));
    }

    UUID accountId() {
        return grant.accountId();
    }

    UUID deviceId() {
        return grant.deviceId();
    }

    String token() {
        return grant.token();
    }

    /** Gọi sau khi đã vào danh sách: khung phát từ lúc này xếp sau {@code hello}, không lọt giữa. */
    void start() {
        run(this::drain);
    }

    /** App vừa gửi gì đó. */
    public void seen() {
        lastSeen = clock.instant();
    }

    boolean isSilent(Instant now) {
        return now.isAfter(lastSeen.plus(MAX_SILENCE));
    }

    public void pong() {
        synchronized (this) {
            if (queue.stream().anyMatch(i -> i.type().equals(PONG))) {
                return;
            }
        }
        offer(new Item(PONG, false, () -> Optional.of(Map.of())));
    }

    void chat(String type, Supplier<Optional<Object>> data) {
        offer(new Item(type, true, data));
    }

    /** Đóng một lần; chưa gửi xong thì bỏ hàng. */
    public void close(int code) {
        if (markClosed()) {
            run(() -> socket.close(code));
        }
    }

    /** Đầu kia đã đóng. */
    public void closedByPeer() {
        markClosed();
    }

    private boolean markClosed() {
        synchronized (this) {
            if (closed) {
                return false;
            }
            closed = true;
            queue.clear();
        }
        onClose.accept(this);
        return true;
    }

    private void offer(Item item) {
        synchronized (this) {
            if (closed) {
                return;
            }
            if (item.isChat() && queue.size() >= MAX_QUEUED) {
                queue.removeIf(Item::isChat);
                addResync();
            } else {
                queue.add(item);
            }
            if (draining) {
                return;
            }
            draining = true;
        }
        run(this::drain);
    }

    private void addResync() {
        if (queue.stream().noneMatch(i -> i.type().equals(RESYNC))) {
            queue.add(new Item(RESYNC, false, () -> Optional.of(new Resync("all"))));
        }
    }

    /** Mỗi lượt một khung rồi nhường luồng, để kết nối nhiều khung không giữ chỗ của kết nối khác. */
    private void drain() {
        Item item;
        synchronized (this) {
            item = queue.poll();
            if (item == null) {
                draining = false;
                return;
            }
        }
        String frame;
        builders.acquireUninterruptibly();
        try {
            frame = frameOf(item);
        } finally {
            builders.release();
        }
        if (frame != null) {
            write(item.type(), frame);
        }
        run(this::drain);
    }

    /** @return {@code null} ⇒ không có gì để gửi */
    private String frameOf(Item item) {
        switch (check.stateOf(grant.token(), grant.accountId())) {
            case SESSION_ENDED -> close(CLOSE_SESSION_ENDED);
            case ACCOUNT_GONE -> close(CLOSE_ACCOUNT_GONE);
            case UNKNOWN -> close(CLOSE_CANNOT_SYNC);
            case ACTIVE -> {
                return build(item);
            }
        }
        return null;
    }

    private String build(Item item) {
        String frame;
        try {
            Optional<Object> data = item.data().get();
            if (data.isEmpty()) {
                return null;
            }
            frame = json.writeValueAsString(new Frame(item.type(), UuidV7.next(), data.get()));
        } catch (JsonProcessingException | RuntimeException e) {
            log.warn("realtime frame not built type={} error={}", item.type(), e.getClass().getSimpleName());
            lost();
            return null;
        }
        if (frame.getBytes(StandardCharsets.UTF_8).length > MAX_FRAME_BYTES) {
            log.warn("realtime frame too large type={}", item.type());
            lost();
            return null;
        }
        return frame;
    }

    private void write(String type, String frame) {
        synchronized (this) {
            if (closed) {
                return;
            }
        }
        try {
            socket.send(frame);
        } catch (IOException | RuntimeException e) {
            log.info("realtime send failed type={} error={}", type, e.getClass().getSimpleName());
            close(CLOSE_CANNOT_SYNC);
        }
    }

    private void lost() {
        synchronized (this) {
            if (!closed) {
                addResync();
            }
        }
    }

    private void run(Runnable work) {
        try {
            executor.execute(work);
        } catch (RejectedExecutionException stopping) {
            // Máy chủ đang dừng: RealtimeSessions đã đóng mọi socket.
            markClosed();
        }
    }
}
