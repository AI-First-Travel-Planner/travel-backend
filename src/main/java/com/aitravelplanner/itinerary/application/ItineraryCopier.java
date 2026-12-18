package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.itinerary.domain.LegScope;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryDayEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryDayRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryLegEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryLegRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Ghi lịch trình chép từ chuyến được chia sẻ (TASK-060 FR-T060-3) vào chuyến mới vừa tạo: ngày thứ i ⇒
 * {@code startDate + i − 1}, hoạt động cùng nơi, giờ, không cố định, không đánh dấu sửa tay. Không gợi ý chưa xếp giờ,
 * lưu trú, ăn uống. Chặng nội thành không chép (người gọi tính lại bằng {@link ItineraryLegRecalculator}); chặng liên
 * tỉnh chép từ lịch của chuyến gốc theo thứ tự ngày (bộ tính lại không dựng chặng liên tỉnh; thiếu ⇒ chi phí thiếu
 * mà không báo). {@code version = 1}, {@code source_option_kind = valid}. Tham gia giao dịch của người gọi.
 */
@Service
public class ItineraryCopier {

    private static final String SOURCE_KIND = "valid";
    private static final String EMPTY = "[]";

    private final ItineraryRepository itineraries;
    private final ItineraryDayRepository days;
    private final ItineraryActivityRepository activities;
    private final ItineraryLegRepository legs;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ItineraryCopier(ItineraryRepository itineraries, ItineraryDayRepository days,
                           ItineraryActivityRepository activities, ItineraryLegRepository legs,
                           TransactionTemplate tx, Clock clock) {
        this.itineraries = itineraries;
        this.days = days;
        this.activities = activities;
        this.legs = legs;
        this.tx = tx;
        this.clock = clock;
    }

    /** @return id các ngày vừa ghi, theo thứ tự ngày */
    public Set<UUID> copy(UUID tripId, UUID sourceTripId, UUID sourceOptionId, String timezone, LocalDate startDate,
                          List<CopyDay> source) {
        return tx.execute(s -> {
            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            ItineraryEntity itinerary = ItineraryEntity.create(UuidV7.next(), tripId);
            itinerary.select(SOURCE_KIND, sourceOptionId, timezone, EMPTY, EMPTY, now);
            itineraries.saveAndFlush(itinerary);
            List<ItineraryDayEntity> dayRows = new ArrayList<>();
            List<ItineraryActivityEntity> activityRows = new ArrayList<>();
            for (int i = 0; i < source.size(); i++) {
                CopyDay d = source.get(i);
                ItineraryDayEntity day = ItineraryDayEntity.of(UuidV7.next(), itinerary.getId(),
                        startDate.plusDays(i), i + 1, d.destinationId(), d.isIntercityTravelDay(), EMPTY);
                dayRows.add(day);
                for (CopyActivity a : d.activities()) {
                    activityRows.add(ItineraryActivityEntity.of(UuidV7.next(), day.getId(), a.placeId(), a.start(),
                            a.end(), false, false, now));
                }
            }
            days.saveAllAndFlush(dayRows);
            activities.saveAllAndFlush(activityRows);
            legs.saveAllAndFlush(intercityLegs(sourceTripId, dayRows));
            Set<UUID> ids = new LinkedHashSet<>();
            dayRows.forEach(d -> ids.add(d.getId()));
            return ids;
        });
    }

    /** Chặng liên tỉnh của ngày thứ i chuyến gốc ⇒ ngày thứ i bản chép, id mới; nối hoạt động thì không chép. */
    private List<ItineraryLegEntity> intercityLegs(UUID sourceTripId, List<ItineraryDayEntity> copiedDays) {
        List<ItineraryLegEntity> out = new ArrayList<>();
        Optional<ItineraryEntity> source = itineraries.findByTripId(sourceTripId);
        if (source.isEmpty()) {
            return out;
        }
        Map<UUID, Integer> indexOf = new HashMap<>();
        days.findByItineraryIdOrderByDayIndexAsc(source.get().getId())
                .forEach(d -> indexOf.put(d.getId(), d.getDayIndex()));
        Map<Integer, UUID> copiedByIndex = new HashMap<>();
        copiedDays.forEach(d -> copiedByIndex.put(d.getDayIndex(), d.getId()));
        for (ItineraryLegEntity leg : legs.findByDayIdIn(indexOf.keySet())) {
            ItineraryLegEntity.Values v = leg.values();
            UUID target = copiedByIndex.get(indexOf.get(leg.getDayId()));
            if (target == null || LegScope.parse(v.scope()).filter(sc -> sc == LegScope.INTERCITY).isEmpty()
                    || v.fromActivityId() != null || v.toActivityId() != null) {
                continue;
            }
            out.add(ItineraryLegEntity.of(target, new ItineraryLegEntity.Values(UuidV7.next(), v.scope(), null, null,
                    v.fromDestinationId(), v.toDestinationId(), v.transportMode(), v.durationMinutes(),
                    v.distanceMeters(), v.costVnd(), v.source(), v.estimate(), v.sourceUpdatedAt(), v.routeStatus(),
                    v.encodedPolyline())));
        }
        return out;
    }

    public record CopyDay(UUID destinationId, boolean isIntercityTravelDay, List<CopyActivity> activities) {
    }

    public record CopyActivity(UUID placeId, LocalTime start, LocalTime end) {
    }
}
