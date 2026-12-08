package com.aitravelplanner.integrations.routes;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-030 §10 TC-03 — đổi polyline6 (Valhalla) sang polyline5 (contract). */
class PolylineTest {

    @Test
    void knownPolyline5_roundTrips() {
        // Ví dụ chuẩn của Encoded Polyline Algorithm
        String p5 = "_p~iF~ps|U_ulLnnqC_mqNvxq`@";
        List<long[]> pts = Polyline.decode(p5);
        assertThat(pts).hasSize(3);
        assertThat(pts.get(0)).containsExactly(3850000L, -12020000L);
        assertThat(pts.get(2)).containsExactly(4325200L, -12645300L);
        assertThat(Polyline.encode(pts)).isEqualTo(p5);
    }

    @Test
    void polyline6To5_roundsEachCoordinate() {
        String p6 = Polyline.encode(List.of(new long[]{21028715L, 105852404L}, new long[]{21036849L, 105834596L}));

        String p5 = Polyline.polyline6To5(p6);

        assertThat(Polyline.decode(p5)).satisfiesExactly(
                a -> assertThat(a).containsExactly(2102872L, 10585240L),
                b -> assertThat(b).containsExactly(2103685L, 10583460L));
    }

    @Test
    void negativeHalf_roundsHalfUp() {
        String p6 = Polyline.encode(List.of(new long[]{-15L, -14L}));

        assertThat(Polyline.decode(Polyline.polyline6To5(p6)).get(0)).containsExactly(-1L, -1L);
    }

    @Test
    void emptyOrBroken_throws() {
        assertThatThrownBy(() -> Polyline.polyline6To5("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Polyline.polyline6To5("_p~iF~ps|U_")).isInstanceOf(IllegalArgumentException.class);
    }
}
