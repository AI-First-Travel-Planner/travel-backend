package com.aitravelplanner.assistant.application;

import com.aitravelplanner.assistant.domain.ChangeDraft;
import com.aitravelplanner.assistant.domain.UnsupportedReason;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/** Nội dung trả lời đã qua kiểm, đúng thứ sẽ lưu. {@code reason} khác null ⇒ {@code unsupported}. */
record ReplyContent(UnsupportedReason reason, String text, List<Suggestion> suggestions, Proposal proposal) {

    static ReplyContent unsupported(UnsupportedReason reason, boolean tripConversation, String pinnedPlace) {
        return new ReplyContent(reason, reason.text(tripConversation, pinnedPlace), List.of(), null);
    }

    record Suggestion(UUID placeId, String reason) {
    }

    /** {@code ChangeProposal} ({@code assistant-api.md} §3.4); lưu và trả nguyên shape này. */
    record Proposal(int baseVersion, Instant expiresAt, List<Change> changes, List<Day> days) {

        private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

        /** Hết hạn lúc hoạt động sớm nhất trong các thay đổi bắt đầu, tính cả giờ cũ lẫn giờ mới. */
        static Proposal from(int baseVersion, ZoneId zone, ChangeDraft.Ready ready) {
            Instant expiresAt = ready.changes().stream().flatMap(c -> Stream.of(c.before(), c.after()))
                    .filter(Objects::nonNull).map(s -> s.date().atTime(s.start()).atZone(zone).toInstant())
                    .min(Comparator.naturalOrder()).orElseThrow();
            return new Proposal(baseVersion, expiresAt,
                    ready.changes().stream().map(c -> new Change(c.kind().value(), c.activityId(),
                            Slot.from(c.before()), Slot.from(c.after()), c.openingHoursUnknown())).toList(),
                    ready.days().stream().map(d -> new Day(d.date().toString(), d.activities().stream()
                            .map(a -> new Activity(a.id(), a.placeId(), a.start().format(HH_MM),
                                    a.end().format(HH_MM))).toList())).toList());
        }

        record Change(String kind, UUID activityId, Slot before, Slot after, boolean openingHoursUnknown) {
        }

        record Slot(String date, String startTime, String endTime, UUID placeId, String placeName) {

            static Slot from(ChangeDraft.Slot s) {
                return s == null ? null : new Slot(s.date().toString(), s.start().format(HH_MM),
                        s.end().format(HH_MM), s.place().id(), s.place().name());
            }
        }

        record Day(String date, List<Activity> activities) {
        }

        record Activity(UUID id, UUID placeId, String startTime, String endTime) {
        }
    }
}
