package com.aitravelplanner.assistant.application;

import com.aitravelplanner.assistant.domain.ChangeDraft;
import com.aitravelplanner.assistant.domain.TripDraft;
import com.aitravelplanner.assistant.domain.UnsupportedReason;
import com.aitravelplanner.itinerary.domain.ChoiceLists;
import com.aitravelplanner.planner.domain.DiningChoices;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/** Nội dung trả lời đã qua kiểm, đúng thứ sẽ lưu. {@code reason} khác null ⇒ {@code unsupported}. */
record ReplyContent(UnsupportedReason reason, String text, List<Suggestion> suggestions, Proposal proposal,
                    TripDraft tripDraft) {

    ReplyContent(UnsupportedReason reason, String text, List<Suggestion> suggestions, Proposal proposal) {
        this(reason, text, suggestions, proposal, null);
    }

    static ReplyContent unsupported(UnsupportedReason reason, boolean tripConversation, String pinnedPlace) {
        return new ReplyContent(reason, reason.text(tripConversation, pinnedPlace), List.of(), null);
    }

    record Suggestion(UUID placeId, String reason) {
    }

    /**
     * Chi phí ước tính cả chuyến trước và sau khi đổi.
     *
     * @param differenceVnd {@code null} khi nơi được đổi chưa có giá, nên hiệu hai tổng không nói đúng
     */
    record Cost(long beforeVnd, long afterVnd, Long differenceVnd) {
    }

    /** {@code ChangeProposal} ({@code assistant-api.md} §3.4); lưu và trả nguyên shape này. */
    record Proposal(int baseVersion, Instant expiresAt, List<Change> changes, List<Day> days,
                    List<Stay> lodgingOptions, Cost cost) {

        private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

        /** Hết hạn lúc hoạt động sớm nhất bị chạm bắt đầu, hoặc hết ngày cuối còn dùng tới quán, nơi ở được đổi. */
        static Proposal from(int baseVersion, ZoneId zone, ChangeDraft.Ready ready, Cost cost) {
            Instant expiresAt = Stream.concat(
                            ready.changes().stream().flatMap(c -> Stream.of(c.before(), c.after()))
                                    .filter(Objects::nonNull).map(s -> s.date().atTime(s.start()).atZone(zone)),
                            ready.choices().stream().map(c -> c.until().plusDays(1).atStartOfDay(zone)))
                    .map(ZonedDateTime::toInstant).min(Comparator.naturalOrder()).orElseThrow();
            Map<LocalDate, Map<DiningChoices.Meal, ChoiceLists.MealPick>> dining = ready.dining();
            return new Proposal(baseVersion, expiresAt, Stream.concat(
                            ready.changes().stream().map(c -> new Change(c.kind().value(), c.activityId(),
                                    Slot.from(c.before()), Slot.from(c.after()), c.openingHoursUnknown(), null)),
                            ready.choices().stream().map(c -> new Change(c.kind().value(), null,
                                    Slot.from(c.date(), c.before()), Slot.from(c.date(), c.after()),
                                    c.openingHoursUnknown(), c.meal() == null ? null : c.meal().value()))).toList(),
                    ready.days().stream().map(d -> new Day(d.date().toString(), d.activities().stream()
                            .map(a -> new Activity(a.id(), a.placeId(), a.start().format(HH_MM),
                                    a.end().format(HH_MM))).toList(), Meal.of(dining.get(d.date())))).toList(),
                    ready.lodging().entrySet().stream().map(e -> new Stay(e.getKey(), e.getValue())).toList(), cost);
        }

        /** @param meal chỉ có ở {@code change_dining} */
        record Change(String kind, UUID activityId, Slot before, Slot after, boolean openingHoursUnknown,
                      @JsonInclude(JsonInclude.Include.NON_NULL) String meal) {
        }

        record Slot(String date, String startTime, String endTime, UUID placeId, String placeName) {

            static Slot from(LocalDate date, ChangeDraft.Choice c) {
                return c == null ? null : new Slot(date == null ? null : date.toString(), null, null, c.id(), c.name());
            }

            static Slot from(ChangeDraft.Slot s) {
                return s == null ? null : new Slot(s.date().toString(), s.start().format(HH_MM),
                        s.end().format(HH_MM), s.place().id(), s.place().name());
            }
        }

        /** @param meals {@code null} ⇒ không đổi quán của ngày; có ⇒ đúng những bữa bị đổi (§3.4 v0.2) */
        record Day(String date, List<Activity> activities, List<Meal> meals) {
        }

        record Meal(String meal, List<UUID> selectedPlaceIds, List<UUID> alternativePlaceIds) {

            static List<Meal> of(Map<DiningChoices.Meal, ChoiceLists.MealPick> picks) {
                return picks == null ? null : picks.entrySet().stream().map(e -> new Meal(e.getKey().value(),
                        e.getValue().selected(), e.getValue().alternatives())).toList();
            }
        }

        record Stay(UUID destinationId, List<UUID> placeIds) {
        }

        record Activity(UUID id, UUID placeId, String startTime, String endTime) {
        }
    }
}
