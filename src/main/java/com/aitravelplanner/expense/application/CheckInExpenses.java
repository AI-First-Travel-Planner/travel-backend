package com.aitravelplanner.expense.application;

import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.expense.domain.Expense;
import com.aitravelplanner.expense.domain.ExpenseCategory;
import com.aitravelplanner.expense.persistence.ExpenseStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Khoản chi do bài check-in tạo ({@code community-api.md} v0.6 §2.12, CQ-E07, TASK-220). Mỗi bài tối đa một khoản. Người
 * gọi đang giữ khoá ghi dòng chuyến, như mọi lần ghi khoản chi. Không log mô tả, số tiền.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class CheckInExpenses {

    private static final Logger log = LoggerFactory.getLogger(CheckInExpenses.class);

    private final ExpenseStore store;
    private final Clock clock;

    public CheckInExpenses(ExpenseStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    /** Bài đang gắn chuyến, đủ để ghi thành khoản chi. */
    public record Source(UUID checkInId, UUID tripId, UUID author, ExpenseCategory category, String placeName,
                         LocalDate visitedOn) {

        /** Chỉ id. */
        @Override
        public String toString() {
            return "Source[checkInId=" + checkInId + "]";
        }
    }

    /** Bài vừa gắn chuyến; bài không ghi chi phí ⇒ không tạo gì. */
    public void add(Source s, Long costVnd) {
        if (costVnd == null) {
            return;
        }
        Expense e = new Expense(UuidV7.next(), s.tripId(), costVnd, s.category(), describe(s.placeName()),
                s.visitedOn(), null, s.author(), 1, now());
        store.insertForCheckIn(e, s.checkInId());
        log.info("Expense created from check-in tripId={} expenseId={}", s.tripId(), e.id());
    }

    /**
     * Chi phí của bài đổi. Khoản đã sửa tay hoặc đã xoá tay ở Chi tiêu thì để nguyên; chỉ tạo mới khi trước đó bài chưa ghi
     * chi phí.
     */
    public void costChanged(Source s, Long oldCostVnd, Long newCostVnd) {
        if (Objects.equals(oldCostVnd, newCostVnd)) {
            return;
        }
        Optional<ExpenseStore.FromCheckIn> current = store.ofCheckIn(s.checkInId());
        if (current.isEmpty()) {
            if (oldCostVnd == null) {
                add(s, newCostVnd);
            }
        } else if (!current.get().editedByHand()) {
            if (newCostVnd == null) {
                remove(s.checkInId());
            } else {
                store.updateAmount(current.get().id(), newCostVnd, now());
            }
        }
    }

    /** Gỡ chuyến hoặc xoá bài: xoá khoản chi bài đã tạo, kể cả khi đã sửa tay. */
    public void remove(UUID checkInId) {
        store.deleteOfCheckIn(checkInId);
    }

    /** Mô tả là tên nơi, cắt theo giới hạn của khoản chi. */
    private static String describe(String placeName) {
        int length = placeName.codePointCount(0, placeName.length());
        return length <= ExpenseInput.DESCRIPTION_MAX ? placeName
                : placeName.substring(0, placeName.offsetByCodePoints(0, ExpenseInput.DESCRIPTION_MAX));
    }

    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.MILLIS);
    }
}
