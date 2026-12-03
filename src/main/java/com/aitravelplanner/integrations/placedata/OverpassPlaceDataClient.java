package com.aitravelplanner.integrations.placedata;

import com.aitravelplanner.integrations.placedata.OsmPlaceMapper.OsmElement;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * OpenStreetMap qua Overpass API (bản thật của {@link PlaceDataClient}). Gọi REST bằng {@link RestClient}, không thêm
 * thư viện. Máy chủ công cộng có giới hạn tải ⇒ chỉ gọi khi nạp place cho điểm đến, không gọi theo từng request.
 */
public class OverpassPlaceDataClient implements PlaceDataClient {

    /**
     * @param radiusMeters   bán kính quanh tâm điểm đến
     * @param timeoutSeconds giới hạn chạy truy vấn phía Overpass ({@code [timeout:]})
     * @param fetchLimit     số phần tử tối đa mỗi nhóm Overpass trả về
     * @param maxSights      số điểm tham quan giữ lại sau khi chọn
     * @param maxFood        số chỗ ăn uống giữ lại sau khi chọn
     */
    public record Settings(int radiusMeters, int timeoutSeconds, int fetchLimit, int maxSights, int maxFood) {
    }

    private final RestClient restClient;
    private final List<String> interpreterUrls;
    private final Settings settings;

    /**
     * @param interpreterUrls máy chủ Overpass thử lần lượt: lỗi tạm thời (429, 5xx, mất kết nối/hết giờ, remark lỗi
     *                        runtime) ⇒ thử máy chủ kế tiếp; lỗi khác (vd 400) ⇒ dừng ngay. Đo thật 04/11:
     *                        overpass-api.de trả 502 liên tục lúc quá tải.
     */
    public OverpassPlaceDataClient(RestClient restClient, List<String> interpreterUrls, Settings settings) {
        if (interpreterUrls == null || interpreterUrls.isEmpty()) {
            throw new IllegalArgumentException("at least one Overpass URL is required");
        }
        this.restClient = restClient;
        this.interpreterUrls = List.copyOf(interpreterUrls);
        this.settings = settings;
    }

    @Override
    public String source() {
        return "osm";
    }

    /** Lỗi của một máy chủ; {@code transient = true} ⇒ đáng thử máy chủ khác. */
    private static final class AttemptFailed extends RuntimeException {
        private final boolean transientError;

        AttemptFailed(String message, boolean transientError) {
            super(message, null, false, false);
            this.transientError = transientError;
        }
    }

    @Override
    public List<ExternalPlace> fetchAround(BigDecimal latitude, BigDecimal longitude) {
        String query = OsmPlaceMapper.buildQuery(latitude.doubleValue(), longitude.doubleValue(),
                settings.radiusMeters(), settings.timeoutSeconds(), settings.fetchLimit());
        String lastError = null;
        for (String url : interpreterUrls) {
            try {
                return parse(post(url, query));
            } catch (AttemptFailed e) {
                lastError = e.getMessage();
                if (!e.transientError) {
                    break;
                }
            }
        }
        throw new PlaceDataException(lastError);
    }

    private JsonNode post(String url, String query) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("data", query);
        JsonNode body;
        try {
            body = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(form)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            throw new AttemptFailed("Overpass request failed: HTTP " + status, status == 429 || status >= 500);
        } catch (RestClientException e) {
            throw new AttemptFailed("Overpass request failed: " + e.getClass().getSimpleName(), true);
        }
        if (body == null || !body.has("elements")) {
            throw new AttemptFailed("Overpass returned no elements", true);
        }
        String remark = body.path("remark").asText("");
        if (remark.contains("error")) {
            // Overpass báo hết giờ/hết bộ nhớ bằng 200 + remark: kết quả bị cắt, không coi là "không có địa điểm"
            throw new AttemptFailed("Overpass " + remark.split(":")[0].trim(), true);
        }
        if (body.path("elements").isEmpty()) {
            // Một thành phố mà 0 địa điểm có tên là bất thường (thực tế 04/11: máy chủ dự phòng trả rỗng cho Hội An)
            // ⇒ thử máy chủ khác; tất cả rỗng ⇒ lỗi, để còn nạp lại — không ghi READY với 0 place
            throw new AttemptFailed("Overpass returned no places", true);
        }
        return body;
    }

    private List<ExternalPlace> parse(JsonNode body) {
        List<ExternalPlace> mapped = new ArrayList<>();
        for (JsonNode el : body.path("elements")) {
            OsmPlaceMapper.map(toElement(el)).ifPresent(mapped::add);
        }
        return OsmPlaceMapper.select(mapped, settings.maxSights(), settings.maxFood());
    }

    private static OsmElement toElement(JsonNode el) {
        JsonNode point = el.has("lat") ? el : el.path("center");
        Double lat = point.hasNonNull("lat") ? point.get("lat").asDouble() : null;
        Double lon = point.hasNonNull("lon") ? point.get("lon").asDouble() : null;
        Map<String, String> tags = new LinkedHashMap<>();
        el.path("tags").fields().forEachRemaining(f -> tags.put(f.getKey(), f.getValue().asText()));
        return new OsmElement(el.path("type").asText(), el.path("id").asLong(), lat, lon, tags);
    }
}
