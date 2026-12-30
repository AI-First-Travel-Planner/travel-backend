package com.aitravelplanner.itinerary.api.dto;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.api.json.StrictBoolean;
import com.aitravelplanner.itinerary.domain.ActivityEdits;
import com.aitravelplanner.itinerary.domain.ActivityExtras;
import com.aitravelplanner.itinerary.domain.ChoiceLists;
import com.aitravelplanner.planner.domain.DiningChoices;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Null;
import jakarta.validation.constraints.Pattern;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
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

    /**
     * {@code meals} vắng ⇒ giữ quán của ngày; bữa không có trong mảng ⇒ giữ quán của bữa đó (TASK-081). {@code
     * diningPlaceIds} của v0.12 đã bỏ: gửi lên ⇒ {@code 422 COMMON_VALIDATION_FAILED} tại field đó.
     */
    public record Day(@NotNull String date, @NotNull List<@NotNull @Valid Activity> activities,
                      List<@NotNull @Valid Meal> meals, @Null(message = REMOVED) Object diningPlaceIds) {
    }

    static final String REMOVED = "diningPlaceIds đã bỏ, dùng meals";

    /** Quán của một bữa: đang chọn theo thứ tự, rồi dự phòng. Hai danh sách rỗng ⇒ xoá mọi quán của bữa. */
    public record Meal(@NotNull @Pattern(regexp = "lunch|dinner|cafe") String meal,
                       @NotNull List<@NotNull UUID> selectedPlaceIds,
                       @NotNull List<@NotNull UUID> alternativePlaceIds) {
    }

    /** Danh sách nơi ở mới của một điểm đến, theo hạng (TASK-078). */
    public record Stay(@NotNull UUID destinationId, @NotNull List<@NotNull UUID> placeIds) {
    }

    /**
     * {@code id = null} ⇒ hoạt động mới; {@code isPinned} vắng ⇒ giữ giá trị cũ; {@code isManuallyEdited} vắng ⇒
     * Backend tự tính, có ⇒ lưu đúng giá trị đó (hoàn tác, TASK-071). {@code note}, {@code budgetVnd}, {@code backupPlaceId} chỉ đọc khi {@code
     * id = null}; hoạt động có sẵn gửi kèm thì bỏ qua, kể cả khi sai kiểu (TASK-189).
     */
    public record Activity(UUID id, @NotNull UUID placeId, @NotNull String startTime, @NotNull String endTime,
                           @JsonProperty("isPinned") Boolean isPinned,
                           @JsonProperty("isManuallyEdited") @JsonDeserialize(using = StrictBoolean.class)
                           Boolean isManuallyEdited, JsonNode note, JsonNode budgetVnd,
                           JsonNode backupPlaceId) {

        ActivityExtras extras(String at, List<FieldErrorItem> errors) {
            return id != null ? ActivityExtras.NONE : new ActivityExtras(
                    ActivityExtras.cleanNote(ActivityFields.note(note, at + "note", errors)),
                    ActivityFields.budget(budgetVnd, at + "budgetVnd", errors),
                    ActivityFields.uuid(backupPlaceId, at + "backupPlaceId", errors));
        }

        /** Ghi chú là dữ liệu riêng tư: không in ra. */
        @Override
        public String toString() {
            return "Activity[id=" + id + ", placeId=" + placeId + "]";
        }
    }

    /**
     * Chỉ những ngày có gửi {@code meals}; khoá là {@code date} nguyên văn. Một bữa hai lần trong ngày ⇒ {@code 422
     * COMMON_VALIDATION_FAILED} tại {@code days[i].meals}.
     */
    public Map<String, Map<DiningChoices.Meal, ChoiceLists.MealPick>> toDining() {
        Map<String, Map<DiningChoices.Meal, ChoiceLists.MealPick>> out = new LinkedHashMap<>();
        List<FieldErrorItem> errors = new ArrayList<>();
        for (int i = 0; i < days.size(); i++) {
            Day d = days.get(i);
            if (d.meals() == null) {
                continue;
            }
            Map<DiningChoices.Meal, ChoiceLists.MealPick> picks = new EnumMap<>(DiningChoices.Meal.class);
            for (Meal m : d.meals()) {
                if (picks.put(DiningChoices.Meal.from(m.meal()),
                        new ChoiceLists.MealPick(m.selectedPlaceIds(), m.alternativePlaceIds())) != null) {
                    errors.add(new FieldErrorItem("days[" + i + "].meals", ErrorCode.COMMON_VALIDATION_FAILED.name(),
                            "Mỗi bữa chỉ gửi một lần"));
                    break;
                }
            }
            out.put(d.date(), picks);
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
        return out;
    }

    public Map<UUID, List<UUID>> toLodging() {
        return lodgingOptions == null ? Map.of() : lodgingOptions.stream()
                .collect(Collectors.toMap(Stay::destinationId, Stay::placeIds, (first, second) -> second));
    }

    /** Hoạt động mới có {@code note}, {@code budgetVnd}, {@code backupPlaceId} sai kiểu ⇒ {@code 422 COMMON_VALIDATION_FAILED}. */
    public List<ActivityEdits.InDay> toEdits() {
        List<FieldErrorItem> errors = new ArrayList<>();
        List<ActivityEdits.InDay> out = new ArrayList<>();
        for (int d = 0; d < days.size(); d++) {
            List<ActivityEdits.InActivity> activities = new ArrayList<>();
            for (int i = 0; i < days.get(d).activities().size(); i++) {
                Activity a = days.get(d).activities().get(i);
                activities.add(new ActivityEdits.InActivity(a.id(), a.placeId(), a.startTime(), a.endTime(),
                        a.isPinned(), a.isManuallyEdited(),
                        a.extras("days[" + d + "].activities[" + i + "].", errors)));
            }
            out.add(new ActivityEdits.InDay(days.get(d).date(), activities));
        }
        ActivityFields.requireNone(errors);
        return out;
    }
}
