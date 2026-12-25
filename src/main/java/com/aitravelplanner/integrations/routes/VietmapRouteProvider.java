package com.aitravelplanner.integrations.routes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * {@link RouteProvider} thật cho xe máy, ô tô: Vietmap Route v4 (TASK-031 FR-T031-1, FR-T031-2; ADR-E05 sửa 09/12/2026
 * S9, S11). Đường vẽ Vietmap đã là {@code polyline5}. Tự ngừng gọi khi đã gọi đủ ngưỡng trong ngày (giờ Việt Nam).
 * Khoá API không xuất hiện trong thông điệp lỗi.
 */
public class VietmapRouteProvider implements RouteProvider {

    public static final String SOURCE_NAME = "Vietmap";
    public static final String DEFAULT_DATA_VERSION = "vietmap-route-v4";
    static final ZoneId QUOTA_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient http;
    private final String apiKey;
    private final String dataVersion;
    private final int dailyLimit;
    private final Clock clock;
    private LocalDate day;
    private int callsToday;

    public VietmapRouteProvider(RestClient.Builder http, String apiKey, String dataVersion, int dailyLimit,
                                Clock clock) {
        this.http = http.build();
        this.apiKey = Objects.requireNonNull(apiKey, "apiKey");
        this.dataVersion = Objects.requireNonNull(dataVersion, "dataVersion");
        if (dailyLimit <= 0) {
            throw new IllegalArgumentException("dailyLimit must be > 0");
        }
        this.dailyLimit = dailyLimit;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public RouteResult route(BigDecimal fromLat, BigDecimal fromLng, BigDecimal toLat, BigDecimal toLng,
                             RouteProfile profile) {
        String vehicle = vehicle(profile);
        if (!acquire()) {
            throw new RouteQuotaExceededException("vietmap daily limit reached (" + dailyLimit + ")");
        }
        byte[] response;
        try {
            response = http.get()
                    .uri(b -> b.path("/api/route/v4")
                            .queryParam("apikey", apiKey)
                            .queryParam("point", fromLat.toPlainString() + "," + fromLng.toPlainString())
                            .queryParam("point", toLat.toPlainString() + "," + toLng.toPlainString())
                            .queryParam("vehicle", vehicle)
                            .queryParam("points_encoded", "true")
                            .build())
                    .exchange((req, res) -> {
                        HttpStatusCode status = res.getStatusCode();
                        byte[] bytes = res.getBody().readAllBytes();
                        if (!status.is2xxSuccessful()) {
                            if ("ZERO_RESULTS".equals(code(bytes))) {
                                return new byte[0];
                            }
                            throw new RouteUnavailableException("vietmap http " + status.value());
                        }
                        return bytes;
                    });
        } catch (RestClientException e) {
            // Không giữ nguyên nhân: thông điệp lỗi mạng có URL chứa khoá
            throw new RouteUnavailableException("vietmap call failed: " + e.getClass().getSimpleName());
        }
        if (response.length == 0) {
            return RouteResult.noRoute();
        }
        return parse(response);
    }

    private static String vehicle(RouteProfile profile) {
        return switch (profile) {
            case MOTOR_SCOOTER -> "motorcycle";
            case AUTO -> "car";
            case PEDESTRIAN -> throw new IllegalArgumentException("Vietmap Route v4 has no pedestrian profile");
        };
    }

    private synchronized boolean acquire() {
        LocalDate today = clock.instant().atZone(QUOTA_ZONE).toLocalDate();
        if (!today.equals(day)) {
            day = today;
            callsToday = 0;
        }
        if (callsToday >= dailyLimit) {
            return false;
        }
        callsToday++;
        return true;
    }

    private static RouteResult parse(byte[] bytes) {
        try {
            JsonNode root = JSON.readTree(bytes);
            String code = root.path("code").asText("");
            if ("ZERO_RESULTS".equals(code)) {
                return RouteResult.noRoute();
            }
            if (!"OK".equals(code)) {
                throw new RouteUnavailableException("vietmap code " + (code.isEmpty() ? "missing" : code));
            }
            JsonNode path = root.path("paths").path(0);
            JsonNode points = path.path("points");
            if (!path.path("time").isNumber() || !path.path("distance").isNumber() || !points.isTextual()
                    || points.asText().isEmpty()) {
                throw new RouteUnavailableException("vietmap response without time, distance or points");
            }
            int seconds = (int) Math.ceil(path.path("time").asDouble() / 1000.0);
            int meters = (int) Math.round(path.path("distance").asDouble());
            return RouteResult.available(seconds, meters, points.asText());
        } catch (IOException | IllegalArgumentException e) {
            throw new RouteUnavailableException("vietmap response unreadable", e);
        }
    }

    private static String code(byte[] bytes) {
        try {
            return JSON.readTree(bytes).path("code").asText(null);
        } catch (IOException e) {
            return null;
        }
    }

    public int dailyLimit() {
        return dailyLimit;
    }

    @Override
    public String dataVersion() {
        return dataVersion;
    }

    @Override
    public Instant sourceUpdatedAt() {
        return null;
    }

    @Override
    public String sourceName(RouteProfile profile) {
        return SOURCE_NAME;
    }
}
