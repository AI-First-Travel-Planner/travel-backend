package com.aitravelplanner.trip.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.aitravelplanner.trip.domain.GeocodeMatch.Candidate;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** AC 8 (journal 2026-11-04-no-mock-criteria-planner): geocode lại điểm đến có toạ độ từ mock/mẫu. */
class GeocodeMatchTest {

    private static Candidate c(String ref, String name, double lat, double lng) {
        return new Candidate(ref, name, BigDecimal.valueOf(lat), BigDecimal.valueOf(lng));
    }

    @Test
    void picksSameNameNearestWithinLimit_ignoresOtherNamesAndFarPlaces() {
        List<Candidate> results = List.of(
                c("far", "Đà Lạt", 22.8, 104.98),                 // cùng tên, xa (Hà Giang)
                c("other", "Lâm Đồng", 11.94, 108.45),             // khác tên
                c("near", "Đà Lạt", 11.9465, 108.4419),
                c("nearer", "Thành phố Đà Lạt", 11.9405, 108.4584)); // khác tên (có tiền tố)

        assertThat(GeocodeMatch.pickSame("Đà Lạt", new BigDecimal("11.940400"), new BigDecimal("108.458300"),
                results, 50_000)).map(Candidate::ref).contains("near");
    }

    @Test
    void nothingWithinLimit_isEmpty() {
        assertThat(GeocodeMatch.pickSame("Huế", new BigDecimal("16.4637"), new BigDecimal("107.5909"),
                List.of(c("x", "Huế", 21.0, 105.8)), 50_000)).isEmpty();
    }
}
