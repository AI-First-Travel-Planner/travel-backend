package com.aitravelplanner.integrations.geocoding;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.stream.Stream;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Photon (komoot) — tìm địa danh trên dữ liệu OpenStreetMap, không cần khoá, hỗ trợ gõ tới đâu gợi ý tới đó. Dùng khi
 * không có token Mapbox (journal 2026-11-04-no-mock-criteria-planner). Dữ liệu © OpenStreetMap contributors (ODbL) —
 * được lưu, không vướng điều khoản "permanent" như Mapbox. Không log câu truy vấn.
 */
public class PhotonGeocodingClient implements GeocodingClient {

    static final String API_PATH = "/api/";
    private static final int MAX_FETCH = 20;

    /**
     * @param countryCode chỉ giữ kết quả thuộc nước này (ISO alpha-2, vd {@code VN})
     * @param layers      lớp địa danh của Photon: city · district · locality · state …
     */
    public record Settings(String countryCode, List<String> layers) {
    }

    private final RestClient restClient;
    private final Settings settings;

    /** {@code restClient} đã đặt {@code baseUrl} (vd {@code https://photon.komoot.io}) và timeout. */
    public PhotonGeocodingClient(RestClient restClient, Settings settings) {
        this.restClient = restClient;
        this.settings = settings;
    }

    @Override
    public String source() {
        return "photon";
    }

    @Override
    public List<GeocodedPlace> search(String query, int limit) {
        JsonNode body;
        try {
            body = restClient.get()
                    .uri(b -> {
                        b.path(API_PATH).queryParam("q", "{q}").queryParam("limit", Math.min(MAX_FETCH, limit * 3));
                        settings.layers().forEach(l -> b.queryParam("layer", l));
                        return b.build(Map.of("q", query));
                    })
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw new GeocodingException("Photon geocoding failed: HTTP " + e.getStatusCode().value());
        } catch (RestClientException e) {
            throw new GeocodingException("Photon geocoding failed: " + e.getClass().getSimpleName());
        }
        Map<String, GeocodedPlace> byRef = new LinkedHashMap<>();
        if (body != null) {
            for (JsonNode f : body.path("features")) {
                GeocodedPlace p = toPlace(f);
                if (p != null && settings.countryCode().equalsIgnoreCase(Objects.toString(p.countryCode(), ""))) {
                    byRef.putIfAbsent(p.providerRef(), p);
                }
            }
        }
        return byRef.values().stream().limit(limit).toList();
    }

    @Override
    public Optional<GeocodedPlace> resolveForStorage(String query, String providerRef) {
        return search(query, 10).stream().filter(p -> providerRef.equals(p.providerRef())).findFirst();
    }

    private static GeocodedPlace toPlace(JsonNode feature) {
        JsonNode p = feature.path("properties");
        JsonNode c = feature.path("geometry").path("coordinates");
        String name = text(p, "name");
        if (name == null || !p.hasNonNull("osm_id") || !c.isArray() || c.size() < 2) {
            return null;
        }
        String ref = Objects.toString(text(p, "osm_type"), "") + p.get("osm_id").asText();
        String state = text(p, "state");
        String region = name.equals(state) ? null : state;
        List<String> parts = new ArrayList<>();
        Stream.of(name, region, text(p, "country")).filter(Objects::nonNull).distinct().forEach(parts::add);
        String country = text(p, "countrycode");
        return new GeocodedPlace(ref, name, String.join(", ", parts), text(p, "type"), region,
                country == null ? null : country.toUpperCase(Locale.ROOT),
                scale(c.get(1).asDouble()), scale(c.get(0).asDouble()));
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() || v.asText().isBlank() ? null : v.asText().trim();
    }

    private static BigDecimal scale(double v) {
        return BigDecimal.valueOf(v).setScale(6, RoundingMode.HALF_UP);
    }
}
