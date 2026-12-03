package com.aitravelplanner.integrations.placedata;

import com.aitravelplanner.common.text.TextFold;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * OpenStreetMap ↔ địa điểm của hệ thống — hàm thuần: dựng câu truy vấn Overpass, map tag ⇒ type/category, chọn bớt.
 * Không có trong OSM (rating, giá, thời lượng tham quan, giờ mở cửa phức tạp) ⇒ {@code null}.
 * Dữ liệu © OpenStreetMap contributors, giấy phép ODbL — {@code providerUrl} trỏ về đối tượng gốc để ghi nguồn.
 */
public final class OsmPlaceMapper {

    private OsmPlaceMapper() {
    }

    /** Một phần tử Overpass ({@code out center}): node có lat/lon; way/relation dùng tâm. */
    public record OsmElement(String type, long id, Double lat, Double lon, Map<String, String> tags) {
    }

    private record Kind(String type, String category) {
    }

    static final String SIGHT_TOURISM = "museum|gallery|attraction|viewpoint|artwork|zoo|theme_park|aquarium";
    static final String FOOD_AMENITY = "restaurant|cafe|fast_food|food_court|bar|pub|nightclub";

    /**
     * Truy vấn trong khung bao quanh tâm ± {@code radiusMeters} ({@code [bbox:]} toàn cục). Không dùng
     * {@code around:} — đo thật 04/11 trên overpass-api.de quanh Đà Lạt 8 km: {@code around} hết giờ sau 44 s,
     * {@code bbox} trả 398 phần tử trong 41 s.
     */
    public static String buildQuery(double lat, double lng, int radiusMeters, int timeoutSeconds, int fetchLimit) {
        double dLat = radiusMeters / METERS_PER_DEGREE;
        double dLng = radiusMeters / (METERS_PER_DEGREE * Math.max(0.01, Math.cos(Math.toRadians(lat))));
        String bbox = String.format(Locale.ROOT, "%.6f,%.6f,%.6f,%.6f",
                Math.max(-90, lat - dLat), Math.max(-180, lng - dLng),
                Math.min(90, lat + dLat), Math.min(180, lng + dLng));
        String out = "out center " + fetchLimit + ";";
        return "[out:json][timeout:" + timeoutSeconds + "][bbox:" + bbox + "];"
                + "("
                + "nwr[\"tourism\"~\"^(" + SIGHT_TOURISM + ")$\"][\"name\"];"
                + "nwr[\"historic\"~\"^(monument|memorial|castle|ruins|archaeological_site|fort|tomb)$\"][\"name\"];"
                + "nwr[\"leisure\"~\"^(park|garden|nature_reserve|water_park|spa)$\"][\"name\"];"
                + "nwr[\"natural\"~\"^(waterfall|peak|beach|hot_spring)$\"][\"name\"];"
                + "nwr[\"natural\"=\"water\"][\"water\"=\"lake\"][\"name\"][\"wikidata\"];"
                + "nwr[\"amenity\"=\"place_of_worship\"][\"name\"][\"wikidata\"];"
                + "nwr[\"amenity\"=\"marketplace\"][\"name\"];"
                + "nwr[\"shop\"=\"mall\"][\"name\"];"
                + ");" + out
                + "("
                + "nwr[\"amenity\"~\"^(" + FOOD_AMENITY + ")$\"][\"name\"];"
                + ");" + out;
    }

    private static final double METERS_PER_DEGREE = 111_320.0;

    public static Optional<ExternalPlace> map(OsmElement e) {
        Map<String, String> tags = e.tags() == null ? Map.of() : e.tags();
        String name = firstNonBlank(tags.get("name:vi"), tags.get("name"));
        Kind kind = kindOf(tags);
        if (name == null || kind == null || e.lat() == null || e.lon() == null) {
            return Optional.empty();
        }
        // Tên không có chữ (vd toạ độ) ⇒ dữ liệu rác. Tượng/tranh nhỏ chỉ giữ khi nổi bật (có wikidata/wikipedia):
        // dữ liệu thật quanh Đà Lạt 04/11 có 21/60 điểm tham quan là artwork vô danh
        if (!HAS_LETTER.matcher(name).find()
                || ("artwork".equals(kind.category())
                    && !tags.containsKey("wikidata") && !tags.containsKey("wikipedia"))) {
            return Optional.empty();
        }
        String[] hours = simpleOpeningHours(tags.get("opening_hours"));
        boolean free = "no".equalsIgnoreCase(tags.get("fee"));
        String ref = e.type() + "/" + e.id();
        return Optional.of(new ExternalPlace(ref, truncate(name, 255), kind.type(), kind.category(), address(tags),
                scale(e.lat()), scale(e.lon()),
                hours == null ? null : hours[0], hours == null ? null : hours[1],
                free ? 0L : null, free ? "osm:fee=no" : null,
                "https://www.openstreetmap.org/" + ref, notability(tags),
                matchOrNull(WIKIDATA_ID, tags.get("wikidata")),
                matchOrNull(COMMONS_FILE, tags.get("wikimedia_commons"))));
    }

    /**
     * Chỉ dạng "mỗi ngày một khoảng": {@code HH:mm-HH:mm}, {@code Mo-Su HH:mm-HH:mm}, {@code 24/7}.
     * Dạng khác (theo thứ, nhiều khoảng, qua nửa đêm) ⇒ {@code null} — bộ kiểm giờ coi là chưa biết.
     */
    public static String[] simpleOpeningHours(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        if (v.equals("24/7")) {
            return new String[] {"00:00", "23:59"};
        }
        Matcher m = SIMPLE_HOURS.matcher(v);
        if (!m.matches()) {
            return null;
        }
        String opens = hhmm(m.group(1));
        String closes = m.group(2).equals("24:00") ? "23:59" : hhmm(m.group(2));
        if (opens == null || closes == null || !LocalTime.parse(closes).isAfter(LocalTime.parse(opens))) {
            return null;
        }
        return new String[] {opens, closes};
    }

    /**
     * Bỏ trùng (cùng {@code sourceRef}, hoặc cùng tên sau khi bỏ dấu — giữ cái nổi bật hơn), rồi cắt riêng nhóm tham
     * quan và nhóm ăn uống ({@code RESTAURANT}) theo độ nổi bật giảm dần.
     */
    public static List<ExternalPlace> select(List<ExternalPlace> places, int maxSights, int maxFood) {
        Map<String, ExternalPlace> byRef = new LinkedHashMap<>();
        for (ExternalPlace p : places) {
            byRef.putIfAbsent(p.sourceRef(), p);
        }
        Map<String, ExternalPlace> byName = new LinkedHashMap<>();
        for (ExternalPlace p : byRef.values()) {
            byName.merge(TextFold.fold(p.name()), p, (a, b) -> b.notability() > a.notability() ? b : a);
        }
        Comparator<ExternalPlace> order = Comparator.comparingInt(ExternalPlace::notability).reversed()
                .thenComparing(p -> TextFold.fold(p.name()))
                .thenComparing(ExternalPlace::sourceRef);
        List<ExternalPlace> sights = byName.values().stream().filter(p -> !FOOD_TYPE.equals(p.type()))
                .sorted(order).limit(maxSights).toList();
        List<ExternalPlace> food = byName.values().stream().filter(p -> FOOD_TYPE.equals(p.type()))
                .sorted(order).limit(maxFood).toList();
        return Stream.concat(sights.stream(), food.stream()).toList();
    }

    // ---------- tag ⇒ loại ----------

    private static final String FOOD_TYPE = "RESTAURANT";
    private static final Pattern HAS_LETTER = Pattern.compile("\\p{L}");
    private static final Pattern WIKIDATA_ID = Pattern.compile("^Q\\d+$");
    private static final Pattern COMMONS_FILE = Pattern.compile("^File:.+");
    private static final Pattern SIMPLE_HOURS =
            Pattern.compile("^(?:Mo-Su\\s+)?(\\d{1,2}:\\d{2})\\s*-\\s*(\\d{1,2}:\\d{2})$");

    private static final Map<String, Kind> TOURISM = Map.of(
            "museum", new Kind("ATTRACTION", "museum"),
            "gallery", new Kind("ATTRACTION", "gallery"),
            "viewpoint", new Kind("ATTRACTION", "viewpoint"),
            "artwork", new Kind("ATTRACTION", "artwork"),
            "zoo", new Kind("ACTIVITY", "zoo"),
            "theme_park", new Kind("ACTIVITY", "theme_park"),
            "aquarium", new Kind("ACTIVITY", "aquarium"));
    private static final Map<String, Kind> NATURAL = Map.of(
            "waterfall", new Kind("ATTRACTION", "waterfall"),
            "peak", new Kind("ACTIVITY", "peak"),
            "beach", new Kind("ATTRACTION", "beach"),
            "hot_spring", new Kind("ATTRACTION", "hot_spring"));
    private static final Set<String> HISTORIC = Set.of("monument", "memorial", "castle", "ruins",
            "archaeological_site", "fort", "tomb");
    private static final Map<String, Kind> LEISURE = Map.of(
            "park", new Kind("ATTRACTION", "park"),
            "garden", new Kind("ATTRACTION", "garden"),
            "nature_reserve", new Kind("ATTRACTION", "nature_reserve"),
            "water_park", new Kind("ACTIVITY", "water_park"),
            "spa", new Kind("ACTIVITY", "spa"));
    private static final Map<String, Kind> AMENITY = Map.of(
            "restaurant", new Kind(FOOD_TYPE, "restaurant"),
            "fast_food", new Kind(FOOD_TYPE, "fast_food"),
            "food_court", new Kind(FOOD_TYPE, "food_court"),
            "cafe", new Kind(FOOD_TYPE, "cafe"),
            "bar", new Kind(FOOD_TYPE, "bar"),
            "pub", new Kind(FOOD_TYPE, "pub"),
            "nightclub", new Kind("ACTIVITY", "nightclub"),
            "marketplace", new Kind("ATTRACTION", "marketplace"),
            "place_of_worship", new Kind("ATTRACTION", "place_of_worship"));

    /** Thứ tự ưu tiên: tag cụ thể trước, {@code tourism=attraction} (chung chung) sau cùng. */
    private static Kind kindOf(Map<String, String> tags) {
        Kind k = lookup(TOURISM, tags.get("tourism"));
        if (k != null) {
            return k;
        }
        k = lookup(NATURAL, tags.get("natural"));
        if (k != null) {
            return k;
        }
        if ("water".equals(tags.get("natural")) && "lake".equals(tags.get("water"))) {
            return new Kind("ATTRACTION", "lake");
        }
        String historic = tags.get("historic");
        if (historic != null && HISTORIC.contains(historic)) {
            return new Kind("ATTRACTION", historic.equals("monument") || historic.equals("memorial")
                    ? historic : "historic");
        }
        k = lookup(LEISURE, tags.get("leisure"));
        if (k != null) {
            return k;
        }
        k = lookup(AMENITY, tags.get("amenity"));
        if (k != null) {
            return k;
        }
        if ("mall".equals(tags.get("shop"))) {
            return new Kind("ATTRACTION", "mall");
        }
        if ("attraction".equals(tags.get("tourism"))) {
            return new Kind("ATTRACTION", "attraction");
        }
        return null;
    }

    private static String matchOrNull(Pattern pattern, String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        return pattern.matcher(v).matches() ? v : null;
    }

    /** {@code Map.of(...).get(null)} ném NPE ⇒ tag vắng mặt trả {@code null}. */
    private static Kind lookup(Map<String, Kind> table, String value) {
        return value == null ? null : table.get(value);
    }

    private static int notability(Map<String, String> tags) {
        int score = 0;
        if (tags.containsKey("wikidata")) {
            score += 3;
        }
        if (tags.containsKey("wikipedia")) {
            score += 2;
        }
        if (tags.containsKey("tourism")) {
            score += 1;
        }
        if (tags.containsKey("opening_hours")) {
            score += 1;
        }
        if (tags.containsKey("website") || tags.containsKey("contact:website")) {
            score += 1;
        }
        return score;
    }

    private static String address(Map<String, String> tags) {
        String full = firstNonBlank(tags.get("addr:full"));
        if (full != null) {
            return full;
        }
        List<String> parts = new ArrayList<>();
        String street = Stream.of(tags.get("addr:housenumber"), tags.get("addr:street"))
                .filter(s -> s != null && !s.isBlank()).map(String::trim).reduce((a, b) -> a + " " + b).orElse(null);
        if (street != null) {
            parts.add(street);
        }
        String city = firstNonBlank(tags.get("addr:district"), tags.get("addr:city"));
        if (city != null) {
            parts.add(city);
        }
        return parts.isEmpty() ? null : String.join(", ", parts);
    }

    private static String hhmm(String value) {
        String[] p = value.split(":");
        int h = Integer.parseInt(p[0]);
        int m = Integer.parseInt(p[1]);
        if (h > 23 || m > 59) {
            return null;
        }
        return String.format(Locale.ROOT, "%02d:%02d", h, m);
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return null;
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static BigDecimal scale(double v) {
        return BigDecimal.valueOf(v).setScale(6, RoundingMode.HALF_UP);
    }
}
