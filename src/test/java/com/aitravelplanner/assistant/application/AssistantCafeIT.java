package com.aitravelplanner.assistant.application;

import com.aitravelplanner.assistant.persistence.AssistantRepository;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.integrations.places.PlaceSource;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * TASK-081 TC-07, TC-08 — đổi, thêm quán cà phê qua La Cà rồi hoàn tác. Dữ liệu mẫu không có quán cà phê nên context
 * này thêm hai quán cà phê vào Đà Nẵng; mọi thứ khác như {@link AssistantIT}.
 */
@WebLayerTest
@Import(AssistantCafeIT.CafePlaces.class)
class AssistantCafeIT {

    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final String DINING_9 = "01900000-0000-7000-8000-0000000e0209";
    static final String CAFE_1 = "01900000-0000-7000-8000-0000000e0291";
    static final String CAFE_2 = "01900000-0000-7000-8000-0000000e0292";

    /** Nguồn mẫu cộng hai quán cà phê ở Đà Nẵng, giờ mở cửa và giá như quán 0209 (cà phê không tính tiền ăn). */
    @TestConfiguration
    static class CafePlaces {

        @Bean
        @Primary
        PlaceSource cafePlaceSource() {
            MockPlaceSource mock = new MockPlaceSource();
            return destinationId -> {
                List<Place> out = new ArrayList<>(mock.placesOf(destinationId));
                if (DA_NANG.equals(destinationId)) {
                    Place base = out.stream().filter(p -> p.id().toString().equals(DINING_9)).findFirst().orElseThrow();
                    out.add(cafe(base, CAFE_1, "Cà phê mẫu Một"));
                    out.add(cafe(base, CAFE_2, "Cà phê mẫu Hai"));
                }
                return out;
            };
        }

        static Place cafe(Place base, String id, String name) {
            return new Place(UUID.fromString(id), base.destinationId(), base.type(), name, base.coordinates(),
                    base.interestTags(), List.of("Cà phê sữa"), base.openingHours(), base.visitDuration(), base.price(),
                    base.rating(), base.ratingCount(), base.providerUrl(), base.source(), base.updatedAt());
        }
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    ObjectMapper json;
    @Autowired
    AssistantRepository repository;
    @Autowired
    @Qualifier(AssistantExecutorConfig.ASSISTANT_EXECUTOR)
    ThreadPoolTaskExecutor executor;

    @BeforeEach
    void reset() {
        TestData.reset(jdbc);
    }

    @AfterEach
    void drain() throws Exception {
        for (int i = 0; i < 200 && executor.getActiveCount() + executor.getThreadPoolExecutor().getQueue().size() > 0;
             i++) {
            Thread.sleep(25);
        }
        TestData.reset(jdbc);
    }

    DocumentContext call(MockHttpServletRequestBuilder b, int status) throws Exception {
        MockHttpServletResponse r = mvc.perform(b).andReturn().getResponse();
        String body = r.getContentAsString(StandardCharsets.UTF_8);
        assertThat(r.getStatus()).as(body).isEqualTo(status);
        return JsonPath.parse(body);
    }

    DocumentContext ask(String tripId, String text) throws Exception {
        String body = "{\"conversationId\":null,\"tripId\":\"" + tripId + "\",\"text\":\"" + text + "\"}";
        DocumentContext sent = call(authed(post(ApiPaths.ASSISTANT_MESSAGES), TOKEN_USER_A)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body), 202);
        String id = sent.read("$.data.reply.id");
        for (int i = 0; i < 200; i++) {
            DocumentContext m = call(authed(get(ApiPaths.ASSISTANT_MESSAGE, id), TOKEN_USER_A), 200);
            if (!"pending".equals(m.read("$.data.status"))) {
                return m;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("still pending");
    }

    /** Lịch 2 ngày lưu trước v0.13: mỗi ngày các dòng {@code dining} không có {@code meal}. */
    String legacyTrip(String dining) throws Exception {
        String trip = ItineraryTestSupport.createTrip(mvc, TOKEN_USER_A);
        UUID job = ItineraryTestSupport.insertJob(jdbc, trip, "succeeded");
        UUID option = ItineraryTestSupport.insertOptionWithDining(jdbc, job, 1, "valid",
                List.of(Act.of(1, P01, "09:00", "10:00")), List.of(), null, dining);
        call(ItineraryTestSupport.select(trip, TOKEN_USER_A, UUID.randomUUID().toString(), job, option), 201);
        return trip;
    }

    static String row(int rank, String id, String name) {
        return "{\"rank\":" + rank + ",\"place\":{\"id\":\"" + id + "\",\"name\":\"" + name
                + "\",\"type\":\"dining\"},\"isUsedForCost\":" + (rank == 1) + "}";
    }

    /** Áp dụng {@code days} của đề xuất, rồi hoàn tác bằng chỗ cà phê cũ của ngày 1. */
    DocumentContext applyThenUndo(String trip, DocumentContext reply, List<String> oldCafes) throws Exception {
        String days = json.writeValueAsString(reply.read("$.data.proposal.days"));
        DocumentContext applied = call(ItineraryTestSupport.putActivities(trip, TOKEN_USER_A,
                "{\"version\":1,\"days\":" + days + "}"), 200);
        assertThat(applied.read("$.data.costEstimate.totalVnd", Long.class))
                .isEqualTo(reply.read("$.data.proposal.cost.afterVnd", Long.class));
        String undo = JsonPath.parse(days).set("$[0].meals", List.of(Map.of("meal", "cafe", "selectedPlaceIds",
                oldCafes, "alternativePlaceIds", List.of()))).jsonString();
        return call(ItineraryTestSupport.putActivities(trip, TOKEN_USER_A, "{\"version\":2,\"days\":" + undo + "}"),
                200);
    }

    /** TC-07: lịch cũ, đổi riêng quán cà phê ⇒ tiền ăn không đổi; hoàn tác ⇒ quán và tổng tiền như cũ. */
    @Test
    void tc07_legacyItinerary_changeCafeOnly_applyThenUndo() throws Exception {
        String trip = legacyTrip(row(1, DINING_9, "Quán ăn mẫu 02-09") + "," + row(2, CAFE_1, "Cà phê mẫu Một"));
        DocumentContext before = call(ItineraryTestSupport.getItinerary(trip, TOKEN_USER_A), 200);

        DocumentContext reply = ask(trip, "Tìm quán cà phê khác cho ngày 1");

        assertThat(reply.read("$.data.proposal.changes[0].kind", String.class)).as(reply.jsonString())
                .isEqualTo("change_dining");
        assertThat(reply.read("$.data.proposal.changes[0].meal", String.class)).isEqualTo("cafe");
        assertThat(reply.read("$.data.proposal.changes[0].before.placeId", String.class)).isEqualTo(CAFE_1);
        assertThat(reply.read("$.data.proposal.changes[0].after.placeId", String.class)).isEqualTo(CAFE_2);
        assertThat(reply.read("$.data.proposal.cost.differenceVnd", Long.class)).isZero();
        assertThat(reply.read("$.data.proposal.days[0].meals", List.class)).isEqualTo(List.of(Map.of("meal", "cafe",
                "selectedPlaceIds", List.of(CAFE_2), "alternativePlaceIds", List.of(CAFE_1))));

        DocumentContext undone = applyThenUndo(trip, reply, List.of(CAFE_1));

        assertThat(undone.read("$.data.days[0].diningOptions[*].place.id", List.class))
                .isEqualTo(before.read("$.data.days[0].diningOptions[*].place.id", List.class));
        assertThat(undone.read("$.data.costEstimate.totalVnd", Long.class))
                .isEqualTo(before.read("$.data.costEstimate.totalVnd", Long.class));
    }

    /** TC-08: ngày chưa có cà phê, thêm một quán; hoàn tác bằng bữa {@code cafe} hai danh sách rỗng. */
    @Test
    void tc08_addCafe_undoWithEmptyLists_noCafeLeft() throws Exception {
        String trip = legacyTrip(row(1, DINING_9, "Quán ăn mẫu 02-09"));
        DocumentContext before = call(ItineraryTestSupport.getItinerary(trip, TOKEN_USER_A), 200);

        DocumentContext reply = ask(trip, "Thêm quán cà phê ngày 1");

        assertThat(reply.read("$.data.proposal.changes[0].meal", String.class)).as(reply.jsonString())
                .isEqualTo("cafe");
        assertThat(reply.read("$.data.proposal.changes[0].before", Object.class)).isNull();
        assertThat(reply.read("$.data.proposal.changes[0].after.placeId", String.class)).isEqualTo(CAFE_1);

        DocumentContext undone = applyThenUndo(trip, reply, List.of());

        assertThat(undone.read("$.data.days[0].diningOptions[*].meal", List.class)).isEqualTo(List.of("lunch"));
        assertThat(undone.read("$.data.costEstimate.totalVnd", Long.class))
                .isEqualTo(before.read("$.data.costEstimate.totalVnd", Long.class));
    }
}
