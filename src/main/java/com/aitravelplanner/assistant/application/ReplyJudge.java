package com.aitravelplanner.assistant.application;

import com.aitravelplanner.assistant.domain.ChangeDraft;
import com.aitravelplanner.assistant.domain.UnsupportedReason;
import com.aitravelplanner.integrations.ai.AssistantModel;
import com.aitravelplanner.integrations.ai.AssistantModel.AssistantModelException;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.domain.DiningChoices;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Quyết đầu ra AI có tới người dùng hay không (rule 07, TASK-073 §6) — hàm thuần. AI chỉ đề xuất; nơi lạ bị bỏ, đề xuất
 * sửa lịch không hợp lệ thành {@code unsupported} kèm lý do.
 */
final class ReplyJudge {

    static final String PROPOSAL_TEXT = "Mình đề xuất đổi như bên dưới. Bạn xem rồi bấm Đồng ý nếu thấy hợp nhé.";

    private ReplyJudge() {
    }

    /**
     * @param version   {@code null} khi chuyến chưa có lịch trình
     * @param sentDays  ngày đã gửi hoạt động cho AI
     * @param stayScope điểm đến mà câu hỏi nói tới khi đổi nơi ở; rỗng ⇒ chưa rõ
     * @param cheaper   người dùng đòi rẻ hơn
     * @param asked     bữa người dùng nêu trong câu (TASK-081)
     * @param cost      tính tiền trước và sau khi đổi
     */
    record Itinerary(Integer version, List<ChangeDraft.Day> days, List<ChangeDraft.Stay> stays,
                     ChangeDraft.Bounds bounds, ZoneId zone, Set<Integer> sentDays, Set<UUID> stayScope,
                     boolean cheaper, Set<DiningChoices.Meal> asked,
                     Function<ChangeDraft.Ready, ReplyContent.Cost> cost) {

        /** Chuyến chưa có lịch trình. */
        static final Itinerary NONE = new Itinerary(null, List.of(), List.of(), ChangeDraft.Bounds.NONE,
                AssistantRules.ZONE, Set.of(), Set.of(), false, Set.of(), r -> null);
    }

    /**
     * @param itinerary {@code null} khi hỏi chung
     * @param places    địa điểm đã gửi cho AI
     * @param now       giờ địa phương
     */
    static ReplyContent judge(AssistantModel.Reply reply, Itinerary itinerary, Map<UUID, Place> places,
                              LocalDateTime now) {
        return judge(reply, itinerary, places, now, null);
    }

    /** @param planning chỉ khi hỏi chung: gom thông tin chuyến (TASK-205) */
    static ReplyContent judge(AssistantModel.Reply reply, Itinerary itinerary, Map<UUID, Place> places,
                              LocalDateTime now, TripPlanning planning) {
        if (planning != null && planning.applies(reply.plan())) {
            return planning.answer(reply.plan(), reply.text(), suggestions(reply, places));
        }
        return switch (reply.outcome()) {
            case UNSUPPORTED -> ReplyContent.unsupported(UnsupportedReason.NOT_SUPPORTED, itinerary != null, null);
            case ANSWER -> answer(reply, places);
            case CHANGE -> change(reply, itinerary, places, now);
        };
    }

    private static ReplyContent answer(AssistantModel.Reply reply, Map<UUID, Place> places) {
        if (reply.text() == null || reply.text().isBlank()) {
            throw new AssistantModelException("empty answer", true);
        }
        return new ReplyContent(null, AssistantRules.cut(reply.text().strip(), AssistantRules.MAX_ANSWER),
                suggestions(reply, places), null);
    }

    private static List<ReplyContent.Suggestion> suggestions(AssistantModel.Reply reply, Map<UUID, Place> places) {
        List<ReplyContent.Suggestion> kept = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (AssistantModel.Suggestion s : reply.suggestions()) {
            if (kept.size() < AssistantRules.MAX_SUGGESTIONS && s.placeId() != null
                    && places.containsKey(s.placeId()) && seen.add(s.placeId())) {
                kept.add(new ReplyContent.Suggestion(s.placeId(), s.reason() == null ? ""
                        : AssistantRules.cut(s.reason().strip(), AssistantRules.MAX_REASON - 1)));
            }
        }
        return List.copyOf(kept);
    }

    private static ReplyContent change(AssistantModel.Reply reply, Itinerary itinerary, Map<UUID, Place> places,
                                       LocalDateTime now) {
        if (itinerary == null) {
            return ReplyContent.unsupported(UnsupportedReason.NOT_SUPPORTED, false, null);
        }
        if (itinerary.version() == null) {
            return ReplyContent.unsupported(UnsupportedReason.NO_ITINERARY, true, null);
        }
        UnsupportedReason unclear = unclear(reply.changes(), itinerary, places);
        if (unclear != null) {
            return ReplyContent.unsupported(unclear, true, null);
        }
        ChangeDraft.Result result = ChangeDraft.evaluate(itinerary.days(), itinerary.stays(), places,
                itinerary.bounds(), now, reply.changes().stream()
                        .map(c -> new ChangeDraft.Op(c.operation() == null ? null
                                : ChangeDraft.Operation.valueOf(c.operation().name()), c.activityId(), c.placeId(),
                                c.dayIndex(), c.startTime(), c.endTime(),
                                c.meal() == null ? null : DiningChoices.Meal.valueOf(c.meal().name()),
                                c.replacedPlaceId()))
                        .toList(), itinerary.asked());
        return switch (result) {
            case ChangeDraft.Refused r -> ReplyContent.unsupported(r.reason(), true, r.pinnedPlace());
            case ChangeDraft.Ready r -> proposal(itinerary, r);
        };
    }

    /** AI chưa thấy lịch của ngày cần sửa, hoặc chưa rõ đổi nơi ở tại đâu ⇒ hỏi lại thay vì đoán. */
    private static UnsupportedReason unclear(List<AssistantModel.Change> changes, Itinerary itinerary,
                                             Map<UUID, Place> places) {
        List<AssistantModel.Change> ofDay = changes.stream()
                .filter(c -> c.operation() != AssistantModel.Operation.SET_LODGING).toList();
        boolean everyDaySent = itinerary.days().stream().allMatch(d -> itinerary.sentDays().contains(d.dayIndex()));
        if (!everyDaySent && (changes.isEmpty() || !ofDay.isEmpty() && itinerary.sentDays().isEmpty()
                || ofDay.stream().anyMatch(c -> c.dayIndex() != null
                        && !itinerary.sentDays().contains(c.dayIndex())))) {
            return UnsupportedReason.DAY_UNCLEAR;
        }
        boolean stayElsewhere = changes.stream()
                .filter(c -> c.operation() == AssistantModel.Operation.SET_LODGING && c.placeId() != null
                        && places.containsKey(c.placeId()))
                .anyMatch(c -> !itinerary.stayScope().contains(places.get(c.placeId()).destinationId()));
        return stayElsewhere ? UnsupportedReason.DESTINATION_UNCLEAR : null;
    }

    private static ReplyContent proposal(Itinerary itinerary, ChangeDraft.Ready ready) {
        ReplyContent.Cost cost = itinerary.cost().apply(ready);
        // Đòi rẻ hơn mà không chứng minh được là rẻ hơn ⇒ không đề xuất
        if (itinerary.cheaper() && !ready.choices().isEmpty()
                && (cost == null || cost.differenceVnd() == null || cost.differenceVnd() >= 0)) {
            return ReplyContent.unsupported(UnsupportedReason.NO_ALTERNATIVE, true, null);
        }
        return new ReplyContent(null, PROPOSAL_TEXT, List.of(),
                ReplyContent.Proposal.from(itinerary.version(), itinerary.zone(), ready, cost));
    }
}
