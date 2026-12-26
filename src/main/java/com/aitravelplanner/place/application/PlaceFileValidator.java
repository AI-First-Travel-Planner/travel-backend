package com.aitravelplanner.place.application;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.domain.Place.DiningCategory;
import com.aitravelplanner.place.domain.Place.PlaceCategory;
import com.aitravelplanner.place.domain.Place.PlaceType;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Kiểm tệp địa điểm (TASK-020 FR-T020-1, FR-T020-2) và tính độ phủ. Hàm thuần: không đọc CSDL — danh mục mã điểm đến
 * truyền vào. Liệt kê mọi lỗi, không dừng ở lỗi đầu. Thiếu độ phủ không phải lỗi.
 */
public final class PlaceFileValidator {

    /** Nguồn nhập tay: bắt buộc có {@code url} (AC-T020-6). */
    public static final String MANUAL_SOURCE = "nhập tay";

    static final double SAME_NAME_RADIUS_METERS = 50;

    private static final Pattern SOURCE_REF = Pattern.compile("^(osm:(node|way|relation)/[1-9][0-9]*|manual:[a-z0-9]+(-[a-z0-9]+)*)$");
    private static final Pattern HH_MM = Pattern.compile("^([01][0-9]|2[0-3]):[0-5][0-9]$");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    /** Di động, cố định (mã vùng 02x), tổng đài — TASK-108 §6. */
    private static final Pattern PHONE = Pattern.compile("^(\\+84[35789][0-9]{8}|\\+842[0-9]{9}|1[89]00[0-9]{4,6})$");
    private static final int SOURCE_REF_MAX = 64;
    private static final int NAME_MAX = 255;
    private static final int SOURCE_NAME_MAX = 64;
    private static final int URL_MAX = 1024;
    private static final int ADDRESS_MAX = 255;
    private static final int INTRODUCTION_MAX = 1000;

    private PlaceFileValidator() {
    }

    /** Một lỗi: {@code sourceRef} {@code null} khi lỗi ở cấp tệp. */
    public record Issue(String sourceRef, String field, String reason) {
        @Override
        public String toString() {
            return (sourceRef == null ? "(tệp)" : sourceRef) + " · " + field + " · " + reason;
        }
    }

    /** Độ phủ của tệp (AC-BE-44.3, 44.4). Phần trăm tính trên số địa điểm thuộc nhóm tương ứng. */
    public record Coverage(int attractions, int lodgings, int dinings, int withOpeningHours, int attractionsWithDuration,
                           int withPrice, int withRating, int taggable, int tagged, List<String> untaggedNames,
                           int overnightPeriods) {

        public int total() {
            return attractions + lodgings + dinings;
        }

        public double openingHoursPct() {
            return pct(withOpeningHours, total());
        }

        public double durationPct() {
            return pct(attractionsWithDuration, attractions);
        }

        public double pricePct() {
            return pct(withPrice, total());
        }

        public double ratingPct() {
            return pct(withRating, total());
        }

        public double taggedPct() {
            return pct(tagged, taggable);
        }

        private static double pct(int part, int whole) {
            return whole == 0 ? 0 : Math.round(part * 1000.0 / whole) / 10.0;
        }

        public List<String> lines() {
            List<String> out = new ArrayList<>();
            out.add("Địa điểm: " + total() + " (tham quan " + attractions + ", lưu trú " + lodgings + ", ăn uống "
                    + dinings + ")");
            out.add("Có giờ mở cửa: " + openingHoursPct() + "% (" + withOpeningHours + "/" + total() + ")");
            out.add("Tham quan có thời lượng: " + durationPct() + "% (" + attractionsWithDuration + "/" + attractions
                    + ")");
            out.add("Có giá: " + pricePct() + "% (" + withPrice + "/" + total() + ")");
            out.add("Có đánh giá: " + ratingPct() + "% (" + withRating + "/" + total() + ")");
            out.add("Tham quan, ăn uống có nhãn: " + taggedPct() + "% (" + tagged + "/" + taggable + ")");
            out.add("Ca qua đêm: " + overnightPeriods);
            if (!untaggedNames.isEmpty()) {
                out.add("Thiếu nhãn (" + untaggedNames.size() + "): " + String.join(", ", untaggedNames));
            }
            return out;
        }
    }

    public record Result(List<Issue> errors, Coverage coverage) {
        public boolean ok() {
            return errors.isEmpty();
        }
    }

    public static Result validate(PlaceFile file, Set<String> destinationCodes) {
        List<Issue> errors = new ArrayList<>();
        checkFile(file, destinationCodes, errors);
        List<PlaceFile.Entry> places = file.places() == null ? List.of() : file.places();

        Set<String> seenRefs = new HashSet<>();
        for (int i = 0; i < places.size(); i++) {
            PlaceFile.Entry e = places.get(i);
            if (e == null) {
                errors.add(new Issue(null, "places[" + i + "]", "phần tử rỗng"));
                continue;
            }
            String ref = refOf(e, i);
            if (e.sourceRef() != null && !seenRefs.add(e.sourceRef())) {
                errors.add(new Issue(ref, "sourceRef", "trùng trong tệp"));
            }
            checkEntry(e, ref, file.bounds(), errors);
        }
        checkSameNameNearby(places, errors);
        return new Result(List.copyOf(errors), coverage(places));
    }

    private static void checkFile(PlaceFile file, Set<String> codes, List<Issue> errors) {
        if (blank(file.destination())) {
            errors.add(new Issue(null, "destination", "bắt buộc"));
        } else if (!codes.contains(file.destination())) {
            errors.add(new Issue(null, "destination", "không có trong bảng destination: " + file.destination()));
        }
        PlaceFile.Bounds b = file.bounds();
        if (b == null) {
            errors.add(new Issue(null, "bounds", "bắt buộc"));
        } else if (b.minLat() == null || b.minLng() == null || b.maxLat() == null || b.maxLng() == null) {
            errors.add(new Issue(null, "bounds", "thiếu minLat, minLng, maxLat hoặc maxLng"));
        } else if (b.minLat().compareTo(b.maxLat()) >= 0 || b.minLng().compareTo(b.maxLng()) >= 0) {
            errors.add(new Issue(null, "bounds", "min phải nhỏ hơn max"));
        } else if (!validLatLng(b.minLat(), b.minLng()) || !validLatLng(b.maxLat(), b.maxLng())) {
            errors.add(new Issue(null, "bounds", "ngoài phạm vi vĩ độ, kinh độ"));
        }
        if (file.places() == null || file.places().isEmpty()) {
            errors.add(new Issue(null, "places", "cần ít nhất một địa điểm"));
        }
    }

    private static String refOf(PlaceFile.Entry e, int index) {
        return blank(e.sourceRef()) ? "places[" + index + "]" : e.sourceRef();
    }

    private static void checkEntry(PlaceFile.Entry e, String ref, PlaceFile.Bounds bounds, List<Issue> errors) {
        if (blank(e.sourceRef())) {
            errors.add(new Issue(ref, "sourceRef", "bắt buộc"));
        } else if (e.sourceRef().length() > SOURCE_REF_MAX || !SOURCE_REF.matcher(e.sourceRef()).matches()) {
            errors.add(new Issue(ref, "sourceRef", "phải là osm:node|way|relation/<số> hoặc manual:<slug>, tối đa 64 ký tự"));
        }

        Optional<PlaceType> type = e.type() == null ? Optional.empty() : PlaceType.parse(e.type());
        if (type.isEmpty()) {
            errors.add(new Issue(ref, "type", "phải là attraction, lodging hoặc dining"));
        }

        if (blank(e.name())) {
            errors.add(new Issue(ref, "name", "bắt buộc"));
        } else if (e.name().length() > NAME_MAX) {
            errors.add(new Issue(ref, "name", "tối đa 255 ký tự"));
        }

        if (e.coordinates() != null) {
            BigDecimal lat = e.coordinates().lat();
            BigDecimal lng = e.coordinates().lng();
            if (lat == null || lng == null) {
                errors.add(new Issue(ref, "coordinates", "thiếu lat hoặc lng"));
            } else if (!validLatLng(lat, lng)) {
                errors.add(new Issue(ref, "coordinates", "ngoài phạm vi vĩ độ, kinh độ"));
            } else if (validBounds(bounds) && !inside(bounds, lat, lng)) {
                errors.add(new Issue(ref, "coordinates", "nằm ngoài bounds"));
            }
        }

        if (e.interestTags() == null) {
            errors.add(new Issue(ref, "interestTags", "bắt buộc (có thể rỗng)"));
        } else {
            Set<String> seen = new HashSet<>();
            for (String tag : e.interestTags()) {
                if (tag == null || Interest.parse(tag).isEmpty()) {
                    errors.add(new Issue(ref, "interestTags", "giá trị lạ: " + tag));
                } else if (!seen.add(tag)) {
                    errors.add(new Issue(ref, "interestTags", "trùng: " + tag));
                }
            }
        }

        if (e.dishes() != null) {
            if (type.isPresent() && type.get() != PlaceType.DINING) {
                errors.add(new Issue(ref, "dishes", "chỉ dành cho dining"));
            }
            if (e.dishes().stream().anyMatch(PlaceFileValidator::blank)) {
                errors.add(new Issue(ref, "dishes", "món trống"));
            }
        }

        checkSource(e.source(), ref, "source", false, errors);
        if (e.openingHours() != null) {
            checkOpeningHours(e.openingHours(), ref, errors);
        }
        if (e.visitDuration() != null) {
            if (type.isPresent() && type.get() != PlaceType.ATTRACTION) {
                errors.add(new Issue(ref, "visitDuration", "chỉ dành cho attraction"));
            }
            Integer minutes = e.visitDuration().minutes();
            if (minutes == null || minutes < 1 || minutes > 1440) {
                errors.add(new Issue(ref, "visitDuration.minutes", "số nguyên 1–1440"));
            }
            checkSource(e.visitDuration().source(), ref, "visitDuration.source", true, errors);
        }
        if (e.price() != null) {
            Long amount = e.price().amountVnd();
            if (amount == null || amount < 0) {
                errors.add(new Issue(ref, "price.amountVnd", "số nguyên ≥ 0"));
            }
            checkSource(e.price().source(), ref, "price.source", true, errors);
        }
        if (e.providerUrl() != null) {
            checkUrl(e.providerUrl(), ref, "providerUrl", errors);
        }
        checkDetail(e, type, ref, errors);
    }

    /** Địa chỉ, loại nơi, bài giới thiệu, loại quán ăn, số điện thoại (AC-BE-44.8, 44.9) — đều không bắt buộc. */
    private static void checkDetail(PlaceFile.Entry e, Optional<PlaceType> type, String ref, List<Issue> errors) {
        if (e.address() != null) {
            if (blank(e.address())) {
                errors.add(new Issue(ref, "address", "trống — chưa có thì bỏ trường này"));
            } else if (e.address().trim().length() > ADDRESS_MAX) {
                errors.add(new Issue(ref, "address", "tối đa 255 ký tự"));
            }
        }
        if (e.category() != null) {
            if (PlaceCategory.parse(e.category()).isEmpty()) {
                errors.add(new Issue(ref, "category", "giá trị lạ: " + e.category()));
            } else if (type.isPresent() && type.get() != PlaceType.ATTRACTION) {
                errors.add(new Issue(ref, "category", "chỉ dành cho attraction"));
            }
        }
        if (e.diningCategory() != null) {
            if (DiningCategory.parse(e.diningCategory()).isEmpty()) {
                errors.add(new Issue(ref, "diningCategory", "giá trị lạ: " + e.diningCategory()));
            } else if (type.isPresent() && type.get() != PlaceType.DINING) {
                errors.add(new Issue(ref, "diningCategory", "chỉ dành cho dining"));
            }
        }
        if (e.phone() != null && !PHONE.matcher(e.phone()).matches()) {
            errors.add(new Issue(ref, "phone", "phải dạng +84… hoặc 1800…, 1900…, không có dấu cách"));
        }
        if (e.introduction() != null) {
            String text = e.introduction().text();
            if (blank(text)) {
                errors.add(new Issue(ref, "introduction.text", "bắt buộc"));
            } else if (text.trim().length() > INTRODUCTION_MAX) {
                errors.add(new Issue(ref, "introduction.text", "tối đa 1000 ký tự"));
            }
            if (blank(e.introduction().sourceUrl())) {
                errors.add(new Issue(ref, "introduction.sourceUrl", "bắt buộc"));
            } else {
                checkUrl(e.introduction().sourceUrl(), ref, "introduction.sourceUrl", errors);
            }
        }
    }

    /** {@code valueSource}: nguồn của giờ, giá, thời lượng — {@code nhập tay} bắt buộc có {@code url} (AC-T020-6). */
    private static void checkSource(PlaceFile.Source s, String ref, String field, boolean valueSource,
                                    List<Issue> errors) {
        if (s == null) {
            errors.add(new Issue(ref, field, "thiếu nguồn"));
            return;
        }
        if (blank(s.name())) {
            errors.add(new Issue(ref, field + ".name", "bắt buộc"));
        } else if (s.name().length() > SOURCE_NAME_MAX) {
            errors.add(new Issue(ref, field + ".name", "tối đa 64 ký tự"));
        } else if (valueSource && MANUAL_SOURCE.equals(s.name()) && blank(s.url())) {
            errors.add(new Issue(ref, field + ".url", "nguồn nhập tay phải có url"));
        }
        if (s.updatedAt() != null && parseInstant(s.updatedAt()).isEmpty()) {
            errors.add(new Issue(ref, field + ".updatedAt", "phải là thời điểm ISO UTC"));
        }
        if (s.verifiedAt() != null && parseInstant(s.verifiedAt()).isEmpty()) {
            errors.add(new Issue(ref, field + ".verifiedAt", "phải là thời điểm ISO UTC"));
        }
    }

    private static void checkOpeningHours(PlaceFile.OpeningHours oh, String ref, List<Issue> errors) {
        checkSource(oh.source(), ref, "openingHours.source", true, errors);
        if (oh.closedDates() != null) {
            Set<String> seen = new HashSet<>();
            for (String d : oh.closedDates()) {
                if (d == null || parseDate(d).isEmpty()) {
                    errors.add(new Issue(ref, "openingHours.closedDates", "ngày không hợp lệ: " + d));
                } else if (!seen.add(d)) {
                    errors.add(new Issue(ref, "openingHours.closedDates", "trùng: " + d));
                }
            }
        }
        if (oh.weekly() == null || oh.weekly().size() != 7) {
            errors.add(new Issue(ref, "openingHours.weekly", "phải đủ 7 ngày, mỗi ngày một dòng"));
            if (oh.weekly() == null) {
                return;
            }
        }
        Set<Integer> days = new HashSet<>();
        for (PlaceFile.Day day : oh.weekly()) {
            if (day == null || day.dayOfWeek() == null || day.dayOfWeek() < 1 || day.dayOfWeek() > 7) {
                errors.add(new Issue(ref, "openingHours.weekly", "dayOfWeek phải từ 1 đến 7"));
                continue;
            }
            String field = "openingHours.weekly[" + day.dayOfWeek() + "]";
            if (!days.add(day.dayOfWeek())) {
                errors.add(new Issue(ref, field, "trùng ngày"));
            }
            if (day.isClosed() == null) {
                errors.add(new Issue(ref, field + ".isClosed", "bắt buộc"));
                continue;
            }
            List<PlaceFile.Period> periods = day.periods() == null ? List.of() : day.periods();
            if (day.isClosed()) {
                if (!periods.isEmpty()) {
                    errors.add(new Issue(ref, field + ".periods", "ngày đóng cửa thì periods rỗng"));
                }
                continue;
            }
            if (periods.isEmpty()) {
                errors.add(new Issue(ref, field + ".periods", "ngày mở cửa cần ít nhất một ca"));
                continue;
            }
            checkPeriods(periods, ref, field, errors);
        }
    }

    private static void checkPeriods(List<PlaceFile.Period> periods, String ref, String field, List<Issue> errors) {
        List<int[]> ranges = new ArrayList<>();
        for (PlaceFile.Period p : periods) {
            if (p == null || !validTime(p.open()) || !validTime(p.close())) {
                errors.add(new Issue(ref, field + ".periods", "giờ phải dạng HH:mm"));
                continue;
            }
            int open = minutes(p.open());
            int close = minutes(p.close());
            if (open == close) {
                errors.add(new Issue(ref, field + ".periods", "open trùng close: " + p.open()));
                continue;
            }
            // close < open ⇒ ca qua đêm, kéo sang ngày sau
            ranges.add(new int[] {open, close < open ? close + 1440 : close});
        }
        ranges.sort((a, b) -> Integer.compare(a[0], b[0]));
        for (int i = 1; i < ranges.size(); i++) {
            if (ranges.get(i)[0] < ranges.get(i - 1)[1]) {
                errors.add(new Issue(ref, field + ".periods", "các ca chồng nhau"));
                break;
            }
        }
    }

    private static void checkUrl(String url, String ref, String field, List<Issue> errors) {
        if (url.length() > URL_MAX) {
            errors.add(new Issue(ref, field, "tối đa 1024 ký tự"));
            return;
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException ex) {
            errors.add(new Issue(ref, field, "URL không hợp lệ"));
            return;
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || blank(uri.getHost())) {
            errors.add(new Issue(ref, field, "phải là https"));
        }
        String query = uri.getRawQuery();
        if (query != null) {
            for (String pair : query.split("&")) {
                String key = pair.split("=", 2)[0].toLowerCase(Locale.ROOT);
                if (key.startsWith("utm_") || key.startsWith("aff")) {
                    errors.add(new Issue(ref, field, "có tham số theo dõi: " + key));
                    break;
                }
            }
        }
    }

    /** Cùng tên (không phân biệt hoa thường, khoảng trắng hai đầu) trong bán kính 50 m ⇒ lỗi ở cả hai. */
    private static void checkSameNameNearby(List<PlaceFile.Entry> places, List<Issue> errors) {
        Map<String, List<Integer>> byName = new HashMap<>();
        for (int i = 0; i < places.size(); i++) {
            PlaceFile.Entry e = places.get(i);
            if (e == null || blank(e.name()) || e.coordinates() == null || e.coordinates().lat() == null
                    || e.coordinates().lng() == null) {
                continue;
            }
            byName.computeIfAbsent(e.name().trim().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(i);
        }
        for (List<Integer> group : byName.values()) {
            for (int a = 0; a < group.size(); a++) {
                for (int b = a + 1; b < group.size(); b++) {
                    PlaceFile.Entry x = places.get(group.get(a));
                    PlaceFile.Entry y = places.get(group.get(b));
                    if (distanceMeters(x.coordinates(), y.coordinates()) <= SAME_NAME_RADIUS_METERS) {
                        errors.add(new Issue(refOf(y, group.get(b)), "name",
                                "trùng tên với " + refOf(x, group.get(a)) + " trong 50 m"));
                    }
                }
            }
        }
    }

    static double distanceMeters(PlaceFile.Coordinates a, PlaceFile.Coordinates b) {
        double lat1 = Math.toRadians(a.lat().doubleValue());
        double lat2 = Math.toRadians(b.lat().doubleValue());
        double dLat = lat2 - lat1;
        double dLng = Math.toRadians(b.lng().doubleValue() - a.lng().doubleValue());
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * 6_371_000 * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    private static Coverage coverage(List<PlaceFile.Entry> places) {
        int attractions = 0;
        int lodgings = 0;
        int dinings = 0;
        int withHours = 0;
        int withDuration = 0;
        int withPrice = 0;
        int taggable = 0;
        int tagged = 0;
        int overnight = 0;
        List<String> untagged = new ArrayList<>();
        for (PlaceFile.Entry e : places) {
            if (e == null) {
                continue;
            }
            Optional<PlaceType> type = e.type() == null ? Optional.empty() : PlaceType.parse(e.type());
            if (type.isEmpty()) {
                continue;
            }
            switch (type.get()) {
                case ATTRACTION -> attractions++;
                case LODGING -> lodgings++;
                case DINING -> dinings++;
            }
            if (e.openingHours() != null) {
                withHours++;
                overnight += overnightCount(e.openingHours());
            }
            if (type.get() == PlaceType.ATTRACTION && e.visitDuration() != null) {
                withDuration++;
            }
            if (e.price() != null) {
                withPrice++;
            }
            if (type.get() != PlaceType.LODGING) {
                taggable++;
                if (e.interestTags() != null && !e.interestTags().isEmpty()) {
                    tagged++;
                } else {
                    untagged.add(e.name());
                }
            }
        }
        // Tệp chưa có trường đánh giá (ADR-E04: để NULL) ⇒ luôn 0.
        return new Coverage(attractions, lodgings, dinings, withHours, withDuration, withPrice, 0, taggable, tagged,
                List.copyOf(untagged), overnight);
    }

    private static int overnightCount(PlaceFile.OpeningHours oh) {
        if (oh.weekly() == null) {
            return 0;
        }
        int n = 0;
        for (PlaceFile.Day d : oh.weekly()) {
            if (d == null || d.periods() == null) {
                continue;
            }
            for (PlaceFile.Period p : d.periods()) {
                if (p != null && validTime(p.open()) && validTime(p.close()) && minutes(p.close()) < minutes(p.open())) {
                    n++;
                }
            }
        }
        return n;
    }

    static boolean validTime(String s) {
        return s != null && HH_MM.matcher(s).matches();
    }

    static LocalTime time(String s) {
        return LocalTime.parse(s, TIME);
    }

    private static int minutes(String hhmm) {
        LocalTime t = time(hhmm);
        return t.getHour() * 60 + t.getMinute();
    }

    static Optional<Instant> parseInstant(String s) {
        try {
            return Optional.of(Instant.parse(s));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    static Optional<LocalDate> parseDate(String s) {
        try {
            return Optional.of(LocalDate.parse(s));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    private static boolean validLatLng(BigDecimal lat, BigDecimal lng) {
        return lat.abs().compareTo(BigDecimal.valueOf(90)) <= 0 && lng.abs().compareTo(BigDecimal.valueOf(180)) <= 0;
    }

    private static boolean validBounds(PlaceFile.Bounds b) {
        return b != null && b.minLat() != null && b.minLng() != null && b.maxLat() != null && b.maxLng() != null;
    }

    private static boolean inside(PlaceFile.Bounds b, BigDecimal lat, BigDecimal lng) {
        return lat.compareTo(b.minLat()) >= 0 && lat.compareTo(b.maxLat()) <= 0
                && lng.compareTo(b.minLng()) >= 0 && lng.compareTo(b.maxLng()) <= 0;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
