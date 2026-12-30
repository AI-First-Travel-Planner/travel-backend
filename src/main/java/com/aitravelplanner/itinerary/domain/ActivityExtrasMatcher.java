package com.aitravelplanner.itinerary.domain;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiPredicate;

/**
 * Chuyển những gì người dùng gắn vào hoạt động sang lịch mới theo nơi ({@code itinerary-api.md} §2.6, TASK-190 §6.1). Mỗi hoạt
 * động cũ và mỗi hoạt động mới dùng tối đa một lần. Hàm thuần.
 */
public final class ActivityExtrasMatcher {

    private static final Comparator<Slot> BY_TIME = Comparator.comparing(Slot::date).thenComparing(Slot::start);

    private ActivityExtrasMatcher() {
    }

    public record Slot(UUID id, UUID placeId, LocalDate date, LocalTime start) {
    }

    public record Old(Slot slot, ActivityExtras extras) {
    }

    /** @return id hoạt động mới → giá trị được giữ; hoạt động mới không ghép được thì không có khoá */
    public static Map<UUID, ActivityExtras> match(List<Old> old, List<Slot> fresh) {
        List<Old> from = new ArrayList<>(old.stream().filter(o -> !o.extras().isEmpty())
                .sorted(Comparator.comparing(Old::slot, BY_TIME)).toList());
        List<Slot> to = new ArrayList<>(fresh.stream().sorted(BY_TIME).toList());
        Map<UUID, ActivityExtras> out = new HashMap<>();
        // Hết một lượt cho mọi hoạt động rồi mới sang lượt sau: hoạt động đã ghim luôn nhận lại đúng giá trị của nó
        pass(from, to, out, (a, b) -> a.date().equals(b.date()) && a.start().equals(b.start()));
        pass(from, to, out, (a, b) -> a.date().equals(b.date()));
        pass(from, to, out, (a, b) -> true);
        return out;
    }

    private static void pass(List<Old> from, List<Slot> to, Map<UUID, ActivityExtras> out,
                             BiPredicate<Slot, Slot> same) {
        from.removeIf(o -> {
            Slot found = to.stream().filter(n -> n.placeId().equals(o.slot().placeId()) && same.test(o.slot(), n))
                    .findFirst().orElse(null);
            if (found == null) {
                return false;
            }
            to.remove(found);
            out.put(found.id(), o.extras());
            return true;
        });
    }
}
