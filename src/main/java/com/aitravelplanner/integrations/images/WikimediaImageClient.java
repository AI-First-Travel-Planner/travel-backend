package com.aitravelplanner.integrations.images;

import com.aitravelplanner.itinerary.domain.GeoDistance;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Ảnh từ Wikimedia (Wikipedia + Wikidata + Commons), REST bằng {@link RestClient}, không thêm thư viện.
 * <ul>
 *   <li>Điểm đến: tìm bài Wikipedia theo tên (lần lượt các ngôn ngữ), chỉ nhận bài có toạ độ cách tâm điểm đến
 *       ≤ {@code maxDistanceMeters} và có ảnh tự do ({@code pilicense=free}).</li>
 *   <li>Place: ảnh P18 của mã Wikidata, hoặc file Commons ghi sẵn trong OSM.</li>
 *   <li>Mọi ảnh lấy thông tin tác giả + giấy phép từ Commons; file không nằm trên Commons ⇒ bỏ.</li>
 * </ul>
 * Lỗi bất kỳ ⇒ dừng, trả rỗng (không gọi dồn).
 */
public class WikimediaImageClient implements ImageClient {

    private static final Logger log = LoggerFactory.getLogger(WikimediaImageClient.class);
    private static final String COMMONS_API = "https://commons.wikimedia.org/w/api.php";
    private static final String WIKIDATA_API = "https://www.wikidata.org/w/api.php";
    private static final int COMMONS_BATCH = 50;
    private static final int MAX_PLACE_REFS = 60;
    private static final Pattern TAGS = Pattern.compile("<[^>]*>");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    /**
     * @param languages         ngôn ngữ Wikipedia thử lần lượt (vd {@code vi}, {@code en})
     * @param thumbWidth        chiều rộng ảnh thu nhỏ (px)
     * @param maxDistanceMeters toạ độ bài viết phải cách tâm điểm đến không quá mức này
     */
    public record Settings(List<String> languages, int thumbWidth, double maxDistanceMeters) {
    }

    private final RestClient restClient;
    private final Settings settings;

    public WikimediaImageClient(RestClient restClient, Settings settings) {
        this.restClient = restClient;
        this.settings = settings;
    }

    @Override
    public String source() {
        return "wikimedia";
    }

    @Override
    public Optional<ImageInfo> forDestination(String name, BigDecimal latitude, BigDecimal longitude) {
        try {
            for (String lang : settings.languages()) {
                String file = searchArticleImage(lang, name, latitude.doubleValue(), longitude.doubleValue());
                if (file != null) {
                    String title = "File:" + file;
                    ImageInfo info = commonsInfo(List.of(title)).get(title);
                    if (info != null) {
                        return Optional.of(info);
                    }
                }
            }
        } catch (RestClientException | IllegalStateException e) {
            log.warn("Wikimedia destination image failed: {}", e.getClass().getSimpleName());
        }
        return Optional.empty();
    }

    @Override
    public Map<String, ImageInfo> forPlaces(List<ImageRef> refs) {
        Map<String, String> titleByKey = new LinkedHashMap<>();
        try {
            List<ImageRef> limited = refs.stream().limit(MAX_PLACE_REFS).toList();
            Map<String, String> p18 = wikidataImages(limited.stream()
                    .filter(r -> r.commonsFile() == null && r.wikidataId() != null)
                    .map(ImageRef::wikidataId).distinct().toList());
            for (ImageRef ref : limited) {
                if (ref.commonsFile() != null) {
                    titleByKey.put(ref.key(), ref.commonsFile());
                } else if (ref.wikidataId() != null && p18.containsKey(ref.wikidataId())) {
                    titleByKey.put(ref.key(), "File:" + p18.get(ref.wikidataId()));
                }
            }
            List<String> titles = titleByKey.values().stream().distinct().toList();
            Map<String, ImageInfo> byTitle = new HashMap<>();
            for (int i = 0; i < titles.size(); i += COMMONS_BATCH) {
                byTitle.putAll(commonsInfo(titles.subList(i, Math.min(titles.size(), i + COMMONS_BATCH))));
            }
            Map<String, ImageInfo> out = new LinkedHashMap<>();
            titleByKey.forEach((key, title) -> {
                ImageInfo info = byTitle.get(title);
                if (info != null) {
                    out.put(key, info);
                }
            });
            return out;
        } catch (RestClientException | IllegalStateException e) {
            log.warn("Wikimedia place images failed: {}", e.getClass().getSimpleName());
            return Map.of();
        }
    }

    // ---------- Wikipedia ----------

    private String searchArticleImage(String lang, String name, double lat, double lng) {
        JsonNode body = get(UriComponentsBuilder.fromUriString("https://" + lang + ".wikipedia.org/w/api.php")
                .queryParam("action", "query")
                .queryParam("format", "json")
                .queryParam("formatversion", "2")
                .queryParam("generator", "search")
                .queryParam("gsrsearch", "{q}")
                .queryParam("gsrlimit", "5")
                .queryParam("prop", "coordinates|pageimages")
                .queryParam("piprop", "name")
                .queryParam("pilicense", "free")
                .queryParam("colimit", "max")
                .encode()
                .buildAndExpand(Map.of("q", name))
                .toUriString());
        return StreamSupport.stream(body.path("query").path("pages").spliterator(), false)
                .sorted(Comparator.comparingInt(p -> p.path("index").asInt(Integer.MAX_VALUE)))
                .filter(p -> p.hasNonNull("pageimage") && isPhoto(p.get("pageimage").asText())
                        && titleMatches(p.path("title").asText(""), name)
                        && near(p.path("coordinates"), lat, lng))
                .map(p -> p.get("pageimage").asText())
                .findFirst()
                .orElse(null);
    }

    /**
     * Bài viết đúng về điểm đến: tiêu đề (bỏ phần phân biệt " (…)" hoặc ", …") trùng tên, không phân biệt dấu.
     * Đo thật 04/11: không có luật này thì "Nha Trang" lấy ảnh bài "Phước Hải" (một phường).
     */
    static boolean titleMatches(String title, String name) {
        String base = title;
        int cut = base.indexOf(" (");
        if (cut > 0) {
            base = base.substring(0, cut);
        }
        cut = base.indexOf(',');
        if (cut > 0) {
            base = base.substring(0, cut);
        }
        String folded = com.aitravelplanner.common.text.TextFold.fold(base);
        return !folded.isEmpty() && folded.equals(com.aitravelplanner.common.text.TextFold.fold(name));
    }

    /**
     * Ảnh đầu bài dạng png/svg thường là bản đồ định vị, cờ, logo (đo thật 04/11: "Nha Trang" trên vi.wikipedia là
     * .png) ⇒ chỉ nhận ảnh chụp jpg/jpeg/webp.
     */
    static boolean isPhoto(String fileName) {
        String f = fileName.toLowerCase(java.util.Locale.ROOT);
        return f.endsWith(".jpg") || f.endsWith(".jpeg") || f.endsWith(".webp");
    }

    private boolean near(JsonNode coordinates, double lat, double lng) {
        for (JsonNode c : coordinates) {
            if (c.hasNonNull("lat") && c.hasNonNull("lon")
                    && GeoDistance.meters(lat, lng, c.get("lat").asDouble(), c.get("lon").asDouble())
                    <= settings.maxDistanceMeters()) {
                return true;
            }
        }
        return false;
    }

    // ---------- Wikidata ----------

    /**
     * Ảnh P18 của nhiều mã Wikidata trong <strong>một</strong> lần gọi mỗi 50 mã ({@code wbgetentities}). Đo thật 04/11:
     * gọi {@code wbgetclaims} từng mã liên tiếp ⇒ 429 Too Many Requests.
     */
    private Map<String, String> wikidataImages(List<String> ids) {
        Map<String, String> out = new HashMap<>();
        for (int i = 0; i < ids.size(); i += COMMONS_BATCH) {
            List<String> batch = ids.subList(i, Math.min(ids.size(), i + COMMONS_BATCH));
            JsonNode body = get(UriComponentsBuilder.fromUriString(WIKIDATA_API)
                    .queryParam("action", "wbgetentities")
                    .queryParam("format", "json")
                    .queryParam("ids", "{ids}")
                    .queryParam("props", "claims")
                    .encode()
                    .buildAndExpand(Map.of("ids", String.join("|", batch)))
                    .toUriString());
            for (String id : batch) {
                JsonNode value = body.path("entities").path(id).path("claims").path("P18").path(0)
                        .path("mainsnak").path("datavalue").path("value");
                if (value.isTextual() && !value.asText().isBlank()) {
                    out.put(id, value.asText());
                }
            }
        }
        return out;
    }

    // ---------- Commons ----------

    /** Thông tin ảnh theo đúng tiêu đề đã gửi (đã tính chuẩn hoá tiêu đề của MediaWiki). */
    private Map<String, ImageInfo> commonsInfo(List<String> titles) {
        if (titles.isEmpty()) {
            return Map.of();
        }
        JsonNode body = get(UriComponentsBuilder.fromUriString(COMMONS_API)
                .queryParam("action", "query")
                .queryParam("format", "json")
                .queryParam("formatversion", "2")
                .queryParam("prop", "imageinfo")
                .queryParam("iiprop", "url|extmetadata")
                .queryParam("iiurlwidth", settings.thumbWidth())
                .queryParam("iiextmetadatafilter", "Artist|LicenseShortName|LicenseUrl")
                .queryParam("titles", "{titles}")
                .encode()
                .buildAndExpand(Map.of("titles", String.join("|", titles)))
                .toUriString());
        Map<String, String> normalized = new HashMap<>();
        for (JsonNode n : body.path("query").path("normalized")) {
            normalized.put(n.path("from").asText(), n.path("to").asText());
        }
        Map<String, ImageInfo> byPageTitle = new HashMap<>();
        for (JsonNode page : body.path("query").path("pages")) {
            JsonNode info = page.path("imageinfo").path(0);
            if (page.path("missing").asBoolean(false) || info.isMissingNode()) {
                continue;
            }
            String url = text(info, "thumburl") != null ? text(info, "thumburl") : text(info, "url");
            if (url == null) {
                continue;
            }
            JsonNode meta = info.path("extmetadata");
            byPageTitle.put(page.path("title").asText(), new ImageInfo(url, text(info, "descriptionurl"),
                    plainText(meta.path("Artist").path("value").asText(null)),
                    plainText(meta.path("LicenseShortName").path("value").asText(null)),
                    text(meta.path("LicenseUrl"), "value")));
        }
        Map<String, ImageInfo> out = new HashMap<>();
        for (String title : titles) {
            ImageInfo info = byPageTitle.get(normalized.getOrDefault(title, title));
            if (info != null) {
                out.put(title, info);
            }
        }
        return out;
    }

    private JsonNode get(String uri) {
        JsonNode body = restClient.get()
                .uri(java.net.URI.create(uri))
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(JsonNode.class);
        if (body == null) {
            throw new IllegalStateException("empty body");
        }
        return body;
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() || v.asText().isBlank() ? null : v.asText().trim();
    }

    /** Thông tin tác giả của Commons là HTML ⇒ chữ thuần, tối đa 500 ký tự. Rỗng ⇒ {@code null}. */
    static String plainText(String html) {
        if (html == null) {
            return null;
        }
        String text = TAGS.matcher(html).replaceAll("")
                .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
        text = SPACES.matcher(text).replaceAll(" ").trim();
        if (text.isEmpty()) {
            return null;
        }
        return text.length() <= 500 ? text : text.substring(0, 500);
    }
}
