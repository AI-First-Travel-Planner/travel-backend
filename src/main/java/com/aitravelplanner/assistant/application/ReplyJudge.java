package com.aitravelplanner.assistant.application;

import com.aitravelplanner.assistant.domain.ChangeDraft;
import com.aitravelplanner.assistant.domain.UnsupportedReason;
import com.aitravelplanner.integrations.ai.AssistantModel;
import com.aitravelplanner.integrations.ai.AssistantModel.AssistantModelException;
import com.aitravelplanner.place.domain.Place;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Quyết đầu ra AI có tới người dùng hay không (rule 07, TASK-073 §6) — hàm thuần. AI chỉ đề xuất; nơi lạ bị bỏ, đề xuất
 * sửa lịch không hợp lệ thành {@code unsupported} kèm lý do.
 */
final class ReplyJudge {

    static final String PROPOSAL_TEXT = "Mình đề xuất đổi như bên dưới. Bạn xem rồi bấm Đồng ý nếu thấy hợp nhé.";

    private ReplyJudge() {
    }

    /**
     * @param version  {@code null} khi chuyến chưa có lịch trình
     * @param sentDays ngày đã gửi hoạt động cho AI
     */
    record Itinerary(Integer version, List<ChangeDraft.Day> days, ChangeDraft.Bounds bounds, ZoneId zone,
                     Set<Integer> sentDays) {
    }

    /**
     * @param itinerary {@code null} khi hỏi chung
     * @param places    địa điểm đã gửi cho AI
     * @param now       giờ địa phương
     */
    static ReplyContent judge(AssistantModel.Reply reply, Itinerary itinerary, Map<UUID, Place> places,
                              LocalDateTime now) {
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
        List<ReplyContent.Suggestion> kept = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (AssistantModel.Suggestion s : reply.suggestions()) {
            if (kept.size() < AssistantRules.MAX_SUGGESTIONS && s.placeId() != null
                    && places.containsKey(s.placeId()) && seen.add(s.placeId())) {
                kept.add(new ReplyContent.Suggestion(s.placeId(), s.reason() == null ? ""
                        : AssistantRules.cut(s.reason().strip(), AssistantRules.MAX_REASON - 1)));
            }
        }
        return new ReplyContent(null, AssistantRules.cut(reply.text().strip(), AssistantRules.MAX_ANSWER),
                List.copyOf(kept), null);
    }

    private static ReplyContent change(AssistantModel.Reply reply, Itinerary itinerary, Map<UUID, Place> places,
                                       LocalDateTime now) {
        if (itinerary == null) {
            return ReplyContent.unsupported(UnsupportedReason.NOT_SUPPORTED, false, null);
        }
        if (itinerary.version() == null) {
            return ReplyContent.unsupported(UnsupportedReason.NO_ITINERARY, true, null);
        }
        // AI chưa thấy lịch của ngày cần sửa ⇒ hỏi lại ngày thay vì đoán
        boolean everyDaySent = itinerary.days().stream().allMatch(d -> itinerary.sentDays().contains(d.dayIndex()));
        if (!everyDaySent && (reply.changes().isEmpty() || itinerary.sentDays().isEmpty() || reply.changes().stream()
                .anyMatch(c -> c.dayIndex() != null && !itinerary.sentDays().contains(c.dayIndex())))) {
            return ReplyContent.unsupported(UnsupportedReason.DAY_UNCLEAR, true, null);
        }
        ChangeDraft.Result result = ChangeDraft.evaluate(itinerary.days(), places, itinerary.bounds(), now,
                reply.changes().stream()
                .map(c -> new ChangeDraft.Op(c.operation() == null ? null
                        : ChangeDraft.Operation.valueOf(c.operation().name()), c.activityId(), c.placeId(),
                        c.dayIndex(), c.startTime(), c.endTime()))
                .toList());
        return switch (result) {
            case ChangeDraft.Refused r -> ReplyContent.unsupported(r.reason(), true, r.pinnedPlace());
            case ChangeDraft.Ready r -> new ReplyContent(null, PROPOSAL_TEXT, List.of(),
                    ReplyContent.Proposal.from(itinerary.version(), itinerary.zone(), r));
        };
    }
}
