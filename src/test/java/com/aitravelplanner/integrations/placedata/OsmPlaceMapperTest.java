package com.aitravelplanner.integrations.placedata;

import static org.assertj.core.api.Assertions.assertThat;

import com.aitravelplanner.integrations.placedata.OsmPlaceMapper.OsmElement;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OsmPlaceMapperTest {

    private static OsmElement node(long id, Map<String, String> tags) {
        return new OsmElement("node", id, 11.9416, 108.444, tags);
    }

    private static ExternalPlace mapped(Map<String, String> tags) {
        return OsmPlaceMapper.map(node(1, tags)).orElseThrow();
    }

    @Test
    void museumNode_mapsToAttraction_withOsmRefAndAttributionUrl_unknownFieldsStayNull() {
        ExternalPlace p = mapped(Map.of("tourism", "museum", "name", "Bảo tàng Lâm Đồng"));

        assertThat(p.sourceRef()).isEqualTo("node/1");
        assertThat(p.name()).isEqualTo("Bảo tàng Lâm Đồng");
        assertThat(p.type()).isEqualTo("ATTRACTION");
        assertThat(p.category()).isEqualTo("museum");
        assertThat(p.latitude()).isEqualByComparingTo(new BigDecimal("11.941600"));
        assertThat(p.longitude()).isEqualByComparingTo(new BigDecimal("108.444000"));
        assertThat(p.providerUrl()).isEqualTo("https://www.openstreetmap.org/node/1");
        assertThat(p.opensAt()).isNull();
        assertThat(p.closesAt()).isNull();
        assertThat(p.estimatedCost()).isNull();
        assertThat(p.priceSource()).isNull();
        assertThat(p.address()).isNull();
    }

    @Test
    void prefersVietnameseName_skipsUnnamedOrUnlocatedOrIrrelevant() {
        assertThat(mapped(Map.of("tourism", "viewpoint", "name", "Langbiang Peak View", "name:vi", "Đỉnh Langbiang"))
                .name()).isEqualTo("Đỉnh Langbiang");
        assertThat(OsmPlaceMapper.map(node(2, Map.of("tourism", "museum")))).isEmpty();
        assertThat(OsmPlaceMapper.map(node(3, Map.of("tourism", "museum", "name", "  ")))).isEmpty();
        assertThat(OsmPlaceMapper.map(new OsmElement("way", 4, null, null, Map.of("tourism", "museum", "name", "X"))))
                .isEmpty();
        assertThat(OsmPlaceMapper.map(node(5, Map.of("amenity", "bank", "name", "Vietcombank")))).isEmpty();
    }

    @Test
    void carriesWikidataAndCommonsFile_forImageLookup_ignoresCategoriesAndBadIds() {
        ExternalPlace p = mapped(Map.of("tourism", "museum", "name", "X", "wikidata", "Q123",
                "wikimedia_commons", "File:Dinh III.jpg"));
        assertThat(p.wikidataId()).isEqualTo("Q123");
        assertThat(p.commonsFile()).isEqualTo("File:Dinh III.jpg");

        ExternalPlace q = mapped(Map.of("tourism", "museum", "name", "Y", "wikidata", "not-an-id",
                "wikimedia_commons", "Category:Da Lat"));
        assertThat(q.wikidataId()).isNull();
        assertThat(q.commonsFile()).isNull();
    }

    @Test
    void artworkOnlyWhenNotable_namesWithoutLettersAreSkipped() {
        // Dữ liệu thật quanh Đà Lạt (04/11): 21/60 điểm tham quan là tượng/graffiti nhỏ, có cái tên là toạ độ
        assertThat(OsmPlaceMapper.map(node(6, Map.of("tourism", "artwork", "name", "Brachiosaurus")))).isEmpty();
        assertThat(mapped(Map.of("tourism", "artwork", "name", "Tượng đài Trần Hưng Đạo", "wikidata", "Q42"))
                .category()).isEqualTo("artwork");
        assertThat(OsmPlaceMapper.map(node(7, Map.of("tourism", "attraction", "name", "11.94083, 108.470294"))))
                .isEmpty();
    }

    @Test
    void tagPrecedence_specificBeatsGenericAttraction() {
        ExternalPlace pagoda = mapped(Map.of("tourism", "attraction", "amenity", "place_of_worship", "name", "Chùa Linh Phước"));
        assertThat(pagoda.type()).isEqualTo("ATTRACTION");
        assertThat(pagoda.category()).isEqualTo("place_of_worship");

        assertThat(mapped(Map.of("amenity", "cafe", "name", "Cà phê Tùng")).type()).isEqualTo("RESTAURANT");
        assertThat(mapped(Map.of("amenity", "cafe", "name", "Cà phê Tùng")).category()).isEqualTo("cafe");
        assertThat(mapped(Map.of("natural", "peak", "name", "Núi Langbiang")).type()).isEqualTo("ACTIVITY");
        assertThat(mapped(Map.of("natural", "water", "water", "lake", "name", "Hồ Xuân Hương")).category())
                .isEqualTo("lake");
        assertThat(mapped(Map.of("historic", "monument", "name", "Đài tưởng niệm")).category()).isEqualTo("monument");
        assertThat(mapped(Map.of("leisure", "park", "name", "Công viên Yersin")).category()).isEqualTo("park");
    }

    @Test
    void openingHours_onlySimpleDailyRangeIsKept_elseUnknown() {
        assertThat(OsmPlaceMapper.simpleOpeningHours("Mo-Su 07:00-17:00")).containsExactly("07:00", "17:00");
        assertThat(OsmPlaceMapper.simpleOpeningHours("7:30-21:00")).containsExactly("07:30", "21:00");
        assertThat(OsmPlaceMapper.simpleOpeningHours("24/7")).containsExactly("00:00", "23:59");
        assertThat(OsmPlaceMapper.simpleOpeningHours("08:00-24:00")).containsExactly("08:00", "23:59");
        assertThat(OsmPlaceMapper.simpleOpeningHours("Mo-Fr 08:00-17:00")).isNull();
        assertThat(OsmPlaceMapper.simpleOpeningHours("18:00-02:00")).isNull();
        assertThat(OsmPlaceMapper.simpleOpeningHours("Mo-Su 07:00-11:00,13:00-17:00")).isNull();
        assertThat(OsmPlaceMapper.simpleOpeningHours(null)).isNull();

        ExternalPlace p = mapped(Map.of("tourism", "museum", "name", "X", "opening_hours", "Mo-Su 07:30-17:00"));
        assertThat(p.opensAt()).isEqualTo("07:30");
        assertThat(p.closesAt()).isEqualTo("17:00");
    }

    @Test
    void feeNo_isKnownFree_feeYesIsUnknownAmount() {
        ExternalPlace free = mapped(Map.of("leisure", "park", "name", "Công viên", "fee", "no"));
        assertThat(free.estimatedCost()).isZero();
        assertThat(free.priceSource()).isEqualTo("osm:fee=no");

        ExternalPlace paid = mapped(Map.of("tourism", "attraction", "name", "Thác", "fee", "yes"));
        assertThat(paid.estimatedCost()).isNull();
        assertThat(paid.priceSource()).isNull();
    }

    @Test
    void address_fromAddrTags_whenPresent() {
        assertThat(mapped(Map.of("amenity", "restaurant", "name", "Quán", "addr:housenumber", "1",
                "addr:street", "Trần Phú", "addr:city", "Đà Lạt")).address()).isEqualTo("1 Trần Phú, Đà Lạt");
        assertThat(mapped(Map.of("amenity", "restaurant", "name", "Quán", "addr:full", "12 Phan Đình Phùng"))
                .address()).isEqualTo("12 Phan Đình Phùng");
    }

    @Test
    void notability_wikidataWikipediaTourismHoursWebsite() {
        ExternalPlace p = mapped(Map.of("tourism", "museum", "name", "X", "wikidata", "Q1", "wikipedia", "vi:X",
                "opening_hours", "Mo-Su 08:00-17:00", "website", "https://x.vn"));
        assertThat(p.notability()).isEqualTo(8);
        assertThat(mapped(Map.of("amenity", "restaurant", "name", "Y")).notability()).isZero();
    }

    @Test
    void select_dedupesByRefAndByFoldedName_keepsMostNotable_capsSightsAndFoodSeparately() {
        List<ExternalPlace> raw = new ArrayList<>();
        raw.add(mapped(Map.of("tourism", "museum", "name", "Bảo tàng A")));
        raw.add(OsmPlaceMapper.map(new OsmElement("way", 9, 11.95, 108.45,
                Map.of("tourism", "museum", "name", "Bao tang A", "wikidata", "Q9"))).orElseThrow());
        raw.add(mapped(Map.of("tourism", "museum", "name", "Bảo tàng A")));
        raw.add(OsmPlaceMapper.map(node(2, Map.of("leisure", "park", "name", "Công viên B"))).orElseThrow());
        raw.add(OsmPlaceMapper.map(node(3, Map.of("tourism", "viewpoint", "name", "Đồi C", "wikipedia", "vi:C")))
                .orElseThrow());
        raw.add(OsmPlaceMapper.map(node(4, Map.of("amenity", "restaurant", "name", "Quán D"))).orElseThrow());
        raw.add(OsmPlaceMapper.map(node(5, Map.of("amenity", "cafe", "name", "Cà phê E", "website", "https://e.vn")))
                .orElseThrow());

        List<ExternalPlace> selected = OsmPlaceMapper.select(raw, 2, 1);

        assertThat(selected).extracting(ExternalPlace::sourceRef).containsExactly("way/9", "node/3", "node/5");
    }

    @Test
    void buildQuery_bboxOfCenterPlusRadius_twoCappedOutputs() {
        String q = OsmPlaceMapper.buildQuery(11.9404, 108.4583, 8000, 25, 300);

        // 8000 m ≈ 0.071865° vĩ độ; kinh độ chia thêm cos(11.94°) ≈ 0.978 ⇒ ≈ 0.073454°
        assertThat(q).startsWith("[out:json][timeout:25][bbox:11.868535,108.384846,12.012265,108.531754];");
        assertThat(q).doesNotContain("around:");
        assertThat(q).contains("[\"tourism\"~\"^(museum|gallery|attraction|viewpoint|artwork|zoo|theme_park|aquarium)$\"]");
        assertThat(q).contains("[\"amenity\"~\"^(restaurant|cafe|fast_food|food_court|bar|pub|nightclub)$\"]");
        assertThat(q.split("out center 300;", -1)).hasSize(3);
    }
}
