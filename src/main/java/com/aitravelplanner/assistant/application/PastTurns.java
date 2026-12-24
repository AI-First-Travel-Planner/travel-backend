package com.aitravelplanner.assistant.application;

import com.aitravelplanner.assistant.application.ReplyContent.Proposal;
import com.aitravelplanner.assistant.domain.PersonalData;
import com.aitravelplanner.assistant.persistence.AssistantRepository.Message;
import com.aitravelplanner.integrations.ai.AssistantModel;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Các tin trước để gửi AI, kèm nơi đã gợi ý và thay đổi đã đề xuất, để hiểu "chỗ đầu tiên", "muộn hơn nữa".
 *
 * @param shownPlaces nơi đã hiện, để AI chọn lại được
 */
record PastTurns(List<AssistantModel.Turn> turns, Set<UUID> shownPlaces) {

    static PastTurns of(List<Message> history, ObjectMapper json, PlaceService places) {
        List<List<UUID>> suggested = history.stream().map(m -> m.suggestions() == null ? List.<UUID>of()
                : read(json, m.suggestions(), new TypeReference<List<ReplyContent.Suggestion>>() { }).stream()
                        .map(ReplyContent.Suggestion::placeId).toList()).toList();
        Set<UUID> shown = new LinkedHashSet<>();
        suggested.forEach(shown::addAll);
        Map<UUID, Place> found = places.activePlaces(shown);
        List<AssistantModel.Turn> turns = new ArrayList<>();
        for (int i = 0; i < history.size(); i++) {
            Message m = history.get(i);
            StringBuilder text = new StringBuilder(m.isFromUser() ? PersonalData.mask(m.content()) : m.content());
            String names = suggested.get(i).stream().filter(found::containsKey).map(id -> found.get(id).name())
                    .collect(Collectors.joining("; "));
            if (!names.isEmpty()) {
                text.append(" [Đã gợi ý: ").append(names).append(']');
            }
            if (m.proposal() != null) {
                Proposal proposal = read(json, m.proposal(), new TypeReference<>() { });
                proposal.changes().stream().flatMap(c -> Stream.ofNullable(c.after()))
                        .forEach(s -> shown.add(s.placeId()));
                text.append(" [Đã đề xuất: ").append(proposal.changes().stream()
                        .map(c -> c.kind() + " " + slot(c.before()) + " → " + slot(c.after()))
                        .collect(Collectors.joining("; "))).append(']');
            }
            turns.add(new AssistantModel.Turn(m.isFromUser(), text.toString()));
        }
        return new PastTurns(List.copyOf(turns), shown);
    }

    private static String slot(Proposal.Slot s) {
        return s == null ? "không có" : s.placeName() + (s.date() == null ? "" : " " + s.date())
                + (s.startTime() == null ? "" : " " + s.startTime() + "-" + s.endTime());
    }

    private static <T> T read(ObjectMapper json, String value, TypeReference<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("stored assistant reply is not readable");
        }
    }
}
