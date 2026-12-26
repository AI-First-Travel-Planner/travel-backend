package com.aitravelplanner.itinerary.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.suggestion;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-115 TC-10 · AC-T115-2 — phương án, lịch trình trả ảnh hiện tại nhưng CSDL không giữ URL ảnh. */
@WebLayerTest
class CoverPhotoSnapshotIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    @Test
    void optionAndItinerary_filledOnRead_neverStored() throws Exception {
        String trip = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, trip, "succeeded");
        // P01 là nơi mẫu có ảnh; bản chụp lưu trước TASK-115 chưa có field coverPhoto.
        UUID option = insertOption(jdbc, job, 1, "valid", List.of(Act.of(1, P01, "09:00", "10:00"),
                Act.of(2, P02, "09:00", "10:00")), List.of(suggestion(P01, "missing_visit_duration", 0)));

        String options = mvc.perform(authed(get(ApiPaths.PLANNER_PLAN_JOB_OPTIONS, job), TOKEN_USER_A))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(options, "$.data[0].days[0].activities[0].place.coverPhoto.url"))
                .startsWith("https://");
        assertThat(JsonPath.<String>read(options, "$.data[0].unscheduledSuggestions[0].place.coverPhoto.url"))
                .startsWith("https://");
        assertThat(JsonPath.<Object>read(options, "$.data[0].days[1].activities[0].place.coverPhoto")).isNull();

        mvc.perform(select(trip, TOKEN_USER_A, UUID.randomUUID().toString(), job, option))
                .andExpect(status().isCreated());
        String itinerary = mvc.perform(getItinerary(trip, TOKEN_USER_A)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(itinerary, "$.data.days[0].activities[0].place.coverPhoto.url");
        assertThat(url).startsWith("https://");
        assertThat(JsonPath.<String>read(itinerary, "$.data.unscheduledSuggestions[0].place.coverPhoto.url"))
                .isEqualTo(url);
        assertThat(jdbc.queryForObject("SELECT unscheduled_suggestions::text || lodging_options::text FROM itinerary "
                + "WHERE trip_id = ?", String.class, UUID.fromString(trip))).doesNotContain(url);
    }
}
