package com.aitravelplanner.itinerary.domain;

import java.time.Duration;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;

/**
 * Đánh giá nguy cơ trễ (API-31) — hàm thuần, không I/O, không đoán thời gian di chuyển.
 * Chỉ kết luận {@link DelayRisk#HIGH} khi đã quá giờ bắt đầu mà người dùng còn xa địa điểm; chưa tới giờ ⇒
 * {@link DelayRisk#UNKNOWN} vì chưa có dữ liệu tuyến (Mapbox chưa nối, ADR-E05).
 */
public final class DelayRiskAssessor {

    /** Trong bán kính này coi như đã tới địa điểm. */
    public static final double ARRIVED_RADIUS_METERS = 300;

    private DelayRiskAssessor() {
    }

    /** Một hoạt động trong ngày hôm nay; toạ độ null = địa điểm chưa có toạ độ. */
    public record Stop(String placeName, LocalTime start, LocalTime end, Double latitude, Double longitude) {
    }

    public record Result(DelayRisk risk, Integer estimatedDelayMinutes, List<String> suggestedActions) {
    }

    /**
     * @param stops hoạt động của ngày trùng với ngày của {@code now}; rỗng ⇒ hôm nay không có lịch
     * @param now   giờ địa phương của điểm đến
     */
    public static Result assess(List<Stop> stops, LocalTime now, double userLat, double userLng) {
        Stop target = stops.stream()
                .filter(s -> s.start() != null)
                .sorted(Comparator.comparing(Stop::start))
                .filter(s -> s.end() != null ? s.end().isAfter(now) : !s.start().isBefore(now))
                .findFirst()
                .orElse(null);
        if (target == null) {
            return new Result(DelayRisk.NONE, null, List.of("Không còn hoạt động nào trong lịch hôm nay."));
        }
        if (target.start().isAfter(now)) {
            long minutesLeft = Duration.between(now, target.start()).toMinutes();
            return new Result(DelayRisk.UNKNOWN, null, List.of(
                    "Còn " + minutesLeft + " phút tới giờ bắt đầu " + target.placeName() + ".",
                    "Chưa có dữ liệu tuyến đủ tin cậy để kết luận."));
        }
        if (target.latitude() == null || target.longitude() == null) {
            return new Result(DelayRisk.UNKNOWN, null, List.of(
                    "Địa điểm " + target.placeName() + " chưa có toạ độ để kiểm tra."));
        }
        double distance = GeoDistance.meters(userLat, userLng, target.latitude(), target.longitude());
        if (distance <= ARRIVED_RADIUS_METERS) {
            return new Result(DelayRisk.NONE, null, List.of("Bạn đang ở " + target.placeName() + "."));
        }
        int late = (int) Duration.between(target.start(), now).toMinutes();
        return new Result(DelayRisk.HIGH, late, List.of(
                "Bạn đã trễ " + late + " phút so với giờ bắt đầu " + target.placeName() + ".",
                "Cân nhắc rút ngắn hoặc bỏ hoạt động này để giữ các hoạt động sau."));
    }
}
