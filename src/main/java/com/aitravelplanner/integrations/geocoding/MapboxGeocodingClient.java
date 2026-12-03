package com.aitravelplanner.integrations.geocoding;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Mapbox Geocoding API v6 — forward geocoding ({@code GET /search/geocode/v6/forward}). REST bằng {@link RestClient},
 * không thêm thư viện (rule 02, ADR-E05). Không log URL, câu truy vấn hay khoá.
 */
public class MapboxGeocodingClient implements GeocodingClient {

    static final String FORWARD_PATH = "/search/geocode/v6/forward";
    private static final int STORAGE_LOOKUP_LIMIT = 10;

    /**
     * @param country  giới hạn quốc gia (ISO alpha-2, vd {@code vn}); rỗng = không giới hạn
     * @param language ngôn ngữ tên trả về (vd {@code vi})
     * @param types    loại kết quả, vd {@code place,locality,district,region}
     */
    public record Settings(String accessToken, String country, String language, String types) {
    }

    private final RestClient restClient;
    private final Settings settings;

    /** {@code restClient} đã đặt {@code baseUrl} (vd {@code https://api.mapbox.com}) và timeout. */
    public MapboxGeocodingClient(RestClient restClient, Settings settings) {
        this.restClient = restClient;
        this.settings = settings;
    }

    @Override
    public String source() {
        return "mapbox";
    }

    @Override
    public List<GeocodedPlace> search(String query, int limit) {
        return forward(query, limit, false);
    }

    @Override
    public Optional<GeocodedPlace> resolveForStorage(String query, String providerRef) {
        return forward(query, STORAGE_LOOKUP_LIMIT, true).stream()
                .filter(p -> providerRef.equals(p.providerRef()))
                .findFirst();
    }

    private List<GeocodedPlace> forward(String query, int limit, boolean permanent) {
        JsonNode body;
        try {
            body = restClient.get()
                    .uri(b -> {
                        // Chữ người dùng gõ + khoá đi qua biến URI ⇒ được mã hoá chặt ("&", "+" không phá query)
                        b.path(FORWARD_PATH)
                                .queryParam("q", "{q}")
                                .queryParam("limit", limit)
                                .queryParam("autocomplete", !permanent)
                                .queryParam("permanent", permanent)
                                .queryParam("types", settings.types())
                                .queryParam("language", settings.language());
                        if (settings.country() != null && !settings.country().isBlank()) {
                            b.queryParam("country", settings.country());
                        }
                        return b.queryParam("access_token", "{token}")
                                .build(Map.of("q", query, "token", settings.accessToken()));
                    })
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw new GeocodingException("Mapbox geocoding failed: HTTP " + e.getStatusCode().value());
        } catch (RestClientException e) {
            throw new GeocodingException("Mapbox geocoding failed: " + e.getClass().getSimpleName());
        }
        List<GeocodedPlace> out = new ArrayList<>();
        if (body == null) {
            return out;
        }
        for (JsonNode feature : body.path("features")) {
            GeocodedPlace place = toPlace(feature);
            if (place != null) {
                out.add(place);
            }
        }
        return out;
    }

    private static GeocodedPlace toPlace(JsonNode feature) {
        JsonNode p = feature.path("properties");
        String ref = text(p, "mapbox_id");
        if (ref == null) {
            ref = text(feature, "id");
        }
        String name = text(p, "name_preferred");
        if (name == null) {
            name = text(p, "name");
        }
        Double lat = p.path("coordinates").hasNonNull("latitude") ? p.path("coordinates").get("latitude").asDouble()
                : coordinate(feature, 1);
        Double lng = p.path("coordinates").hasNonNull("longitude") ? p.path("coordinates").get("longitude").asDouble()
                : coordinate(feature, 0);
        if (ref == null || name == null || lat == null || lng == null) {
            return null;
        }
        String fullName = text(p, "full_address");
        if (fullName == null) {
            String formatted = text(p, "place_formatted");
            fullName = formatted == null ? name : name + ", " + formatted;
        }
        String country = text(p.path("context").path("country"), "country_code");
        return new GeocodedPlace(ref, name, fullName, text(p, "feature_type"),
                text(p.path("context").path("region"), "name"),
                country == null ? null : country.toUpperCase(Locale.ROOT),
                scale(lat), scale(lng));
    }

    private static Double coordinate(JsonNode feature, int index) {
        JsonNode c = feature.path("geometry").path("coordinates");
        return c.isArray() && c.size() > index ? c.get(index).asDouble() : null;
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() || v.asText().isBlank() ? null : v.asText().trim();
    }

    private static BigDecimal scale(double v) {
        return BigDecimal.valueOf(v).setScale(6, RoundingMode.HALF_UP);
    }
}
