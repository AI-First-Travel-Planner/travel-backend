package com.aitravelplanner.realtime.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Vé mở WebSocket ({@code realtime-api.md} v0.1 §2.1, ADR-E14): sống 30 giây, đổi đúng một lần, tối đa 20 vé/phút mỗi
 * tài khoản. Chỉ ở bộ nhớ của một replica. Không log vé, không log token đi kèm.
 */
@Component
@EnableScheduling
public class RealtimeTickets {

    public static final Duration TTL = Duration.ofSeconds(30);
    static final int MAX_PER_MINUTE = 20;
    private static final Duration WINDOW = Duration.ofSeconds(60);
    private static final int BYTES = 32;

    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Issued> open = new HashMap<>();
    private final Map<UUID, Deque<Instant>> issuedAt = new HashMap<>();

    public RealtimeTickets(Clock clock) {
        this.clock = clock;
    }

    /** Phiên đã xác thực mà vé mang theo. */
    public record Grant(UUID accountId, UUID deviceId, String token) {

        @Override
        public String toString() {
            return "Grant[]";
        }
    }

    private record Issued(Grant grant, Instant expiresAt) {
    }

    public synchronized String issue(Grant grant) {
        Instant now = clock.instant();
        Deque<Instant> recent = issuedAt.computeIfAbsent(grant.accountId(), k -> new ArrayDeque<>());
        dropOld(recent, now);
        if (recent.size() >= MAX_PER_MINUTE) {
            throw new ApiException(ErrorCode.COMMON_RATE_LIMITED, Map.of(),
                    Math.max(1, Duration.between(now, recent.peekFirst().plus(WINDOW)).toSeconds() + 1));
        }
        recent.addLast(now);
        byte[] raw = new byte[BYTES];
        random.nextBytes(raw);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        open.put(ticket, new Issued(grant, now.plus(TTL)));
        return ticket;
    }

    /** Đổi vé. Sai, hết hạn, đã đổi ⇒ rỗng. */
    public synchronized Optional<Grant> redeem(String ticket) {
        Issued issued = ticket == null ? null : open.remove(ticket);
        return issued == null || !clock.instant().isBefore(issued.expiresAt()) ? Optional.empty()
                : Optional.of(issued.grant());
    }

    /** Bỏ vé chưa đổi của {@code accountId} có token khớp {@code token}. */
    synchronized void discard(UUID accountId, Predicate<String> token) {
        open.values().removeIf(i -> i.grant().accountId().equals(accountId) && token.test(i.grant().token()));
    }

    @Scheduled(fixedDelayString = "${app.realtime.sweep-delay-ms:10000}")
    public synchronized void purge() {
        Instant now = clock.instant();
        open.values().removeIf(i -> !now.isBefore(i.expiresAt()));
        issuedAt.values().removeIf(recent -> {
            dropOld(recent, now);
            return recent.isEmpty();
        });
    }

    synchronized int size() {
        return open.size() + issuedAt.size();
    }

    private static void dropOld(Deque<Instant> recent, Instant now) {
        while (!recent.isEmpty() && !now.isBefore(recent.peekFirst().plus(WINDOW))) {
            recent.removeFirst();
        }
    }
}
