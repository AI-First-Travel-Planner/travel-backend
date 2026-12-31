package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.time.ClockConfig;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;

import static com.aitravelplanner.community.CheckInFixtures.ATTRACTION;
import static com.aitravelplanner.community.CheckInFixtures.DINING;
import static com.aitravelplanner.community.CheckInFixtures.HA_NOI;
import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-187 TC-12 · {@code community-api.md} v0.3 §2.12 gợi ý nơi. Chuyến mẫu {@code …d0001} của A có lịch hai ngày ở
 * Hà Nội: ngày 1 {@code …e0101} 09:00, {@code …e0109} 12:00; ngày 2 {@code …e0106}.
 */
@WebLayerTest
class CheckInSuggestionIT {

    private static final String TRIP = "01900000-0000-7000-8000-0000000d0001";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    MediaStorage storage;

    CheckInFixtures fx;

    @BeforeEach
    @AfterEach
    void reset() {
        fx = new CheckInFixtures(mvc, jdbc, (MockMediaStorage) storage);
        fx.reset(seeder);
    }

    @Test
    void todayPlaces_fromOngoingTripOfCaller_byTime() throws Exception {
        moveTripToToday();
        suggest(TOKEN_USER_A, "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.todayPlaces[*].placeId",
                        contains(ATTRACTION.toString(), DINING.toString())))
                .andExpect(jsonPath("$.data.todayPlaces[0].name").value("Điểm tham quan mẫu 01-01"))
                .andExpect(jsonPath("$.data.todayPlaces[0].type").value("attraction"))
                .andExpect(jsonPath("$.data.todayPlaces[0].destinationId").value(HA_NOI))
                .andExpect(jsonPath("$.data.todayPlaces[0].destinationName").value("Hà Nội"))
                .andExpect(jsonPath("$.data.todayPlaces[0].tripId").value(TRIP))
                .andExpect(jsonPath("$.data.todayPlaces[0].activityId").isNotEmpty())
                .andExpect(jsonPath("$.data.todayPlaces[0].distanceMeters").isEmpty())
                .andExpect(jsonPath("$.data.nearbyPlaces", hasSize(0)))
                .andExpect(jsonPath("$.data.searchResults", hasSize(0)));
        // Người khác không thấy lịch của A.
        suggest(TOKEN_USER_B, "{}").andExpect(jsonPath("$.data.todayPlaces", hasSize(0)));
    }

    @Test
    void todayPlaces_noTripToday_empty() throws Exception {
        suggest(TOKEN_USER_A, "{}").andExpect(status().isOk()).andExpect(jsonPath("$.data.todayPlaces", hasSize(0)));
    }

    /** Hai điểm mẫu liền nhau cách khoảng 152 m; đứng ở …e0101 thì trong 2 km có đủ các nơi có toạ độ. */
    @Test
    void nearbyPlaces_nearestFirst_roundedDistance() throws Exception {
        suggest(TOKEN_USER_B, "{\"location\":{\"lat\":21.0295,\"lng\":105.8552},\"limit\":3}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nearbyPlaces", hasSize(3)))
                .andExpect(jsonPath("$.data.nearbyPlaces[0].placeId").value(ATTRACTION.toString()))
                .andExpect(jsonPath("$.data.nearbyPlaces[0].distanceMeters").value(0))
                .andExpect(jsonPath("$.data.nearbyPlaces[1].distanceMeters").value(150))
                .andExpect(jsonPath("$.data.nearbyPlaces[0].tripId").isEmpty());
        // …e0110 cách khoảng 1,4 km; đứng xa hơn 2 km thì không có nơi nào.
        suggest(TOKEN_USER_B, "{\"location\":{\"lat\":21.0295,\"lng\":105.8552}}")
                .andExpect(jsonPath("$.data.nearbyPlaces", hasSize(9)));
        suggest(TOKEN_USER_B, "{\"location\":{\"lat\":21.2,\"lng\":105.8552}}")
                .andExpect(jsonPath("$.data.nearbyPlaces", hasSize(0)));
    }

    /** TASK-216: ATTRACTION là nơi mẫu có ảnh, DINING chưa có. */
    @Test
    void coverPhoto_inEveryGroup_nullWithoutPhoto() throws Exception {
        moveTripToToday();
        suggest(TOKEN_USER_A, "{\"q\":\"Điểm tham quan mẫu 01-01\",\"location\":{\"lat\":21.0295,\"lng\":105.8552}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.todayPlaces[0].coverPhoto.url").isNotEmpty())
                .andExpect(jsonPath("$.data.todayPlaces[0].coverPhoto.width").value(320))
                .andExpect(jsonPath("$.data.todayPlaces[1].coverPhoto").value(nullValue()))
                .andExpect(jsonPath("$.data.nearbyPlaces[0].coverPhoto.url").isNotEmpty())
                .andExpect(jsonPath("$.data.searchResults[0].coverPhoto.url").isNotEmpty());
    }

    @Test
    void search_ignoresAccents_prefixFirst() throws Exception {
        suggest(TOKEN_USER_B, "{\"q\":\" quan an mau 01 \",\"limit\":30}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.searchResults", hasSize(2)))
                .andExpect(jsonPath("$.data.searchResults[*].name", everyItem(startsWith("Quán ăn mẫu 01"))));
        // "quan": "Quán ăn…" bắt đầu bằng từ khoá nên đứng trước "Điểm tham quan…".
        suggest(TOKEN_USER_B, "{\"q\":\"quan\",\"limit\":30}")
                .andExpect(jsonPath("$.data.searchResults", hasSize(30)))
                .andExpect(jsonPath("$.data.searchResults[0].name", startsWith("Quán ăn")))
                .andExpect(jsonPath("$.data.searchResults[29].name", startsWith("Điểm tham quan")));
    }

    @Test
    void invalid_422() throws Exception {
        for (String[] c : new String[][]{
                {"{\"q\":\" a \"}", "q"},
                {"{\"q\":\"" + "a".repeat(101) + "\"}", "q"},
                {"{\"limit\":0}", "limit"},
                {"{\"limit\":31}", "limit"},
                {"{\"location\":{\"lng\":105}}", "location"},
                {"{\"location\":{\"lat\":21,\"lng\":181}}", "location"}}) {
            suggest(TOKEN_USER_B, c[0]).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.error.details.fieldErrors[*].field", hasItem(c[1])));
        }
    }

    private void moveTripToToday() {
        LocalDate today = LocalDate.now(ClockConfig.BUSINESS_ZONE);
        jdbc.update("UPDATE trip SET start_date = ?, end_date = ? WHERE id = ?::uuid", today, today.plusDays(1), TRIP);
        jdbc.update("UPDATE itinerary_day SET day_date = ?::date + (day_index - 1) WHERE itinerary_id = "
                + "(SELECT id FROM itinerary WHERE trip_id = ?::uuid)", today, TRIP);
    }

    private ResultActions suggest(String token, String body) throws Exception {
        return mvc.perform(authed(post(ApiPaths.COMMUNITY_CHECKIN_PLACE_SUGGESTIONS), token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
