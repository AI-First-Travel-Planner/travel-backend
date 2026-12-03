package com.aitravelplanner.itinerary.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.aitravelplanner.itinerary.domain.DelayRiskAssessor.Stop;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** API-31: chỉ kết luận HIGH khi chắc chắn (đã quá giờ và còn xa); chưa tới giờ ⇒ UNKNOWN (không đoán tuyến). */
class DelayRiskAssessorTest {

    // Hồ Xuân Hương (seed V6) và một điểm cách ~2,9 km về phía bắc.
    private static final double LAKE_LAT = 11.9416;
    private static final double LAKE_LNG = 108.4440;
    private static final double FAR_LAT = 11.9680;

    private static final Stop LAKE = new Stop("Hồ Xuân Hương", LocalTime.of(9, 0), LocalTime.of(10, 0), LAKE_LAT,
            LAKE_LNG);
    private static final Stop MARKET = new Stop("Chợ Đà Lạt", LocalTime.of(11, 0), LocalTime.of(12, 0), 11.9430,
            108.4370);

    @Test
    void afterStart_andFarFromPlace_isHighWithMinutesLate() {
        var r = DelayRiskAssessor.assess(List.of(MARKET, LAKE), LocalTime.of(9, 25), FAR_LAT, LAKE_LNG);
        assertThat(r.risk()).isEqualTo(DelayRisk.HIGH);
        assertThat(r.estimatedDelayMinutes()).isEqualTo(25);
        assertThat(r.suggestedActions().get(0)).contains("25 phút").contains("Hồ Xuân Hương");
    }

    @Test
    void afterStart_butAtThePlace_isNone() {
        var r = DelayRiskAssessor.assess(List.of(LAKE, MARKET), LocalTime.of(9, 25), LAKE_LAT + 0.001, LAKE_LNG);
        assertThat(r.risk()).isEqualTo(DelayRisk.NONE);
        assertThat(r.estimatedDelayMinutes()).isNull();
    }

    @Test
    void beforeNextStart_isUnknownBecauseNoRouteData() {
        var r = DelayRiskAssessor.assess(List.of(LAKE, MARKET), LocalTime.of(10, 30), FAR_LAT, LAKE_LNG);
        assertThat(r.risk()).isEqualTo(DelayRisk.UNKNOWN);
        assertThat(r.estimatedDelayMinutes()).isNull();
        assertThat(r.suggestedActions()).anyMatch(s -> s.contains("30 phút") && s.contains("Chợ Đà Lạt"));
    }

    @Test
    void afterLastActivity_orNoActivityToday_isNone() {
        assertThat(DelayRiskAssessor.assess(List.of(LAKE, MARKET), LocalTime.of(13, 0), FAR_LAT, LAKE_LNG).risk())
                .isEqualTo(DelayRisk.NONE);
        assertThat(DelayRiskAssessor.assess(List.of(), LocalTime.of(9, 0), FAR_LAT, LAKE_LNG).risk())
                .isEqualTo(DelayRisk.NONE);
    }

    @Test
    void placeWithoutCoordinates_afterStart_isUnknown() {
        var noCoords = new Stop("Điểm chưa có toạ độ", LocalTime.of(9, 0), LocalTime.of(10, 0), null, null);
        var r = DelayRiskAssessor.assess(List.of(noCoords), LocalTime.of(9, 30), FAR_LAT, LAKE_LNG);
        assertThat(r.risk()).isEqualTo(DelayRisk.UNKNOWN);
        assertThat(r.estimatedDelayMinutes()).isNull();
    }

    @Test
    void activityWithoutStartTime_isIgnored() {
        var noStart = new Stop("Không giờ", null, null, LAKE_LAT, LAKE_LNG);
        assertThat(DelayRiskAssessor.assess(List.of(noStart), LocalTime.of(9, 0), FAR_LAT, LAKE_LNG).risk())
                .isEqualTo(DelayRisk.NONE);
    }

    @Test
    void geoDistance_matchesKnownValue() {
        // 0,0264° vĩ độ ≈ 2 935 m.
        assertThat(GeoDistance.meters(LAKE_LAT, LAKE_LNG, FAR_LAT, LAKE_LNG)).isCloseTo(2935.5, within(5.0));
        assertThat(GeoDistance.meters(LAKE_LAT, LAKE_LNG, LAKE_LAT, LAKE_LNG)).isZero();
    }
}
