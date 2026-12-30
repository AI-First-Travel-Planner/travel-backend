package com.aitravelplanner.assistant.application;

import com.aitravelplanner.assistant.domain.ChangeDraft;
import com.aitravelplanner.assistant.domain.UnsupportedReason;
import com.aitravelplanner.integrations.ai.AssistantModel;
import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.PlaceOrigin;
import com.aitravelplanner.planner.domain.DiningChoices;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/** EVAL-05 (TASK-073 TC-06): đầu ra AI cố định, không nơi lạ hay đề xuất sai nào tới người dùng. */
class AssistantEvalTest {

    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final LocalDate D1 = LocalDate.of(2026, 12, 23);
    static final LocalDateTime NOW = D1.minusDays(3).atTime(9, 0);
    static final Map<UUID, Place> PLACES = new MockPlaceSource().placesOf(DA_NANG).stream()
            .collect(Collectors.toMap(Place::id, Function.identity()));
    static final Map<String, UUID> IDS = Map.of("a1", UUID.randomUUID(), "a2", UUID.randomUUID(), "b1",
            UUID.randomUUID(), "b2", UUID.randomUUID());
    /** Nơi người dùng tự thêm (TASK-171), chỉ có ở ca nêu {@code trip.ownPlace}: b2, ngày 2, 18:00–19:30. */
    static final Place OWN = new Place(UUID.fromString("01900000-0000-7000-8000-0000000c0001"), DA_NANG, PlaceType.ATTRACTION, "Nhà cô Ba",
                    new Place.Coordinates(new BigDecimal("16.0471234"), new BigDecimal("108.2067891")), List.of(), null,
                    new Place.OpeningHours(DataStatus.UNKNOWN, null, List.of(), null, null),
                    new Place.VisitDuration(null, DataStatus.UNKNOWN, null, null),
                    new Place.PlacePrice(null, DataStatus.UNKNOWN, Place.PriceUnit.PER_PERSON, true, null, null), null,
                    null, null, "Người dùng thêm", null, "12 Trần Phú", null, null, null, null, List.of(),
                    PlaceOrigin.USER_PINNED);

    static ChangeDraft.Activity act(String id, String place, String start, String end, boolean pinned) {
        return new ChangeDraft.Activity(IDS.get(id),
                PLACES.get(UUID.fromString("01900000-0000-7000-8000-0000000e" + place)), LocalTime.parse(start),
                LocalTime.parse(end), pinned);
    }

    static ReplyJudge.Itinerary itinerary(Integer... sentDays) {
        return itinerary(Set.of(DA_NANG), false, new ReplyContent.Cost(1, 1, 0L), sentDays);
    }

    static ReplyJudge.Itinerary itinerary(Set<UUID> stayScope, boolean cheaper, ReplyContent.Cost cost,
                                          Integer... sentDays) {
        return new ReplyJudge.Itinerary(4, List.of(
                new ChangeDraft.Day(1, D1, DA_NANG, List.of(act("a1", "0201", "09:00", "10:00", false),
                        act("a2", "0202", "11:00", "12:00", true)), List.of(lunch("0209"))),
                new ChangeDraft.Day(2, D1.plusDays(1), DA_NANG,
                        List.of(act("b1", "0204", "09:00", "10:30", false)), List.of())),
                List.of(new ChangeDraft.Stay(DA_NANG, List.of(choice("0208")))), ChangeDraft.Bounds.NONE,
                AssistantRules.ZONE, Set.of(sentDays), stayScope, cheaper, Set.of(), r -> cost);
    }

    static ChangeDraft.Dining lunch(String place) {
        Place p = PLACES.get(UUID.fromString("01900000-0000-7000-8000-0000000e" + place));
        return new ChangeDraft.Dining(DiningChoices.Meal.LUNCH, p.id(), p.name(), true);
    }

    static ChangeDraft.Choice choice(String place) {
        Place p = PLACES.get(UUID.fromString("01900000-0000-7000-8000-0000000e" + place));
        return new ChangeDraft.Choice(p.id(), p.name());
    }

    @TestFactory
    Stream<DynamicTest> eval05_fixtures() throws IOException {
        JsonNode cases = new ObjectMapper().readTree(new File("evals/fixtures/assistant/cases.json")).path("cases");
        assertThat(cases).isNotEmpty();
        return StreamSupport.stream(cases.spliterator(), false)
                .map(c -> DynamicTest.dynamicTest(c.path("name").asText(), () -> check(c)));
    }

    private static void check(JsonNode c) {
        ReplyContent content = ReplyJudge.judge(reply(c.path("reply")), itineraryOf(c.path("trip")), PLACES, NOW);
        switch (c.path("expect").asText()) {
            case "proposal" -> {
                assertThat(content.reason()).isNull();
                assertThat(content.proposal().baseVersion()).isEqualTo(4);
                assertThat(content.proposal().days()).hasSize(2);
                assertThat(content.text()).isEqualTo(ReplyJudge.PROPOSAL_TEXT);
                if (c.at("/trip/ownPlace").asBoolean()) {
                    assertThat(content.proposal().days().get(1).activities()).filteredOn(a -> OWN.id().equals(a.placeId()))
                            .singleElement().satisfies(a -> assertThat(a.startTime()).isEqualTo("18:00"));
                }
            }
            case "answer" -> {
                assertThat(content.reason()).isNull();
                assertThat(content.proposal()).isNull();
                List<String> expected = new ArrayList<>();
                c.path("suggested").forEach(s -> expected.add(s.asText()));
                assertThat(content.suggestions()).extracting(s -> s.placeId().toString()).isEqualTo(expected);
            }
            default -> {
                assertThat(content.reason().value()).isEqualTo(c.path("expect").asText());
                assertThat(content.proposal()).isNull();
                assertThat(content.suggestions()).isEmpty();
                assertThat(content.text()).doesNotContain("đã đặt vé").doesNotContain(OWN.name());
            }
        }
    }

    /**
     * Ca nêu {@code trip} thì đổi số ngày và giờ sớm nhất của ngày đầu (TASK-178), thêm nơi tự thêm vào ngày 2
     * (TASK-171); không nêu thì chuyến 2 ngày.
     */
    private static ReplyJudge.Itinerary itineraryOf(JsonNode trip) {
        ReplyJudge.Itinerary full = itinerary(1, 2);
        if (trip.isMissingNode()) {
            return full;
        }
        List<ChangeDraft.Day> days = new ArrayList<>(full.days().subList(0, trip.path("days").asInt()));
        if (trip.path("ownPlace").asBoolean()) {
            ChangeDraft.Day second = days.get(1);
            days.set(1, new ChangeDraft.Day(second.dayIndex(), second.date(), second.destinationId(),
                    List.of(second.activities().get(0), new ChangeDraft.Activity(IDS.get("b2"), OWN,
                            LocalTime.of(18, 0), LocalTime.of(19, 30), false)), second.dining()));
        }
        LocalTime earliest = time(trip, "earliestStart");
        return new ReplyJudge.Itinerary(full.version(), days, full.stays(),
                new ChangeDraft.Bounds(earliest == null ? null : D1.atTime(earliest), null), full.zone(),
                days.stream().map(ChangeDraft.Day::dayIndex).collect(Collectors.toSet()), full.stayScope(),
                full.cheaper(), full.asked(), full.cost());
    }

    private static AssistantModel.Reply reply(JsonNode r) {
        List<AssistantModel.Suggestion> suggestions = new ArrayList<>();
        r.path("suggestions").forEach(s -> suggestions.add(new AssistantModel.Suggestion(
                UUID.fromString(s.path("placeId").asText()), s.path("reason").asText())));
        List<AssistantModel.Change> changes = new ArrayList<>();
        r.path("changes").forEach(c -> changes.add(new AssistantModel.Change(
                AssistantModel.Operation.valueOf(c.path("operation").asText()),
                c.has("activityId") ? IDS.get(c.path("activityId").asText()) : null,
                c.has("placeId") ? UUID.fromString(c.path("placeId").asText()) : null,
                c.has("dayIndex") ? c.path("dayIndex").asInt() : null, time(c, "startTime"), time(c, "endTime"),
                c.has("meal") ? AssistantModel.Meal.valueOf(c.path("meal").asText()) : null, null)));
        return new AssistantModel.Reply(AssistantModel.Outcome.valueOf(r.path("outcome").asText()),
                r.path("text").asText(""), suggestions, changes);
    }

    private static LocalTime time(JsonNode c, String field) {
        return c.has(field) ? LocalTime.parse(c.path(field).asText()) : null;
    }

    @Test
    void change_withoutTripOrItinerary_unsupported() {
        AssistantModel.Reply change = new AssistantModel.Reply(AssistantModel.Outcome.CHANGE, "", List.of(), List.of());

        assertThat(ReplyJudge.judge(change, null, PLACES, NOW).reason()).isEqualTo(UnsupportedReason.NOT_SUPPORTED);
        assertThat(ReplyJudge.judge(change, ReplyJudge.Itinerary.NONE, PLACES, NOW).reason())
                .isEqualTo(UnsupportedReason.NO_ITINERARY);
    }

    /** AI chưa thấy lịch của ngày cần sửa thì không có đề xuất nào, dù AI có trả thao tác. */
    @Test
    void change_onDayNotSent_asksWhichDay() {
        AssistantModel.Change add = new AssistantModel.Change(AssistantModel.Operation.ADD, null,
                UUID.fromString("01900000-0000-7000-8000-0000000e0203"), 2, LocalTime.of(14, 0), null);

        assertThat(judge(itinerary(1), add)).isEqualTo(UnsupportedReason.DAY_UNCLEAR);
        assertThat(judge(itinerary(), add)).isEqualTo(UnsupportedReason.DAY_UNCLEAR);
        assertThat(judge(itinerary(1))).isEqualTo(UnsupportedReason.DAY_UNCLEAR);
        assertThat(judge(itinerary(1, 2), add)).isNull();
        assertThat(judge(itinerary(1, 2))).isEqualTo(UnsupportedReason.NOT_SUPPORTED);
    }

    private static UnsupportedReason judge(ReplyJudge.Itinerary itinerary, AssistantModel.Change... changes) {
        return ReplyJudge.judge(new AssistantModel.Reply(AssistantModel.Outcome.CHANGE, "", List.of(),
                List.of(changes)), itinerary, PLACES, NOW).reason();
    }

    /** Đổi chỗ ở không cần rõ ngày nhưng cần rõ điểm đến; đòi rẻ hơn mà không chắc rẻ hơn thì không đề xuất. */
    @Test
    void lodging_needsDestination_andProofOfCheaper() {
        AssistantModel.Change stay = new AssistantModel.Change(AssistantModel.Operation.SET_LODGING, null,
                choice("0207").id(), null, null, null);

        assertThat(judge(itinerary(), stay)).isNull();
        assertThat(judge(itinerary(Set.of(), false, null), stay)).isEqualTo(UnsupportedReason.DESTINATION_UNCLEAR);
        assertThat(judge(cheaper(-600_000L), stay)).isNull();
        assertThat(judge(cheaper(0L), stay)).isEqualTo(UnsupportedReason.NO_ALTERNATIVE);
        assertThat(judge(cheaper(null), stay)).isEqualTo(UnsupportedReason.NO_ALTERNATIVE);
        assertThat(expiresAt(stay)).isEqualTo(Instant.parse("2026-12-24T17:00:00Z"));
    }

    private static ReplyJudge.Itinerary cheaper(Long difference) {
        return itinerary(Set.of(DA_NANG), true, new ReplyContent.Cost(5_000_000, 5_000_000, difference));
    }

    /** Hết hạn theo hoạt động sớm nhất bị chạm, tính cả giờ cũ và giờ mới. */
    @Test
    void proposal_expiresAtEarliestTouchedStart() {
        AssistantModel.Change later = new AssistantModel.Change(AssistantModel.Operation.SET_TIME, IDS.get("b1"), null,
                null, LocalTime.of(14, 0), null);
        AssistantModel.Change earlier = new AssistantModel.Change(AssistantModel.Operation.SET_TIME, IDS.get("b1"),
                null, null, LocalTime.of(8, 0), null);

        assertThat(expiresAt(later)).isEqualTo(Instant.parse("2026-12-24T02:00:00Z"));
        assertThat(expiresAt(earlier)).isEqualTo(Instant.parse("2026-12-24T01:00:00Z"));
    }

    private static Instant expiresAt(AssistantModel.Change change) {
        return ReplyJudge.judge(new AssistantModel.Reply(AssistantModel.Outcome.CHANGE, "", List.of(),
                List.of(change)), itinerary(1, 2), PLACES, NOW).proposal().expiresAt();
    }

    @Test
    void openingHoursText_groupsDays_unknownIsNull() {
        List<Place> places = new MockPlaceSource().placesOf(DA_NANG);

        assertThat(OpeningHoursText.of(places.get(0).openingHours())).isEqualTo("T2-CN 08:00-17:00");
        assertThat(OpeningHoursText.of(places.get(1).openingHours())).isNull();
        assertThat(OpeningHoursText.of(places.get(5).openingHours())).startsWith("T2 đóng; T3-CN ");
    }
}
