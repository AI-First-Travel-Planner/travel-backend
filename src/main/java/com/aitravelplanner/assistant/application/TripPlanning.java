package com.aitravelplanner.assistant.application;

import com.aitravelplanner.assistant.domain.TripDraft;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.ai.AssistantModel;
import com.aitravelplanner.integrations.ai.AssistantModel.Intent;
import com.aitravelplanner.integrations.ai.AssistantModel.Plan;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Gom thông tin chuyến ở cuộc hỏi chung (TASK-205). AI viết lời đáp và đọc thông tin; câu hỏi tiếp theo do
 * {@link TripDraft} chọn, nên mỗi lần chỉ hỏi một điều và khớp {@code missing}.
 *
 * @param known {@code null} khi chưa bắt đầu gom
 * @param names các điểm đến lên lịch được
 */
record TripPlanning(TripDraft known, Map<UUID, String> names, LocalDate today) {

    /** Ngân sách không gửi AI ({@code assistant-api.md} §3.6): đọc câu mới không cần tới nó. */
    AssistantModel.Draft input() {
        return new AssistantModel.Draft(List.copyOf(names.values()), known == null ? null : new Plan(Intent.PLAN,
                known.destinations().stream().map(TripDraft.Stop::name).toList(), false, known.startDate(),
                known.endDate(), known.dayCount(), null, known.departureTime(), known.returnTime(),
                known.travelerCount(), known.interests().stream().map(Interest::value).toList(),
                value(known.preferredTransport()), value(known.intercityTransport())));
    }

    /** Điểm đến đã chọn, để vẫn gợi ý đúng nơi khi tin nêu điểm đến đã trôi khỏi phần lịch sử được đọc. */
    Stream<String> destinationNames() {
        return known == null ? Stream.empty() : known.destinations().stream().map(TripDraft.Stop::name);
    }

    /** Đang gom mà câu này có thêm thông tin thì vẫn là đang lên lịch, dù AI không nhận ra. */
    boolean applies(Plan plan) {
        return plan != null && (plan.intent() == Intent.PLAN || known != null
                && (plan.intent() == Intent.CANCEL || changes(plan)));
    }

    private boolean changes(Plan plan) {
        TripDraft.Merged merged = known.merge(said(plan), today);
        return merged.problem().isPresent() || !merged.draft().equals(known);
    }

    ReplyContent answer(Plan plan, String text, List<ReplyContent.Suggestion> suggestions) {
        if (plan.intent() == Intent.CANCEL) {
            TripDraft e = TripDraft.EMPTY;
            return new ReplyContent(null, text == null || text.isBlank() ? "Không sao, khi nào muốn đi bạn nhắn mình nhé."
                    : AssistantRules.cut(text.strip(), AssistantRules.MAX_ANSWER), suggestions, null,
                    new TripDraft(false, e.destinations(), null, null, null, null, null, null, null, e.interests(),
                            null, null));
        }
        TripDraft.Merged merged = (known == null ? TripDraft.EMPTY : known).merge(said(plan), today);
        String next = merged.draft().nextLine(merged.problem(), List.copyOf(names.values()));
        String lead = merged.problem().isPresent() ? "" : withoutQuestions(text);
        return new ReplyContent(null, lead.isEmpty() ? next
                : AssistantRules.cut(lead, AssistantRules.MAX_ANSWER - next.length() - 2) + " " + next, suggestions,
                null, merged.draft());
    }

    /** Bỏ câu hỏi của AI: câu hỏi do code chọn, hỏi hai lần thì rối. */
    private static String withoutQuestions(String text) {
        return text == null ? "" : Arrays.stream(text.strip().split("(?<=[.!?…])\\s+"))
                .filter(s -> !s.endsWith("?")).collect(Collectors.joining(" ")).strip();
    }

    private TripDraft.Said said(Plan p) {
        List<TripDraft.Stop> stops = new ArrayList<>();
        boolean unknown = p.unknownDestination();
        for (String name : p.destinations()) {
            Optional<Map.Entry<UUID, String>> found = names.entrySet().stream()
                    .filter(e -> e.getValue().equalsIgnoreCase(name.strip())).findFirst();
            found.ifPresent(e -> stops.add(new TripDraft.Stop(e.getKey(), e.getValue())));
            unknown |= found.isEmpty();
        }
        return new TripDraft.Said(stops, unknown, p.startDate(), p.endDate(), p.dayCount(), p.budgetVnd(),
                p.departureTime(), p.returnTime(), p.travelerCount(),
                p.interests().stream().flatMap(i -> Interest.parse(i).stream()).toList(),
                TransportMode.parse(p.preferredTransport()).orElse(null),
                TransportMode.parse(p.intercityTransport()).orElse(null));
    }

    private static String value(TransportMode mode) {
        return mode == null ? null : mode.value();
    }
}
