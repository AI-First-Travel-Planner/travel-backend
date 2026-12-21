package com.aitravelplanner.assistant.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Chọn địa điểm liên quan để gửi AI (TASK-074 FR-T074-2) — hàm thuần, theo chữ trong câu và đánh giá, không dùng vector.
 */
public final class PlaceRetrieval {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NOT_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");
    /** Tên gọi khác của điểm đến; khoá là tên đã bỏ dấu, ký tự lạ thành dấu cách. */
    private static final Map<String, List<String>> ALIASES = Map.of(
            "tp hcm", List.of("hcm", "sai gon", "ho chi minh"));
    private static final List<String> EATING = List.of("ăn", "quán", "món", "nhà hàng", "cà phê", "cafe", "hải sản",
            "đồ uống", "bữa");
    private static final List<String> STAYING = List.of("khách sạn", "chỗ ở", "lưu trú", "homestay", "resort");
    private static final List<String> CHEAPER = List.of("rẻ hơn", "tiết kiệm hơn", "đỡ tốn hơn", "giá thấp hơn",
            "bớt tiền");
    private static final Map<Interest, List<String>> INTERESTS = Map.of(
            Interest.BEACH, List.of("biển"),
            Interest.NATURE, List.of("thiên nhiên", "núi", "thác", "rừng", "suối"),
            Interest.CULTURE_HISTORY, List.of("văn hóa", "văn hoá", "lịch sử", "bảo tàng", "chùa", "di tích"),
            Interest.SHOPPING, List.of("mua sắm", "chợ đêm", "đi chợ", "mua quà"),
            Interest.ENTERTAINMENT, List.of("giải trí", "vui chơi", "trẻ em"),
            Interest.PHOTOGRAPHY, List.of("chụp ảnh", "check in", "sống ảo"),
            Interest.RELAXATION, List.of("thư giãn", "nghỉ dưỡng", "spa"));

    private PlaceRetrieval() {
    }

    public record DestinationPlaces(String name, List<Place> places) {
    }

    /**
     * Nơi trong {@code shown} đứng đầu, rồi điểm đến có tên trong câu, rồi lấy đều các điểm đến còn lại tới
     * {@code limit}. Không điểm đến nào bị bỏ hẳn: người dùng có thể đang nói về ngày ở nơi khác.
     *
     * @param question câu đang hỏi
     * @param earlier  câu trước của người dùng, cũ trước; chỉ dùng tên điểm đến ở đây khi câu đang hỏi không nêu
     * @param shown    nơi vừa hiện trong cuộc trò chuyện
     */
    public static List<Place> select(String question, List<String> earlier, List<DestinationPlaces> destinations,
                                     Collection<UUID> shown, int limit) {
        List<String> newestFirst = new ArrayList<>();
        newestFirst.add(question);
        earlier.forEach(m -> newestFirst.add(1, m));
        Set<String> latest = latestNamed(newestFirst, destinations.stream().map(DestinationPlaces::name).toList());
        List<DestinationPlaces> named = destinations.stream().filter(d -> latest.contains(d.name())).toList();
        List<Text> texts = newestFirst.stream().map(m -> Text.of(m, destinations)).toList();

        Set<UUID> first = Set.copyOf(shown);
        List<Place> out = new ArrayList<>(destinations.stream().flatMap(d -> d.places().stream())
                .filter(p -> first.contains(p.id())).limit(limit).toList());
        fill(out, named, texts, limit);
        fill(out, destinations.stream().filter(d -> !named.contains(d)).toList(), texts, limit);
        return List.copyOf(out);
    }

    /** Điểm đến có tên trong tin gần nhất có nhắc tới điểm đến nào đó; không tin nào nhắc ⇒ rỗng. */
    public static Set<String> latestNamed(List<String> newestFirst, List<String> destinations) {
        return newestFirst.stream()
                .map(m -> destinations.stream().filter(d -> names(m, d)).collect(Collectors.toSet()))
                .filter(found -> !found.isEmpty()).findFirst().orElse(Set.of());
    }

    /** Người dùng đòi nơi rẻ hơn nơi đang chọn. */
    public static boolean asksCheaper(String question) {
        String text = plain(question);
        return CHEAPER.stream().anyMatch(w -> text.contains(plain(w)));
    }

    /** Thêm lần lượt mỗi điểm đến một nơi, theo hạng, bỏ nơi đã có. */
    private static void fill(List<Place> out, List<DestinationPlaces> destinations, List<Text> texts, int limit) {
        Set<UUID> have = new java.util.HashSet<>();
        out.forEach(p -> have.add(p.id()));
        List<List<Place>> ranked = destinations.stream()
                .map(d -> rank(texts, d.places().stream().filter(p -> !have.contains(p.id())).toList())).toList();
        int longest = ranked.stream().mapToInt(List::size).max().orElse(0);
        for (int i = 0; i < longest; i++) {
            for (List<Place> places : ranked) {
                if (i < places.size() && out.size() < limit) {
                    out.add(places.get(i));
                }
            }
        }
    }

    private static List<Place> rank(List<Text> texts, List<Place> places) {
        boolean eating = anyWord(texts, EATING);
        boolean staying = anyWord(texts, STAYING);
        Map<Place, Integer> scores = new HashMap<>();
        places.forEach(p -> scores.put(p, score(texts, p, eating, staying)));
        return places.stream().sorted(Comparator.comparing((Place p) -> scores.get(p)).reversed()
                        .thenComparing(p -> p.rating() == null ? BigDecimal.ZERO : p.rating(),
                                Comparator.reverseOrder())
                        .thenComparing(Place::id))
                .toList();
    }

    private static int score(List<Text> texts, Place p, boolean eating, boolean staying) {
        int score = texts.stream().anyMatch(t -> t.hasName(p.name())) ? 8 : 0;
        if (p.dishes() != null && p.dishes().stream().anyMatch(d -> texts.stream().anyMatch(t -> t.hasName(d)))) {
            score += 4;
        }
        if (p.type() == PlaceType.DINING && eating || p.type() == PlaceType.LODGING && staying) {
            score += 2;
        }
        if (p.interestTags() != null) {
            score += (int) p.interestTags().stream().filter(t -> anyWord(texts, INTERESTS.getOrDefault(t, List.of())))
                    .count();
        }
        // Chỗ ở ít khi cần: không nhắc tới thì đứng sau
        return p.type() == PlaceType.LODGING && !staying ? score - 1 : score;
    }

    private static boolean anyWord(List<Text> texts, List<String> words) {
        return texts.stream().anyMatch(t -> words.stream().anyMatch(t::hasWord));
    }

    /** Tên có dấu, không dấu, viết liền hoặc tên gọi khác. */
    private static boolean names(String message, String destination) {
        String text = plain(message);
        return terms(destination).stream().anyMatch(text::contains);
    }

    private static List<String> terms(String destination) {
        String name = plain(destination);
        List<String> out = new ArrayList<>(List.of(name, " " + name.replace(" ", "") + " "));
        ALIASES.getOrDefault(name.strip(), List.of()).forEach(a -> out.add(" " + a + " "));
        return out;
    }

    /**
     * Một tin nhắn đã chuẩn hoá. Người dùng gõ có dấu thì so có dấu, để "an toàn" không thành "ăn", "chưa" không thành
     * "chùa".
     */
    private record Text(String marked, String plain, boolean typedMarks, String withoutDestinations) {

        static Text of(String message, List<DestinationPlaces> destinations) {
            String marked = PlaceRetrieval.marked(message);
            String plain = PlaceRetrieval.plain(message);
            String rest = plain;
            for (DestinationPlaces d : destinations) {
                for (String term : terms(d.name())) {
                    rest = rest.replace(term, "  ");
                }
            }
            return new Text(marked, plain, !marked.equals(plain), rest);
        }

        /** Tên riêng: so không dấu, đủ dài để không lẫn. */
        boolean hasName(String name) {
            String term = PlaceRetrieval.plain(name);
            return !term.isBlank() && plain.contains(term);
        }

        /** Từ khoá: so theo từ trọn vẹn. */
        boolean hasWord(String word) {
            return typedMarks ? marked.contains(PlaceRetrieval.marked(word))
                    : withoutDestinations.contains(PlaceRetrieval.plain(word));
        }
    }

    /** Chữ thường, còn dấu, các từ cách nhau một dấu cách, có dấu cách hai đầu. */
    private static String marked(String text) {
        return " " + NOT_WORD.matcher(Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFC))
                .replaceAll(" ").strip() + " ";
    }

    private static String plain(String text) {
        return MARKS.matcher(Normalizer.normalize(marked(text).replace('đ', 'd'), Normalizer.Form.NFD))
                .replaceAll("");
    }
}
