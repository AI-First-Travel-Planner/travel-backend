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
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * TASK-031 §10 TC-01 → TC-03 — adapter Vietmap Route v4 với máy chủ HTTP cục bộ. Phản hồi mẫu: Hồ Gươm → Lăng Bác,
 * {@code motorcycle}, đo 09/12/2026 (khoảng cách, thời gian giữ nguyên; {@code points} rút còn 3 điểm).
 */
class VietmapRouteProviderTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static final String KEY = "test-key-0123456789";
    static final BigDecimal LAT_A = new BigDecimal("21.028511");
    static final BigDecimal LNG_A = new BigDecimal("105.852144");
    static final BigDecimal LAT_B = new BigDecimal("21.036980");
    static final BigDecimal LNG_B = new BigDecimal("105.834670");

    /** Đồng hồ đổi được, để thử sang ngày mới. */
    static final class MutableClock extends Clock {
        Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    HttpServer server;
    ExecutorService serverThreads;
    final CountDownLatch release = new CountDownLatch(1);
    final List<String> seenQueries = new CopyOnWriteArrayList<>();
    volatile int status = 200;
    volatile String reply = "";
    volatile boolean hang;
    volatile String seenPath;
    // 2026-12-09 16:59 UTC = 23:59 giờ Việt Nam
    final MutableClock clock = new MutableClock(Instant.parse("2026-12-09T16:59:00Z"));

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        serverThreads = Executors.newCachedThreadPool();
        server.setExecutor(serverThreads);
        server.createContext("/", exchange -> {
            seenPath = exchange.getRequestURI().getPath();
            seenQueries.add(exchange.getRequestURI().getRawQuery());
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

    VietmapRouteProvider provider(int dailyLimit) {
        return new VietmapRouteProvider(RouteIntegrationConfig.httpClient(
                "http://127.0.0.1:" + server.getAddress().getPort()), KEY, "vietmap-route-v4", dailyLimit, clock);
    }

    VietmapRouteProvider provider() {
        return provider(450);
    }

    static String fixture() throws IOException {
        try (InputStream in = VietmapRouteProviderTest.class
                .getResourceAsStream("/routes/vietmap-route-ho-guom-lang-bac.json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    static List<String> params(String rawQuery, String name) {
        List<String> out = new ArrayList<>();
        for (String pair : rawQuery.split("&")) {
            String[] kv = pair.split("=", 2);
            if (URLDecoder.decode(kv[0], StandardCharsets.UTF_8).equals(name)) {
                out.add(URLDecoder.decode(kv.length > 1 ? kv[1] : "", StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    @Test
    void tc01_route_readsPath_keepsPolyline_sendsVehicleAndPoints() throws Exception {
        reply = fixture();
        JsonNode path = JSON.readTree(reply).path("paths").path(0);

        RouteResult r = provider().route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.MOTOR_SCOOTER);

        assertThat(r.isAvailable()).isTrue();
        assertThat(r.seconds()).isEqualTo(370); // ⌈369778 ms / 1000⌉
        assertThat(r.meters()).isEqualTo(2_864); // làm tròn 2864.2
        assertThat(r.polyline5()).isEqualTo(path.path("points").asText());
        assertThat(seenPath).isEqualTo("/api/route/v4");
        String q = seenQueries.get(0);
        assertThat(params(q, "vehicle")).containsExactly("motorcycle");
        assertThat(params(q, "apikey")).containsExactly(KEY);
        assertThat(params(q, "points_encoded")).containsExactly("true");
        assertThat(params(q, "point")).hasSize(2);
        List<BigDecimal> from = Arrays.stream(params(q, "point").get(0).split(",")).map(BigDecimal::new).toList();
        List<BigDecimal> to = Arrays.stream(params(q, "point").get(1).split(",")).map(BigDecimal::new).toList();
        assertThat(from.get(0)).isEqualByComparingTo(LAT_A);
        assertThat(from.get(1)).isEqualByComparingTo(LNG_A);
        assertThat(to.get(0)).isEqualByComparingTo(LAT_B);
        assertThat(to.get(1)).isEqualByComparingTo(LNG_B);
    }

    @Test
    void tc01_auto_isCar() throws Exception {
        reply = fixture();

        provider().route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO);

        assertThat(params(seenQueries.get(0), "vehicle")).containsExactly("car");
    }

    @Test
    void tc02_zeroResults_isNoRoute() {
        reply = "{\"license\":\"vietmap\",\"code\":\"ZERO_RESULTS\",\"messages\":null,\"paths\":[]}";

        assertThat(provider().route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO)).isEqualTo(RouteResult.noRoute());
    }

    @Test
    void tc02_overDailyLimit_throws() {
        reply = "{\"code\":\"OVER_DAILY_LIMIT\",\"messages\":[\"limit\"]}";

        assertThatThrownBy(() -> provider().route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO))
                .isInstanceOf(RouteUnavailableException.class);
    }

    @Test
    void tc02_unauthorized_throws_messageHasNoKey() {
        status = 401;
        reply = "{\"code\":\"UNAUTHORIZED\"}";

        assertThatThrownBy(() -> provider().route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO))
                .isInstanceOf(RouteUnavailableException.class)
                .satisfies(e -> assertNoKey(e));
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
        reply = "{\"code\":\"OK\",\"paths\":[{\"distance\":10}]}";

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
    void tc02_connectionRefused_throws_messageHasNoKey() {
        VietmapRouteProvider p = new VietmapRouteProvider(RouteIntegrationConfig.httpClient("http://127.0.0.1:1"),
                KEY, "v", 450, clock);

        assertThatThrownBy(() -> p.route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO))
                .isInstanceOf(RouteUnavailableException.class)
                .satisfies(e -> assertNoKey(e));
    }

    @Test
    void tc02_pedestrian_isRejected_noCall() {
        assertThatThrownBy(() -> provider().route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.PEDESTRIAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(seenQueries).isEmpty();
    }

    @Test
    void tc03_dailyLimit_stopsCalling_resetsNextDayVietnamTime() throws Exception {
        reply = fixture();
        VietmapRouteProvider p = provider(2);

        p.route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO);
        status = 500;
        assertThatThrownBy(() -> p.route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO))
                .isInstanceOf(RouteUnavailableException.class);
        status = 200;
        assertThatThrownBy(() -> p.route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO))
                .isInstanceOf(RouteQuotaExceededException.class);
        assertThat(seenQueries).hasSize(2);

        clock.now = Instant.parse("2026-12-09T17:00:00Z"); // 00:00 ngày 10/12 giờ Việt Nam

        assertThat(p.route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO).isAvailable()).isTrue();
        assertThat(seenQueries).hasSize(3);
    }

    @Test
    void sourceAndVersion() {
        VietmapRouteProvider p = provider();

        assertThat(p.dataVersion()).isEqualTo("vietmap-route-v4");
        assertThat(p.sourceName(RouteProfile.AUTO)).isEqualTo("Vietmap");
        assertThat(p.sourceUpdatedAt()).isNull();
    }

    static void assertNoKey(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            assertThat(String.valueOf(t.getMessage())).doesNotContain(KEY);
        }
    }
}
