package com.aitravelplanner.integrations.routes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * TASK-030 §10 TC-01, TC-02 — adapter Valhalla với máy chủ HTTP cục bộ. Phản hồi mẫu: Valhalla 3.9.3, bản trích OSM
 * 2026-12-01, Hồ Gươm → Lăng Bác, {@code motor_scooter} (dữ liệu © OpenStreetMap contributors, ODbL).
 */
class ValhallaRouteProviderTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static final BigDecimal LAT_A = new BigDecimal("21.0287");
    static final BigDecimal LNG_A = new BigDecimal("105.8524");
    static final BigDecimal LAT_B = new BigDecimal("21.0368");
    static final BigDecimal LNG_B = new BigDecimal("105.8346");

    HttpServer server;
    ExecutorService serverThreads;
    final CountDownLatch release = new CountDownLatch(1);
    volatile int status = 200;
    volatile String reply = "";
    volatile boolean hang;
    volatile String seenPath;
    volatile String seenBody;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        serverThreads = Executors.newCachedThreadPool();
        server.setExecutor(serverThreads);
        server.createContext("/", exchange -> {
            seenPath = exchange.getRequestURI().getPath();
            seenBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (hang) {
                try {
                    release.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        release.countDown();
        server.stop(0);
        serverThreads.shutdownNow();
    }

    ValhallaRouteProvider provider() {
        return new ValhallaRouteProvider(RouteIntegrationConfig.httpClient(
                "http://127.0.0.1:" + server.getAddress().getPort()), "3.9.3+osm-2026-12-01",
                Instant.parse("2026-12-01T20:58:13Z"));
    }

    static String fixture() throws IOException {
        try (InputStream in = ValhallaRouteProviderTest.class
                .getResourceAsStream("/routes/valhalla-route-ho-guom-lang-bac.json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void tc01_route_readsSummary_convertsShape_sendsCosting() throws Exception {
        reply = fixture();
        JsonNode trip = JSON.readTree(reply).path("trip");

        RouteResult r = provider().route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.MOTOR_SCOOTER);

        assertThat(r.isAvailable()).isTrue();
        assertThat(r.seconds()).isEqualTo((int) Math.round(trip.path("summary").path("time").asDouble()));
        assertThat(r.meters()).isEqualTo((int) Math.round(trip.path("summary").path("length").asDouble() * 1000));
        List<long[]> six = Polyline.decode(trip.path("legs").path(0).path("shape").asText());
        List<long[]> five = Polyline.decode(r.polyline5());
        assertThat(five).hasSameSizeAs(six);
        for (int i = 0; i < six.size(); i++) {
            assertThat(five.get(i)[0]).isEqualTo(Math.floorDiv(six.get(i)[0] + 5, 10));
            assertThat(five.get(i)[1]).isEqualTo(Math.floorDiv(six.get(i)[1] + 5, 10));
        }
        assertThat(seenPath).isEqualTo("/route");
        JsonNode body = JSON.readTree(seenBody);
        assertThat(body.path("costing").asText()).isEqualTo("motor_scooter");
        assertThat(body.path("locations").get(0).path("lat").decimalValue()).isEqualByComparingTo(LAT_A);
        assertThat(body.path("locations").get(1).path("lon").decimalValue()).isEqualByComparingTo(LNG_B);
        assertThat(body.has("date_time")).isFalse();
    }

    @Test
    void tc02_noRouteCodes_areNoRoute() {
        for (int code : List.of(442, 171, 154)) {
            status = 400;
            reply = "{\"error_code\":" + code + ",\"error\":\"x\",\"status_code\":400}";

            assertThat(provider().route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO)).isEqualTo(RouteResult.noRoute());
        }
    }

    @Test
    void tc02_otherBadRequest_throws() {
        status = 400;
        reply = "{\"error_code\":100,\"error\":\"Failed to parse json request\",\"status_code\":400}";

        assertThatThrownBy(() -> provider().route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO))
                .isInstanceOf(RouteUnavailableException.class);
    }

    @Test
    void tc02_serverError_throws() {
        status = 500;
        reply = "oops";

        assertThatThrownBy(() -> provider().route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO))
                .isInstanceOf(RouteUnavailableException.class);
    }

    @Test
    void tc02_brokenJson_throws() {
        reply = "{\"trip\":{\"summary\":{}}}";

        assertThatThrownBy(() -> provider().route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO))
                .isInstanceOf(RouteUnavailableException.class);
    }

    @Test
    void tc02_slowerThanReadTimeout_throws() {
        hang = true;
        reply = "{}";
        long started = System.nanoTime();

        assertThatThrownBy(() -> provider().route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO))
                .isInstanceOf(RouteUnavailableException.class);
        assertThat(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started)).isLessThan(10);
    }

    @Test
    void connectionRefused_throws() {
        ValhallaRouteProvider p = new ValhallaRouteProvider(RouteIntegrationConfig.httpClient("http://127.0.0.1:1"),
                "v", null);

        assertThatThrownBy(() -> p.route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO))
                .isInstanceOf(RouteUnavailableException.class);
    }
}
