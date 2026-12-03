package com.aitravelplanner.trip.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.aitravelplanner.trip.domain.DestinationSearchMerge.Item;
import com.aitravelplanner.trip.domain.DestinationSearchMerge.Known;
import com.aitravelplanner.trip.domain.DestinationSearchMerge.Remote;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DestinationSearchMergeTest {

    private static final UUID DALAT = UUID.fromString("0192f000-0000-7000-8000-00000000d001");
    private static final UUID NHA_TRANG = UUID.fromString("0192f000-0000-7000-8000-00000000d002");

    private static Known dalatSeed() {
        return new Known(DALAT, "Đà Lạt", "Lâm Đồng", bd(11.940419), bd(108.458313), null);
    }

    private static BigDecimal bd(double v) {
        return BigDecimal.valueOf(v);
    }

    @Test
    void localHitFirst_providerResultForSameCityNearbyIsHidden() {
        List<Item> items = DestinationSearchMerge.merge("da lat", List.of(dalatSeed()), List.of(
                new Remote("mb.dalat", "Đà Lạt", "Đà Lạt, Lâm Đồng, Việt Nam", "Lâm Đồng", bd(11.9465), bd(108.4419)),
                new Remote("mb.dalat-village", "Đà Lạt", "Đà Lạt, Hà Giang, Việt Nam", "Hà Giang", bd(22.8), bd(104.98))),
                10);

        assertThat(items).hasSize(2);
        assertThat(items.get(0).destinationId()).isEqualTo(DALAT);
        assertThat(items.get(0).providerRef()).isNull();
        // Cùng tên nhưng cách xa (> 20 km) ⇒ là nơi khác, vẫn hiện
        assertThat(items.get(1).destinationId()).isNull();
        assertThat(items.get(1).providerRef()).isEqualTo("mb.dalat-village");
    }

    @Test
    void providerResultAlreadySaved_isShownAsLocalOnce() {
        Known saved = new Known(NHA_TRANG, "Nha Trang", "Khánh Hòa", bd(12.2388), bd(109.1967), "mb.nhatrang");
        List<Item> items = DestinationSearchMerge.merge("nha", List.of(dalatSeed(), saved), List.of(
                new Remote("mb.nhatrang", "Nha Trang", "Nha Trang, Khánh Hòa, Việt Nam", "Khánh Hòa", bd(12.24),
                        bd(109.19))), 10);

        assertThat(items).hasSize(1);
        assertThat(items.get(0).destinationId()).isEqualTo(NHA_TRANG);
    }

    @Test
    void savedDestinationMatchedOnlyByProviderRef_isStillReturnedAsLocal() {
        Known saved = new Known(NHA_TRANG, "Thành phố Nha Trang", "Khánh Hòa", bd(12.2388), bd(109.1967),
                "mb.nhatrang");
        List<Item> items = DestinationSearchMerge.merge("nhatrang", List.of(saved), List.of(
                new Remote("mb.nhatrang", "Nha Trang", "Nha Trang, Khánh Hòa, Việt Nam", "Khánh Hòa", bd(12.24),
                        bd(109.19))), 10);

        assertThat(items).extracting(Item::destinationId).containsExactly(NHA_TRANG);
    }

    @Test
    void newProviderResult_hasNoDestinationId_limitApplies_prefixMatchesFirst() {
        Known haNoi = new Known(UUID.randomUUID(), "Hà Nội", null, bd(21.0285), bd(105.8542), null);
        Known songHa = new Known(UUID.randomUUID(), "Sông Hà", null, bd(15.0), bd(108.0), null);
        List<Item> items = DestinationSearchMerge.merge("ha", List.of(songHa, haNoi), List.of(
                new Remote("mb.halong", "Hạ Long", "Hạ Long, Quảng Ninh, Việt Nam", "Quảng Ninh", bd(20.95),
                        bd(107.08)),
                new Remote("mb.hagiang", "Hà Giang", "Hà Giang, Việt Nam", null, bd(22.82), bd(104.98))), 3);

        assertThat(items).extracting(Item::name).containsExactly("Hà Nội", "Sông Hà", "Hạ Long");
        assertThat(items.get(2).destinationId()).isNull();
        assertThat(items.get(2).fullName()).isEqualTo("Hạ Long, Quảng Ninh, Việt Nam");
    }
}
