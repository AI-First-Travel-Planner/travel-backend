package com.aitravelplanner.common.idempotency;

import org.springframework.stereotype.Component;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Điểm chèn lỗi ở ranh giới ghi tài nguyên ↔ chốt idempotency (BUG-003). Chỉ test đặt; mặc định không làm gì.
 * "Chết" = ném lỗi và bỏ bước dọn dẹp của interceptor, giống tiến trình dừng giữa chừng.
 */
@Component
public class IdempotencyFaults {

    /** Lỗi mô phỏng tiến trình dừng hoặc lỗi 5xx ở ranh giới. */
    public static class SimulatedFailure extends RuntimeException {
        SimulatedFailure(String message) {
            super(message);
        }
    }

    private enum Mode { NONE, CRASH_BEFORE_COMMIT, CRASH_AFTER_COMMIT, FAIL_AFTER_COMMIT, PAUSE_BEFORE_COMMIT }

    private volatile Mode mode = Mode.NONE;
    private volatile boolean suppressCleanup;
    private volatile CountDownLatch inside;
    private volatile CountDownLatch release;

    /** Dừng trước khi khoá bản ghi; mỗi lần đăng ký áp cho đúng một request, theo thứ tự tới điểm dừng. */
    private record Pause(CountDownLatch inside, CountDownLatch release, boolean failAfterRelease) {
    }

    private final Queue<Pause> beforeLock = new ConcurrentLinkedQueue<>();

    public void clear() {
        beforeLock.clear();
        mode = Mode.NONE;
        suppressCleanup = false;
        inside = null;
        release = null;
    }

    /** Lần tới: ném lỗi trong giao dịch, trước commit, và bỏ dọn dẹp (như tiến trình chết). */
    public void crashBeforeCommit() {
        mode = Mode.CRASH_BEFORE_COMMIT;
    }

    /** Lần tới: ném lỗi ngay sau commit, và bỏ dọn dẹp (như tiến trình chết). */
    public void crashAfterCommit() {
        mode = Mode.CRASH_AFTER_COMMIT;
    }

    /** Lần tới: ném lỗi ngay sau commit, dọn dẹp chạy bình thường (lỗi 5xx khi ghi response). */
    public void failAfterCommit() {
        mode = Mode.FAIL_AFTER_COMMIT;
    }

    /** Lần tới: dừng trong giao dịch (đang giữ khoá bản ghi) tới khi {@code release} mở. */
    public void pauseBeforeCommit(CountDownLatch inside, CountDownLatch release) {
        this.inside = inside;
        this.release = release;
        mode = Mode.PAUSE_BEFORE_COMMIT;
    }

    /**
     * Request tới lượt sẽ dừng ngay trước khi khoá bản ghi (chưa giữ khoá) tới khi {@code release} mở; sau đó ném lỗi
     * 5xx nếu {@code failAfterRelease}. Dùng dựng ca request cũ mất quyền trong khi request mới đã giành.
     */
    public void pauseBeforeLock(CountDownLatch inside, CountDownLatch release, boolean failAfterRelease) {
        beforeLock.add(new Pause(inside, release, failAfterRelease));
    }

    void beforeLock() {
        Pause p = beforeLock.poll();
        if (p == null) {
            return;
        }
        p.inside().countDown();
        try {
            p.release().await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (p.failAfterRelease()) {
            throw new SimulatedFailure("simulated failure of the stale owner");
        }
    }

    void beforeCommit() {
        Mode m = mode;
        if (m == Mode.CRASH_BEFORE_COMMIT) {
            mode = Mode.NONE;
            suppressCleanup = true;
            throw new SimulatedFailure("simulated crash before commit");
        }
        if (m == Mode.PAUSE_BEFORE_COMMIT) {
            mode = Mode.NONE;
            inside.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    void afterCommit() {
        Mode m = mode;
        if (m == Mode.CRASH_AFTER_COMMIT || m == Mode.FAIL_AFTER_COMMIT) {
            mode = Mode.NONE;
            suppressCleanup = m == Mode.CRASH_AFTER_COMMIT;
            throw new SimulatedFailure("simulated failure after commit");
        }
    }

    /** Interceptor hỏi trước khi dọn dẹp; {@code true} một lần sau khi mô phỏng tiến trình chết. */
    boolean consumeSuppressCleanup() {
        boolean s = suppressCleanup;
        suppressCleanup = false;
        return s;
    }
}
