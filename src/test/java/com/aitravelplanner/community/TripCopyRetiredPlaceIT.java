package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.places.PlaceSource;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Review PR #97 (TASK-060): nơi đã ngừng dùng (còn đọc được khi xem bài, không còn trong dữ liệu đang dùng) không đi
 * theo bản chép — sửa tay lịch đã chép sẽ bị {@code PLACE_NOT_ALLOWED}. Giả lập: nguồn địa điểm bỏ {@code …e0109} khỏi
 * danh sách đang dùng của Hà Nội.
 */
@WebLayerTest
class TripCopyRetiredPlaceIT {

    static final UUID RETIRED = UUID.fromString("01900000-0000-7000-8000-0000000e0109");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @MockitoSpyBean
    PlaceSource source;

    @BeforeEach
    void setUp() {
        clean();
        // Nơi đã ngừng dùng vẫn đọc được qua danh sách gồm cả nơi ngừng dùng (xem bài chia sẻ): ghi lại danh sách
        // đầy đủ trước khi bỏ nơi khỏi danh sách đang dùng.
        java.util.Map<UUID, List<Place>> full = new java.util.HashMap<>();
        for (int d = 1; d <= 6; d++) {
            UUID id = UUID.fromString("01900000-0000-7000-8000-00000000000" + d);
            full.put(id, source.placesOf(id));
        }
        doAnswer(inv -> full.getOrDefault(inv.<UUID>getArgument(0), List.of()))
                .when(source).placesIncludingRetiredOf(any());
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            List<Place> all = (List<Place>) inv.callRealMethod();
            return all.stream().filter(p -> !p.id().equals(RETIRED)).toList();
        }).when(source).placesOf(any());
    }

    @AfterEach
    void clean() {
        reset(source);
        jdbc.update("DELETE FROM community_trip_copy");
        jdbc.update("DELETE FROM community_post_like");
        jdbc.update("DELETE FROM community_comment_like");
        jdbc.update("DELETE FROM community_comment");
        jdbc.update("DELETE FROM community_link_access");
        jdbc.update("DELETE FROM community_shared_trip");
        TestData.reset(jdbc);
        seeder.seed();
    }

    @Test
    void retiredPlace_notCopied_otherActivitiesKept() throws Exception {
        MockHttpServletResponse r = mvc.perform(authed(post(ApiPaths.COMMUNITY_SHARED_TRIP_COPIES
                        .replace("{sharedTripId}", CommunityMockSeeder.SHARED_TRIP_1.toString())), TOKEN_USER_B)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"startDate\":\"" + LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1)
                        + "\",\"budgetVnd\":8000000}")).andReturn().getResponse();

        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        UUID tripId = UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.tripId"));
        List<UUID> places = jdbc.queryForList("SELECT a.place_id FROM itinerary_activity a JOIN itinerary_day d "
                + "ON d.id = a.day_id JOIN itinerary i ON i.id = d.itinerary_id WHERE i.trip_id = ?", UUID.class,
                tripId);
        assertThat(places).hasSize(2).doesNotContain(RETIRED);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM itinerary_day d JOIN itinerary i "
                + "ON i.id = d.itinerary_id WHERE i.trip_id = ?", Integer.class, tripId)).isEqualTo(2);
    }
}
