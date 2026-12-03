package com.aitravelplanner.trip.domain;

import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Sở thích của người dùng (danh mục {@link Interest}, AC-F07.6) ↔ địa điểm đang có của một điểm đến — hàm thuần.
 *
 * <p>Một sở thích "khớp" khi có ≥1 địa điểm có {@code category} thuộc tập của sở thích đó; địa điểm chưa có
 * {@code category} (dữ liệu cũ) chỉ khớp qua {@code type} với các sở thích có khai báo loại dự phòng.
 * Sở thích lạ ⇒ bỏ qua, không đoán.
 */
public final class InterestMatcher {

    private InterestMatcher() {
    }

    /** Loại + nhóm của một địa điểm. {@code category = null}: chưa phân nhóm. */
    public record PlaceTag(String type, String category) {
    }

    private record Rule(Set<String> categories, Set<String> typesWhenUncategorized) {
    }

    private static final Map<Interest, Rule> RULES = rules();

    private static Map<Interest, Rule> rules() {
        Map<Interest, Rule> rules = new EnumMap<>(Interest.class);
        rules.put(Interest.FOOD, new Rule(Set.of("restaurant", "fast_food", "food_court", "cafe", "marketplace"),
                Set.of("RESTAURANT")));
        rules.put(Interest.NATURE, new Rule(Set.of("park", "garden", "nature_reserve", "waterfall", "lake", "peak",
                "beach", "viewpoint", "hot_spring"), Set.of()));
        rules.put(Interest.BEACH, new Rule(Set.of("beach"), Set.of()));
        rules.put(Interest.CULTURE_HISTORY, new Rule(Set.of("museum", "gallery", "historic", "monument", "memorial",
                "place_of_worship"), Set.of()));
        rules.put(Interest.SHOPPING, new Rule(Set.of("marketplace", "mall"), Set.of()));
        rules.put(Interest.ENTERTAINMENT, new Rule(Set.of("theme_park", "water_park", "zoo", "aquarium", "bar", "pub",
                "nightclub"), Set.of("ACTIVITY")));
        rules.put(Interest.PHOTOGRAPHY, new Rule(Set.of("viewpoint", "artwork", "garden", "lake", "monument",
                "waterfall", "beach"), Set.of()));
        rules.put(Interest.RELAXATION, new Rule(Set.of("spa", "hot_spring", "beach", "garden", "lake"), Set.of()));
        return rules;
    }

    /** Sở thích khớp, theo thứ tự người dùng gửi, đã chuẩn hoá chữ thường và bỏ trùng. */
    public static List<String> matched(Collection<String> interests, Collection<PlaceTag> tags) {
        if (interests == null || interests.isEmpty() || tags == null || tags.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String raw : interests) {
            Optional<Interest> interest = Interest.fromCode(raw);
            if (interest.isPresent()) {
                Rule rule = RULES.get(interest.get());
                if (tags.stream().anyMatch(t -> matches(rule, t))) {
                    out.add(interest.get().code());
                }
            }
        }
        return List.copyOf(out);
    }

    private static boolean matches(Rule rule, PlaceTag tag) {
        if (tag.category() != null) {
            return rule.categories().contains(tag.category());
        }
        return tag.type() != null && rule.typesWhenUncategorized().contains(tag.type());
    }
}
