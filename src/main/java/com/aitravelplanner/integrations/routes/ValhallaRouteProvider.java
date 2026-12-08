package com.aitravelplanner.integrations.routes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * {@link RouteProvider} thật: Valhalla tự dựng, {@code POST /route} (TASK-030 FR-T030-2, ADR-E05 sửa 08/12/2026 S1).
 * Không giao thông thời gian thực; đường vẽ đổi 1e-6 → {@code polyline5}.
 */
public class ValhallaRouteProvider implements RouteProvider {

    /** 442 không tìm được đường · 171 không có đường gần điểm · 154 quá giới hạn khoảng cách. */
    static final Set<Integer> NO_ROUTE_CODES = Set.of(442, 171, 154);

    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient http;
    private final String dataVersion;
    private final Instant sourceUpdatedAt;

    public ValhallaRouteProvider(RestClient.Builder http, String dataVersion, Instant sourceUpdatedAt) {
        this.http = http.build();
        this.dataVersion = Objects.requireNonNull(dataVersion, "dataVersion");
        this.sourceUpdatedAt = sourceUpdatedAt;
    }

    @Override
    public RouteResult route(BigDecimal fromLat, BigDecimal fromLng, BigDecimal toLat, BigDecimal toLng,
                             RouteProfile profile) {
        Map<String, Object> body = Map.of(
                "locations", List.of(Map.of("lat", fromLat, "lon", fromLng), Map.of("lat", toLat, "lon", toLng)),
                "costing", profile.value(),
                "units", "kilometers",
                "directions_type", "none");
        byte[] response;
        try {
            response = http.post().uri("/route").contentType(MediaType.APPLICATION_JSON).body(body)
                    .exchange((req, res) -> {
                        HttpStatusCode status = res.getStatusCode();
                        byte[] bytes = res.getBody().readAllBytes();
                        if (status.value() == 400 && NO_ROUTE_CODES.contains(errorCode(bytes))) {
                            return null;
                        }
                        if (!status.is2xxSuccessful()) {
                            throw new RouteUnavailableException("valhalla http " + status.value());
                        }
                        return bytes;
                    });
        } catch (RestClientException e) {
            throw new RouteUnavailableException("valhalla call failed: " + e.getClass().getSimpleName(), e);
        }
        if (response == null) {
            return RouteResult.noRoute();
        }
        return parse(response);
    }

    private static RouteResult parse(byte[] bytes) {
        try {
            JsonNode trip = JSON.readTree(bytes).path("trip");
            JsonNode summary = trip.path("summary");
            JsonNode shape = trip.path("legs").path(0).path("shape");
            if (!summary.path("time").isNumber() || !summary.path("length").isNumber() || !shape.isTextual()) {
                throw new RouteUnavailableException("valhalla response without trip summary or shape");
            }
            int seconds = (int) Math.round(summary.path("time").asDouble());
            int meters = (int) Math.round(summary.path("length").asDouble() * 1000);
            return RouteResult.available(seconds, meters, Polyline.polyline6To5(shape.asText()));
        } catch (IOException | IllegalArgumentException e) {
            throw new RouteUnavailableException("valhalla response unreadable", e);
        }
    }

    private static Integer errorCode(byte[] bytes) {
        try {
            JsonNode code = JSON.readTree(bytes).path("error_code");
            return code.isInt() ? code.asInt() : null;
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public String dataVersion() {
        return dataVersion;
    }

    @Override
    public Instant sourceUpdatedAt() {
        return sourceUpdatedAt;
    }
}
