package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryDayEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryDayRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Ghi lịch trình chép từ chuyến được chia sẻ (TASK-060 FR-T060-3) vào chuyến mới vừa tạo: ngày thứ i ⇒
 * {@code startDate + i − 1}, hoạt động cùng nơi, giờ, không cố định, không đánh dấu sửa tay. Không gợi ý chưa xếp giờ,
 * lưu trú, ăn uống, không chặng (người gọi tính lại bằng {@link ItineraryLegRecalculator}). {@code version = 1},
 * {@code source_option_kind = valid}. Tham gia giao dịch của người gọi.
 */
@Service
public class ItineraryCopier {

    private static final String SOURCE_KIND = "valid";
    private static final String EMPTY = "[]";

    private final ItineraryRepository itineraries;
    private final ItineraryDayRepository days;
    private final ItineraryActivityRepository activities;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ItineraryCopier(ItineraryRepository itineraries, ItineraryDayRepository days,
                           ItineraryActivityRepository activities, TransactionTemplate tx, Clock clock) {
        this.itineraries = itineraries;
        this.days = days;
        this.activities = activities;
        this.tx = tx;
        this.clock = clock;
    }

    /** @return id các ngày vừa ghi, theo thứ tự ngày */
    public Set<UUID> copy(UUID tripId, UUID sourceOptionId, String timezone, LocalDate startDate,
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
            Set<UUID> ids = new LinkedHashSet<>();
            dayRows.forEach(d -> ids.add(d.getId()));
            return ids;
        });
    }

    public record CopyDay(UUID destinationId, boolean isIntercityTravelDay, List<CopyActivity> activities) {
    }

    public record CopyActivity(UUID placeId, LocalTime start, LocalTime end) {
    }
}
