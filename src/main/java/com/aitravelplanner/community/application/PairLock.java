package com.aitravelplanner.community.application;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/**
 * Khoá giao dịch theo cặp tài khoản ({@code pg_advisory_xact_lock}), cùng khoá cho {@code (a, b)} và {@code (b, a)}.
 * Mọi giao dịch ghi theo dõi hoặc chặn của cùng cặp lấy khoá này trước khi đọc, ghi, nên chạy tuần tự kể cả ở
 * READ COMMITTED (NFR-BE-18, TASK-047, TASK-048). Giữ tới hết giao dịch; gọi ngoài giao dịch là lỗi lập trình.
 */
@Component
public class PairLock {

    private final JdbcTemplate jdbc;

    public PairLock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void lock(UUID a, UUID b) {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(?)", key(a, b));
    }

    /** 64 bit đầu của SHA-256 trên hai id đã sắp thứ tự. */
    public static long key(UUID a, UUID b) {
        UUID first = a.compareTo(b) <= 0 ? a : b;
        UUID second = first == a ? b : a;
        ByteBuffer buf = ByteBuffer.allocate(32);
        buf.putLong(first.getMostSignificantBits()).putLong(first.getLeastSignificantBits())
                .putLong(second.getMostSignificantBits()).putLong(second.getLeastSignificantBits());
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(buf.array());
            return ByteBuffer.wrap(digest).getLong();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
