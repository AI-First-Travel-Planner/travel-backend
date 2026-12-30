package com.aitravelplanner.realtime.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.CustomizableThreadFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Các kết nối đang mở của một replica ({@code realtime-api.md} v0.1 §1, ADR-E14): tối đa 5 thiết bị mỗi tài khoản, mỗi
 * thiết bị một kết nối. Giữ chỗ trước khi trả {@code 101}, nên nhiều lần bắt tay cùng lúc không vượt trần.
 */
@Component
@EnableScheduling
public class RealtimeSessions implements SmartLifecycle {

    static final int MAX_DEVICES = 5;
    /** Bắt tay không xong trong chừng này thì chỗ đã giữ được trả lại. */
    static final Duration HOLD = Duration.ofSeconds(10);
    /** Mỗi luồng có thể bị một máy mạng yếu giữ tới hết hạn gửi, nên nhiều hơn hẳn số việc chạm CSDL cùng lúc. */
    private static final int SENDERS = 64;
    /** Kiểm phiên và dựng khung cùng lúc, để không chiếm hết kết nối CSDL của API. */
    private static final int BUILDERS = 4;
    private static final int STOP_SECONDS = 5;

    private final RealtimeSessionCheck check;
    private final ObjectMapper json;
    private final Clock clock;
    private final ExecutorService senders;
    private final Semaphore builders = new Semaphore(BUILDERS);

    private final Map<UUID, Map<UUID, RealtimeConnection>> open = new HashMap<>();
    private final Map<UUID, Map<UUID, Instant>> held = new HashMap<>();
    private volatile boolean running;

    @Autowired
    public RealtimeSessions(RealtimeSessionCheck check, ObjectMapper json, Clock clock) {
        this(check, json, clock, senderPool());
    }

    private static ExecutorService senderPool() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(SENDERS, SENDERS, 30, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), new CustomizableThreadFactory("realtime-"));
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    RealtimeSessions(RealtimeSessionCheck check, ObjectMapper json, Clock clock, ExecutorService senders) {
        this.check = check;
        this.json = json;
        this.clock = clock;
        this.senders = senders;
    }

    /** Giữ chỗ cho một lần bắt tay. {@code false} ⇒ đã đủ thiết bị khác. */
    public synchronized boolean hold(UUID accountId, UUID deviceId) {
        Instant now = clock.instant();
        if (devicesBesides(accountId, deviceId, now) >= MAX_DEVICES) {
            return false;
        }
        held.computeIfAbsent(accountId, k -> new HashMap<>()).put(deviceId, now.plus(HOLD));
        return true;
    }

    /** Đã {@code 101}: gửi {@code hello}, đóng kết nối cũ của cùng thiết bị. */
    public RealtimeConnection open(RealtimeTickets.Grant grant, RealtimeConnection.Socket socket) {
        RealtimeConnection connection = new RealtimeConnection(grant, socket, check, json, clock, senders,
                builders, this::remove);
        RealtimeConnection old = null;
        boolean full;
        synchronized (this) {
            // Bắt tay lâu hơn HOLD thì chỗ có thể đã về máy khác.
            full = !running || devicesBesides(grant.accountId(), grant.deviceId(), clock.instant()) >= MAX_DEVICES;
            release(grant.accountId(), grant.deviceId());
            if (!full) {
                old = open.computeIfAbsent(grant.accountId(), k -> new HashMap<>())
                        .put(grant.deviceId(), connection);
            }
        }
        if (full) {
            connection.close(RealtimeConnection.CLOSE_CANNOT_SYNC);
            return connection;
        }
        connection.start();
        if (old != null) {
            old.close(RealtimeConnection.CLOSE_REPLACED);
        }
        return connection;
    }

    public synchronized List<RealtimeConnection> of(UUID accountId) {
        return List.copyOf(open.getOrDefault(accountId, Map.of()).values());
    }

    @Scheduled(fixedDelayString = "${app.realtime.sweep-delay-ms:10000}")
    public void sweep() {
        Instant now = clock.instant();
        synchronized (this) {
            held.values().forEach(devices -> devices.values().removeIf(until -> !now.isBefore(until)));
            held.values().removeIf(Map::isEmpty);
        }
        all().stream().filter(c -> c.isSilent(now)).forEach(c -> c.close(RealtimeConnection.CLOSE_SILENT));
    }

    @Override
    public void start() {
        running = true;
    }

    /** Đóng trước khi máy chủ web dừng, để App nhận {@code 1001}. */
    @Override
    public void stop() {
        synchronized (this) {
            running = false;
        }
        all().forEach(c -> c.close(RealtimeConnection.CLOSE_GOING_AWAY));
        senders.shutdown();
        try {
            if (!senders.awaitTermination(STOP_SECONDS, TimeUnit.SECONDS)) {
                senders.shutdownNow();
            }
        } catch (InterruptedException e) {
            senders.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private synchronized List<RealtimeConnection> all() {
        return new ArrayList<>(open.values().stream().map(Map::values).flatMap(Collection::stream).toList());
    }

    private synchronized void remove(RealtimeConnection connection) {
        Map<UUID, RealtimeConnection> devices = open.get(connection.accountId());
        if (devices != null && devices.remove(connection.deviceId(), connection) && devices.isEmpty()) {
            open.remove(connection.accountId());
        }
    }

    private void release(UUID accountId, UUID deviceId) {
        Map<UUID, Instant> devices = held.get(accountId);
        if (devices != null && devices.remove(deviceId) != null && devices.isEmpty()) {
            held.remove(accountId);
        }
    }

    private int devicesBesides(UUID accountId, UUID deviceId, Instant now) {
        Set<UUID> devices = new HashSet<>(open.getOrDefault(accountId, Map.of()).keySet());
        held.getOrDefault(accountId, Map.of()).forEach((device, until) -> {
            if (now.isBefore(until)) {
                devices.add(device);
            }
        });
        devices.remove(deviceId);
        return devices.size();
    }
}
