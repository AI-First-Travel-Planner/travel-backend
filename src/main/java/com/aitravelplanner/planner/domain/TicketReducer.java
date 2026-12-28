package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.DayOrderOptimizer.Point;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/** Thay điểm có vé đắt để giảm chi phí một phương án (TASK-160 §6.3). */
public final class TicketReducer {

    /** Phương án sau khi thay và hoạt động đã bị thay. */
    public record Change(ScheduledPlan plan, Activity replaced) {
    }

    private TicketReducer() {
    }

    public static Optional<Change> next(List<ScheduledPlan> plans, int index, Set<UUID> tried,
                                        Function<UUID, Long> ticketOf, DuplicateSwapper.Pool pool,
                                        DuplicateSwapper.Replace replace, Predicate<UUID> matchesInterest,
                                        Function<UUID, Point> pointOf) {
        return Optional.empty();
    }
}
