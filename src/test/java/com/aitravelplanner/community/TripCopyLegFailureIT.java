package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.itinerary.persistence.ItineraryLegRepository;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * TASK-060: lỗi khi tính lại chặng (đọc, ghi CSDL trong bộ tính chặng) không làm hỏng lần chép — chuyến, lịch và bản
 * ghi chép đã lưu; chặng tính sau khi giao dịch chép xong, như sửa tay (TASK-033).
 */
@WebLayerTest
class TripCopyLegFailureIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @MockitoSpyBean
    ItineraryLegRepository legs;

    @BeforeEach
    void setUp() {
        clean();
    }

    @AfterEach
    void clean() {
        reset(legs);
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
    void legWriteFails_copyStillCreated() throws Exception {
        doThrow(new DataAccessResourceFailureException("ép lỗi")).when(legs).deleteIntracityByDayIdIn(anyCollection());

        MockHttpServletResponse r = mvc.perform(authed(post(ApiPaths.COMMUNITY_SHARED_TRIP_COPIES
                        .replace("{sharedTripId}", CommunityMockSeeder.SHARED_TRIP_1.toString())), TOKEN_USER_B)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"startDate\":\"" + LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1)
                        + "\",\"budgetVnd\":8000000}")).andReturn().getResponse();

        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        UUID tripId = UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.tripId"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM itinerary WHERE trip_id = ?", Integer.class, tripId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_trip_copy WHERE trip_id = ?", Integer.class,
                tripId)).isEqualTo(1);
    }
}
