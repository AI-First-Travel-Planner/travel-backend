package com.aitravelplanner.trip.api;

import com.aitravelplanner.TravelBackendApplication;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.support.PostgisContainerConfig;
import com.aitravelplanner.support.TestData;
import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Kiểm thử tích hợp {@code GET /api/app/v1/trip/destinations} khi {@code INTEGRATION_MAPS=real}:
 * không có {@code q} vẫn đọc Database; có {@code q} gọi Mapbox v6 bằng {@code MAPBOX_ACCESS_TOKEN},
 * giữ nguyên điểm đến trùng tên trong DB và lưu điểm đến mới để dùng tạo Trip.
 */
@SpringBootTest(classes = {TravelBackendApplication.class, PostgisContainerConfig.class})
@AutoConfigureMockMvc
class DestinationMapboxIT {

    private static HttpServer server;
    private static final AtomicInteger REQUEST_COUNT = new AtomicInteger();
    private static final AtomicReference<String> LAST_QUERY = new AtomicReference<>();
    private static final AtomicReference<Integer> NEXT_STATUS = new AtomicReference<>(200);
    private static final AtomicReference<String> NEXT_BODY = new AtomicReference<>("{\"type\":\"FeatureCollection\",\"features\":[]}");

    @DynamicPropertySource
    static void registerMapboxMockServer(DynamicPropertyRegistry registry) throws IOException {
        if (server == null) {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/search/geocode/v6/forward", exchange -> {
                REQUEST_COUNT.incrementAndGet();
                LAST_QUERY.set(exchange.getRequestURI().getRawQuery());
                int status = NEXT_STATUS.get();
                byte[] body = NEXT_BODY.get().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(status, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
            server.start();
        }
        registry.add("app.integration.identity.mode", () -> "mock");
        registry.add("app.integration.ai.mode", () -> "mock");
        registry.add("app.integration.maps.mode", () -> "real");
        registry.add("app.integration.maps.mapbox.access-token", () -> "pk.test-mapbox-token");
        registry.add("app.integration.maps.mapbox.base-url", () -> "http://127.0.0.1:" + server.getAddress().getPort());
        registry.add("app.legal.terms-version", () -> "mock-1");
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
        jdbc.update("DELETE FROM destination WHERE sort_order > 6");
        REQUEST_COUNT.set(0);
        LAST_QUERY.set(null);
        NEXT_STATUS.set(200);
    }

    @Test
    void withoutQuery_readsDatabaseOnly_andNeverCallsMapbox() throws Exception {
        mvc.perform(get(ApiPaths.TRIP_DESTINATIONS)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(6)))
                .andExpect(jsonPath("$.pagination.total").value(6));

        assertThat(REQUEST_COUNT.get()).isZero();
    }

    @Test
    void withQuery_existingDestination_callsMapboxV6WithToken_andReusesSeededId() throws Exception {
        NEXT_BODY.set("""
                {"type":"FeatureCollection","features":[
                  {"type":"Feature","id":"mb.dn","geometry":{"type":"Point","coordinates":[108.2022,16.0544]},
                   "properties":{"mapbox_id":"mb.dn","feature_type":"place","name":"Đà Nẵng",
                     "place_formatted":"Việt Nam"}}
                ]}""");

        mvc.perform(get(ApiPaths.TRIP_DESTINATIONS).param("q", "Đà Nẵng")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value("01900000-0000-7000-8000-000000000002"))
                .andExpect(jsonPath("$.data[0].code").value("da_nang"))
                .andExpect(jsonPath("$.data[0].name").value("Đà Nẵng"));

        assertThat(REQUEST_COUNT.get()).isEqualTo(1);
        String decodedQuery = URLDecoder.decode(LAST_QUERY.get(), StandardCharsets.UTF_8);
        assertThat(decodedQuery).contains("access_token=pk.test-mapbox-token");
        assertThat(decodedQuery).contains("limit=10");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM destination", Integer.class)).isEqualTo(6);
    }

    @Test
    void withQuery_newDestination_persistsInDatabase_andCanBeUsedToCreateTrip() throws Exception {
        NEXT_BODY.set("""
                {"type":"FeatureCollection","features":[
                  {"type":"Feature","id":"mb.nt","geometry":{"type":"Point","coordinates":[109.1967,12.2388]},
                   "properties":{"mapbox_id":"mb.nt","feature_type":"place","name":"Nha Trang",
                     "place_formatted":"Khánh Hòa, Việt Nam"}}
                ]}""");

        String destResponse = mvc.perform(get(ApiPaths.TRIP_DESTINATIONS).param("q", "Nha Trang")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].code").value("nha_trang"))
                .andExpect(jsonPath("$.data[0].name").value("Nha Trang"))
                .andExpect(jsonPath("$.data[0].timezone").value("Asia/Ho_Chi_Minh"))
                .andReturn().getResponse().getContentAsString();

        String newDestinationId = JsonPath.read(destResponse, "$.data[0].id");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM destination", Integer.class)).isEqualTo(7);

        String start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5).toString();
        String end = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(7).toString();
        String tripBody = "{\"destinationIds\":[\"" + newDestinationId + "\"],\"startDate\":\"" + start
                + "\",\"endDate\":\"" + end + "\",\"budgetVnd\":8000000}";

        mvc.perform(post(ApiPaths.TRIP_TRIPS)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tripBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.destinations[0].destinationId").value(newDestinationId))
                .andExpect(jsonPath("$.data.destinations[0].name").value("Nha Trang"));
    }

    @Test
    void withQuery_whenMapboxFails_returns503() throws Exception {
        NEXT_STATUS.set(500);
        NEXT_BODY.set("{\"message\":\"internal error\"}");

        mvc.perform(get(ApiPaths.TRIP_DESTINATIONS).param("q", "Nha Trang")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("COMMON_SERVICE_UNAVAILABLE"));
    }
}
