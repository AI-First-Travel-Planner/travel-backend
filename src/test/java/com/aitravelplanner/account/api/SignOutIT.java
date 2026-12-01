package com.aitravelplanner.account.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** TASK-017 · FR-T017-1, 2 · AC-T017-1 → 3 — {@code POST /account/sign-out}. */
@WebLayerTest
class SignOutIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b, String token) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    MockHttpServletResponse send(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b).andReturn().getResponse();
    }

    static String code(MockHttpServletResponse r) throws Exception {
        return JsonPath.read(r.getContentAsString(), "$.error.code");
    }

    String createTrip(String token) throws Exception {
        LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10);
        String json = "{\"destinationIds\":[\"01900000-0000-7000-8000-000000000002\"],\"startDate\":\"" + start
                + "\",\"endDate\":\"" + start.plusDays(1) + "\",\"budgetVnd\":5000000}";
        MockHttpServletResponse r = send(authed(post(ApiPaths.TRIP_TRIPS), token)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(json));
        assertThat(r.getStatus()).isEqualTo(201);
        return JsonPath.read(r.getContentAsString(), "$.data.id");
    }

    @Test
    void signOut_200_thenTokenRevoked_dataKept_otherAccountUnaffected() throws Exception {
        String tripId = createTrip(TOKEN_USER_A);

        MockHttpServletResponse r = send(authed(post(ApiPaths.ACCOUNT_SIGN_OUT), TOKEN_USER_A));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(r.getContentAsString(), "$.data.signedOutAt")).isNotBlank();

        MockHttpServletResponse me = send(authed(get(ApiPaths.ACCOUNT_ME), TOKEN_USER_A));
        assertThat(me.getStatus()).isEqualTo(401);
        assertThat(code(me)).isEqualTo("AUTH_SESSION_REVOKED");
        MockHttpServletResponse trips = send(authed(get(ApiPaths.TRIP_TRIPS), TOKEN_USER_A));
        assertThat(trips.getStatus()).isEqualTo(401);

        assertThat(send(authed(get(ApiPaths.ACCOUNT_ME), TOKEN_USER_B)).getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM trip WHERE id = ?", Integer.class,
                UUID.fromString(tripId))).isEqualTo(1);
    }

    @Test
    void signOutAgain_401SessionRevoked() throws Exception {
        assertThat(send(authed(post(ApiPaths.ACCOUNT_SIGN_OUT), TOKEN_USER_A)).getStatus()).isEqualTo(200);

        MockHttpServletResponse again = send(authed(post(ApiPaths.ACCOUNT_SIGN_OUT), TOKEN_USER_A));

        assertThat(again.getStatus()).isEqualTo(401);
        assertThat(code(again)).isEqualTo("AUTH_SESSION_REVOKED");
    }

    @Test
    void revokedToken_publicPathStillWorks_rawTokenNotStored() throws Exception {
        assertThat(send(authed(post(ApiPaths.ACCOUNT_SIGN_OUT), TOKEN_USER_A)).getStatus()).isEqualTo(200);

        assertThat(send(authed(get(ApiPaths.ACCOUNT_LEGAL), TOKEN_USER_A)).getStatus()).isEqualTo(200);

        List<String> hashes = jdbc.queryForList("SELECT token_hash FROM revoked_token", String.class);
        assertThat(hashes).hasSize(1);
        assertThat(hashes.get(0)).hasSize(64).doesNotContain("user-a");
        assertThat(jdbc.queryForObject("SELECT expires_at > now() FROM revoked_token", Boolean.class)).isTrue();
    }

    /** Review TASK-017: CSDL không kiểm được phiên ⇒ 503 có envelope, không lỗi trần. */
    @Test
    void sessionCheckFails_503Envelope() throws Exception {
        jdbc.execute("ALTER TABLE revoked_token RENAME TO revoked_token_off");
        try {
            MockHttpServletResponse r = send(authed(get(ApiPaths.ACCOUNT_ME), TOKEN_USER_A));
            assertThat(r.getStatus()).isEqualTo(503);
            assertThat(code(r)).isEqualTo("COMMON_SERVICE_UNAVAILABLE");
        } finally {
            jdbc.execute("ALTER TABLE revoked_token_off RENAME TO revoked_token");
        }
    }

    @Test
    void unregisteredIdentity_403() throws Exception {
        MockHttpServletResponse r = send(authed(post(ApiPaths.ACCOUNT_SIGN_OUT),
                com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW));
        assertThat(r.getStatus()).isEqualTo(403);
        assertThat(code(r)).isEqualTo("ACCOUNT_NOT_REGISTERED");
    }
}
