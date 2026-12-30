package com.aitravelplanner.community.application;

import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.community.domain.ShareLevel;
import com.aitravelplanner.community.persistence.SharedTripRepository.Row;
import com.aitravelplanner.costing.domain.CostEstimate;
import com.aitravelplanner.itinerary.application.ItineraryView;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.trip.domain.Trip;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Dựng {@code SharedTrip} ({@code community-api.md} §3.4, TASK-054 FR-T054-3) từ dòng chia sẻ, chuyến và lịch trình
 * hiện tại. Chỉ field contract công bố: không ghi chú, thành viên, từng khoản chi, gợi ý lưu trú, ăn uống, chặng,
 * {@code version}, nơi người dùng tự thêm (TASK-171). Hàm thuần.
 */
public final class SharedTripMapper {

    private SharedTripMapper() {
    }

    /**
     * {@code itinerary} {@code null} ⇒ chuyến không còn lịch trình. {@code commentCount}: gốc + trả lời, đếm theo lô
     * (TASK-057). {@code likeCount}, {@code isLiked} theo lô (TASK-059). {@code copiedTripId}: chuyến người xem đã chép
     * từ bài này, chưa chép ⇒ {@code null} (TASK-060). {@code saveCount}, {@code isSaved} theo lô (TASK-062).
     */
    public static SharedTrip map(Row row, Trip trip, ItineraryView itinerary, ProfileSummary author, UUID viewer,
                                 int commentCount, int likeCount, boolean isLiked, UUID copiedTripId, int saveCount,
                                 boolean isSaved) {
        boolean dates = row.showDates();
        boolean cost = row.showCost();
        SharedItinerary shared = null;
        int activityCount = 0;
        Map<String, Integer> byType = new TreeMap<>();
        if (itinerary != null) {
            // Lọc trước rồi mới đếm: số hoạt động khớp với danh sách nên không lộ là có nơi bị ẩn
            List<SharedDay> days = itinerary.days().stream().map(d -> new SharedDay(d.dayIndex(),
                    dates ? d.date() : null, d.destinationId(), d.isIntercityTravelDay(),
                    d.activities().stream().filter(a -> !a.place().origin().isCustom())
                            .map(a -> new SharedActivity(dates ? a.date() : null, a.startTime(), a.endTime(), a.place(),
                                    cost)).toList())).toList();
            shared = new SharedItinerary(itinerary.timezone(), days);
            for (SharedDay d : days) {
                for (SharedActivity a : d.activities()) {
                    activityCount++;
                    byType.merge(a.place().type().value(), 1, Integer::sum);
                }
            }
        }
        List<StopCount> stopCounts = byType.entrySet().stream()
                .map(e -> new StopCount(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingInt(StopCount::count).reversed().thenComparing(StopCount::type))
                .toList();
        CostEstimate estimate = itinerary == null ? null : itinerary.costEstimate();
        CostSummary costSummary = cost && estimate != null
                ? new CostSummary(estimate.totalVnd(), estimate.isIncomplete()) : null;
        Instant updatedAt = itinerary == null || itinerary.updatedAt().isBefore(row.updatedAt())
                ? row.updatedAt() : itinerary.updatedAt();
        return new SharedTrip(row.id(), author, row.ownerId().equals(viewer), row.level(), row.caption(),
                trip.destinations().stream().map(s -> new DestinationRef(s.destinationId(), s.name())).toList(),
                trip.calendarDays(), activityCount, trip.travelerCount(), dates ? trip.startDate() : null,
                dates ? trip.endDate() : null, costSummary, shared, stopCounts, likeCount, commentCount, saveCount, isLiked, isSaved,
                copiedTripId,
                row.publishedAt(), updatedAt);
    }

    /** {@code SharedTrip} (§3.4); {@code SharedTripSummary} (§3.5) dùng cùng record, bỏ {@code itinerary}. */
    public record SharedTrip(UUID id, ProfileSummary author, boolean isMine, ShareLevel level, String caption,
                             List<DestinationRef> destinations, int dayCount, int activityCount,
                             Integer travelerCount, LocalDate startDate, LocalDate endDate, CostSummary costEstimate,
                             SharedItinerary itinerary, List<StopCount> stopCountsByType, int likeCount,
                             int commentCount, int saveCount, boolean isLiked, boolean isSaved, UUID copiedTripId,
                             Instant publishedAt, Instant updatedAt) {
    }

    public record DestinationRef(UUID id, String name) {
    }

    /** Chỉ tổng ước tính (AC-CD-48.3); không từng khoản. */
    public record CostSummary(long totalVnd, boolean isIncomplete) {
    }

    public record SharedItinerary(String timezone, List<SharedDay> days) {
    }

    public record SharedDay(int dayIndex, LocalDate date, UUID destinationId, boolean isIntercityTravelDay,
                            List<SharedActivity> activities) {
    }

    /** {@code showPrice = false} ⇒ {@code place.price} trả {@code null}. */
    public record SharedActivity(LocalDate date, LocalTime startTime, LocalTime endTime, Place place,
                                 boolean showPrice) {
    }

    public record StopCount(String type, int count) {
    }
}
