package com.aitravelplanner.itinerary.api.dto;

import com.aitravelplanner.common.api.json.StrictBoolean;
import com.aitravelplanner.itinerary.domain.ActivityEdits;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Body {@code PUT …/itinerary/activities} ({@code itinerary-api.md} §2.8, TASK-025). Ngày, giờ nhận dạng chuỗi để bộ
 * kiểm trả đúng {@code ITINERARY_TIME_FORMAT_INVALID} / {@code ITINERARY_DAYS_MISMATCH}. Thiếu field bắt buộc ⇒ {@code 422
 * COMMON_VALIDATION_FAILED}. {@code validUntil} vắng ⇒ sửa tay; có ⇒ áp dụng đề xuất của La Cà, quá giờ thì không lưu.
 */
public record ActivitiesUpdateRequest(@NotNull Integer version, @NotNull List<@NotNull @Valid Day> days,
                                      Instant validUntil, List<@NotNull @Valid Stay> lodgingOptions) {

    /** {@code diningPlaceIds} vắng ⇒ giữ quán của ngày; có ⇒ danh sách mới theo hạng (TASK-078). */
    public record Day(@NotNull String date, @NotNull List<@NotNull @Valid Activity> activities,
                      List<@NotNull UUID> diningPlaceIds) {
    }

    /** Danh sách nơi ở mới của một điểm đến, theo hạng (TASK-078). */
    public record Stay(@NotNull UUID destinationId, @NotNull List<@NotNull UUID> placeIds) {
    }

    /**
     * {@code id = null} ⇒ hoạt động mới; {@code isPinned} vắng ⇒ giữ giá trị cũ; {@code isManuallyEdited} vắng ⇒
     * Backend tự tính, có ⇒ lưu đúng giá trị đó (hoàn tác, TASK-071).
     */
    public record Activity(UUID id, @NotNull UUID placeId, @NotNull String startTime, @NotNull String endTime,
                           @JsonProperty("isPinned") Boolean isPinned,
                           @JsonProperty("isManuallyEdited") @JsonDeserialize(using = StrictBoolean.class)
                           Boolean isManuallyEdited) {
    }

    /** Chỉ những ngày có gửi {@code diningPlaceIds}; khoá là {@code date} nguyên văn. */
    public Map<String, List<UUID>> toDining() {
        return days.stream().filter(d -> d.diningPlaceIds() != null)
                .collect(Collectors.toMap(Day::date, Day::diningPlaceIds, (first, second) -> second));
    }

    public Map<UUID, List<UUID>> toLodging() {
        return lodgingOptions == null ? Map.of() : lodgingOptions.stream()
                .collect(Collectors.toMap(Stay::destinationId, Stay::placeIds, (first, second) -> second));
    }

    public List<ActivityEdits.InDay> toEdits() {
        return days.stream()
                .map(d -> new ActivityEdits.InDay(d.date(), d.activities().stream()
                        .map(a -> new ActivityEdits.InActivity(a.id(), a.placeId(), a.startTime(), a.endTime(),
                                a.isPinned(), a.isManuallyEdited()))
                        .toList()))
                .toList();
    }
}
