package com.aitravelplanner.trip.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.aitravelplanner.trip.domain.InterestMatcher.PlaceTag;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Danh mục 8 sở thích AC-F07.6; mức phù hợp = số sở thích khớp nhãn địa điểm (AC-F21.4). */
class InterestMatcherTest {

    private static List<String> matched(String type, String category, String... interests) {
        return InterestMatcher.matched(Arrays.asList(interests), List.of(new PlaceTag(type, category)));
    }

    @Test
    void catalog_isExactlyTheEightInterestsOfTheSpec() {
        assertThat(Arrays.stream(Interest.values()).map(Interest::code)).containsExactly("food", "nature", "beach",
                "culture_history", "shopping", "entertainment", "photography", "relaxation");
        assertThat(Arrays.stream(Interest.values()).map(Interest::labelVi)).containsExactly("Ẩm thực", "Thiên nhiên",
                "Biển", "Văn hoá – lịch sử", "Mua sắm", "Vui chơi giải trí", "Chụp ảnh", "Nghỉ dưỡng");
    }

    @Test
    void oldInterestValues_areIgnored_notGuessed() {
        assertThat(matched("RESTAURANT", "cafe", "coffee")).isEmpty();
        assertThat(matched("RESTAURANT", "bar", "nightlife")).isEmpty();
        assertThat(matched("ACTIVITY", "theme_park", "adventure")).isEmpty();
        assertThat(matched("ATTRACTION", "museum", "culture")).isEmpty();
    }

    @Test
    void eachInterest_matchesItsPlaceLabels() {
        assertThat(matched("RESTAURANT", "restaurant", "food")).containsExactly("food");
        assertThat(matched("RESTAURANT", "cafe", "food")).containsExactly("food");
        assertThat(matched("ATTRACTION", "waterfall", "nature")).containsExactly("nature");
        assertThat(matched("ATTRACTION", "beach", "beach")).containsExactly("beach");
        assertThat(matched("ATTRACTION", "museum", "culture_history")).containsExactly("culture_history");
        assertThat(matched("ATTRACTION", "mall", "shopping")).containsExactly("shopping");
        assertThat(matched("ACTIVITY", "theme_park", "entertainment")).containsExactly("entertainment");
        assertThat(matched("RESTAURANT", "bar", "entertainment")).containsExactly("entertainment");
        assertThat(matched("ATTRACTION", "viewpoint", "photography")).containsExactly("photography");
        assertThat(matched("ACTIVITY", "spa", "relaxation")).containsExactly("relaxation");
    }

    @Test
    void onePlaceCanMatchSeveralInterests_inTheOrderSent() {
        assertThat(matched("ATTRACTION", "beach", "relaxation", "beach", "photography", "food"))
                .containsExactly("relaxation", "beach", "photography");
    }

    @Test
    void uncategorizedPlace_onlyMatchesThroughTypeFallback() {
        assertThat(matched("RESTAURANT", null, "food", "nature")).containsExactly("food");
        assertThat(matched("ACTIVITY", null, "entertainment", "food")).containsExactly("entertainment");
        assertThat(matched("ATTRACTION", null, "nature", "food")).isEmpty();
    }

    @Test
    void interestsAreCaseInsensitiveAndDeduplicated_emptyInputsGiveEmpty() {
        List<PlaceTag> tags = List.of(new PlaceTag("ATTRACTION", "museum"));

        assertThat(InterestMatcher.matched(List.of("Culture_History", "culture_history", " CULTURE_HISTORY "), tags))
                .containsExactly("culture_history");
        assertThat(InterestMatcher.matched(List.of(), tags)).isEmpty();
        assertThat(InterestMatcher.matched(null, tags)).isEmpty();
        assertThat(InterestMatcher.matched(List.of("culture_history"), List.of())).isEmpty();
    }
}
