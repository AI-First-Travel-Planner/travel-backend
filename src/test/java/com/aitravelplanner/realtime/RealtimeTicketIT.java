package com.aitravelplanner.realtime;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.realtime.application.RealtimeTickets;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Optional;
import java.util.UUID;

import static com.aitravelplanner.chat.ChatFixtures.USER_A;
import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_EMAIL_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-202 · {@code realtime-api.md} v0.1 §2.1. */
@WebLayerTest
class RealtimeTicketIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    RealtimeTickets tickets;

    private ResultActions issue(String token, String body) throws Exception {
        return mvc.perform(authed(post(ApiPaths.REALTIME_TICKETS), token).contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private static String device(Object id) {
        return "{\"deviceId\":\"" + id + "\"}";
    }

    @Test
    void issue_bindsCallerDeviceAndSession() throws Exception {
        UUID device = UUID.randomUUID();
        String body = issue(TOKEN_USER_A, device(device)).andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(30))
                .andExpect(jsonPath("$.data.url", matchesPattern("wss?://[^/]+/api/app/v1/realtime/socket")))
                .andReturn().getResponse().getContentAsString();
        assertThat(tickets.redeem(JsonPath.read(body, "$.data.ticket")))
                .isEqualTo(Optional.of(new RealtimeTickets.Grant(USER_A, device, TOKEN_USER_A)));
    }

    @Test
    void issue_rejects() throws Exception {
        for (String body : new String[]{"{}", "{\"deviceId\":null}", device("x"), "{\"deviceId\":1}"}) {
            issue(TOKEN_USER_A, body).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("deviceId"));
        }
        mvc.perform(post(ApiPaths.REALTIME_TICKETS).contentType(MediaType.APPLICATION_JSON)
                .content(device(UUID.randomUUID()))).andExpect(status().isUnauthorized());
        issue(TOKEN_EMAIL_NEW, device(UUID.randomUUID())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));
    }

    @Test
    void issue_twentyFirstInAMinute_429() throws Exception {
        for (int i = 0; i < 20; i++) {
            issue(TOKEN_USER_B, device(UUID.randomUUID())).andExpect(status().isOk());
        }
        issue(TOKEN_USER_B, device(UUID.randomUUID())).andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.error.code").value("COMMON_RATE_LIMITED"));
    }
}
