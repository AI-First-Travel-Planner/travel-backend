package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.DayOrderOptimizer.Point;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Thay điểm có vé đắt để giảm chi phí một phương án (TASK-160 §6.3), tại chỗ như {@link DuplicateSwapper}: không bỏ điểm,
 * không dời hoạt động khác. Hàm thuần.
 */
public final class TicketReducer {

    /** Phương án sau khi thay và hoạt động đã bị thay. */
    public record Change(ScheduledPlan plan, Activity replaced) {
    }

    private TicketReducer() {
    }

    /**
     * Thay một điểm: vé đắt nhất trước, bằng nhau thì sớm hơn; không có nơi phù hợp thì xét điểm đắt kế tiếp. Nơi thay phải
     * có giá đã biết, không quá một nửa giá vé cũ.
     *
     * @param plans    mọi phương án, để không làm cặp nào dùng lại quá nửa địa điểm
     * @param index    phương án cần giảm
     * @param tried    địa điểm đã thử thay; hàm này thêm vào
     * @param ticketOf giá vé mỗi người, {@code null} ⇒ chưa có giá
     * @return rỗng khi không còn điểm nào thay được
     */
    public static Optional<Change> next(List<ScheduledPlan> plans, int index, Set<UUID> tried,
                                        Function<UUID, Long> ticketOf, DuplicateSwapper.Pool pool,
                                        DuplicateSwapper.Replace replace, Predicate<UUID> matchesInterest,
                                        Function<UUID, Point> pointOf) {
        DuplicateSwapper swapper = new DuplicateSwapper(plans, pool, replace, matchesInterest, pointOf);
        List<Activity> expensiveFirst = DuplicateSwapper.activities(plans.get(index)).stream()
                .filter(DuplicateSwapper::swappable).filter(a -> priceOf(a.place().id(), ticketOf) > 0)
                .sorted(Comparator.comparingLong((Activity a) -> -priceOf(a.place().id(), ticketOf))).toList();
        List<Set<UUID>> others = swapper.others(index);
        for (Activity old : expensiveFirst) {
            UUID oldId = old.place().id();
            if (!tried.add(oldId)) {
                continue;
            }
            long maxPrice = priceOf(oldId, ticketOf) / 2;
            Set<UUID> rest = new HashSet<>(swapper.chosen(index));
            rest.remove(oldId);
            if (swapper.tryReplace(index, old, id -> ticketOf.apply(id) == null || ticketOf.apply(id) > maxPrice
                    || others.stream().anyMatch(o -> OptionDiversity.wouldReuseMoreThanHalf(rest, o, id)))) {
                return Optional.of(new Change(swapper.plan(index), old));
            }
        }
        return Optional.empty();
    }

    /** Chưa có giá ⇒ 0: không có gì để giảm. */
    private static long priceOf(UUID id, Function<UUID, Long> ticketOf) {
        Long price = ticketOf.apply(id);
        return price == null ? 0 : price;
    }
}
