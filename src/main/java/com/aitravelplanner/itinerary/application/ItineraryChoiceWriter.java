package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.itinerary.domain.ChoiceLists;
import com.aitravelplanner.itinerary.domain.ChoiceLists.MealPick;
import com.aitravelplanner.itinerary.persistence.ItineraryDayEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryEntity;
import com.aitravelplanner.place.api.dto.PlaceResponse;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.domain.DiningChoices;
import com.aitravelplanner.planner.domain.DiningChoices.Meal;
import com.aitravelplanner.planner.domain.DiningRows;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Đổi quán theo bữa của ngày và nơi ở của điểm đến trong một lần lưu lịch trình ({@code itinerary-api.md} §2.8, TASK-078, TASK-081). Chỉ sửa
 * entity; bên gọi giữ khoá, kiểm {@code version} và lưu. Có lỗi ⇒ ném trước khi sửa entity nào.
 */
@Component
class ItineraryChoiceWriter {

    private final ObjectMapper json;

    ItineraryChoiceWriter(ObjectMapper json) {
        this.json = json;
    }

    /**
     * @param dining  quán mới theo bữa của từng ngày; ngày vắng mặt, bữa vắng mặt ⇒ giữ nguyên (TASK-081)
     * @param lodging danh sách mới của từng điểm đến, theo hạng
     */
    void apply(Map<LocalDate, Map<Meal, MealPick>> dining, Map<UUID, List<UUID>> lodging, ItineraryEntity itinerary,
               List<ItineraryDayEntity> days, Map<UUID, Place> active) {
        List<FieldErrorItem> errors = new ArrayList<>();
        List<Runnable> writes = new ArrayList<>();
        for (int i = 0; i < days.size(); i++) {
            ItineraryDayEntity day = days.get(i);
            Map<Meal, MealPick> wanted = dining.get(day.getDayDate());
            if (wanted == null) {
                continue;
            }
            ArrayNode updated = withMeals(DiningRows.normalize(read(day.getDiningOptions())), wanted, active,
                    day.getDestinationId());
            if (updated == null) {
                errors.add(notAllowed("days[" + i + "].meals"));
                continue;
            }
            String value = write(updated);
            writes.add(() -> day.replaceDiningOptions(value));
        }
        ArrayNode stays = read(itinerary.getLodgingOptions());
        lodging.forEach((destinationId, wanted) -> {
            ObjectNode stay = stayOf(stays, destinationId);
            if (stay == null || !ChoiceLists.isAllowed(wanted, ChoiceLists.ids(stay.path("choices")), active,
                    PlaceType.LODGING, destinationId)) {
                errors.add(notAllowed("lodgingOptions"));
                return;
            }
            stay.set("choices", reorder(stay.path("choices"), wanted, active));
        });
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.ITINERARY_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
        writes.forEach(Runnable::run);
        if (!lodging.isEmpty()) {
            itinerary.replaceLodgingOptions(write(stays));
        }
    }

    /**
     * Quán của ngày sau khi thay những bữa trong {@code wanted}; bữa khác giữ nguyên. Hạng tính trong từng bữa: đang
     * chọn trước, dự phòng sau. Tính tiền: quán trưa, tối đang chọn, không tính cà phê (§3.7). Quá số quán, sai loại,
     * sai điểm đến hoặc một quán nằm hai chỗ trong ngày ⇒ {@code null}.
     */
    private ArrayNode withMeals(ArrayNode current, Map<Meal, MealPick> wanted, Map<UUID, Place> active,
                                UUID destinationId) {
        List<UUID> known = ChoiceLists.ids(current);
        ArrayNode out = json.createArrayNode();
        for (Meal meal : Meal.values()) {
            MealPick pick = wanted.get(meal);
            if (pick == null) {
                for (JsonNode r : current) {
                    if (meal.value().equals(r.path("meal").asText(null))) {
                        out.add(r.deepCopy());
                    }
                }
                continue;
            }
            if (pick.selected().size() > DiningChoices.selectedLimit(meal)
                    || pick.alternatives().size() > ChoiceLists.MAX_ALTERNATIVES) {
                return null;
            }
            List<UUID> ids = new ArrayList<>(pick.selected());
            ids.addAll(pick.alternatives());
            for (int k = 0; k < ids.size(); k++) {
                UUID id = ids.get(k);
                if (!ChoiceLists.isAllowed(id, known, active, PlaceType.DINING, destinationId)) {
                    return null;
                }
                int at = known.indexOf(id);
                boolean selected = k < pick.selected().size();
                ObjectNode row = out.addObject();
                row.put("meal", meal.value()).put("rank", k + 1).put("isSelected", selected);
                row.set("place", at >= 0 ? current.get(at).path("place").deepCopy()
                        : json.valueToTree(PlaceResponse.forStorage(active.get(id))));
                row.put("isUsedForCost", selected && meal != Meal.CAFE);
            }
        }
        // Bữa giữ nguyên cũng tính: quán mới không được trùng quán của bữa khác
        Set<UUID> seen = new HashSet<>();
        for (JsonNode r : out) {
            if (!seen.add(UUID.fromString(r.path("place").path("id").asText()))) {
                return null;
            }
        }
        return out;
    }

    /** Hạng theo thứ tự mới; nơi ở hạng 1 dùng tính tiền. */
    private ArrayNode reorder(JsonNode current, List<UUID> wanted, Map<UUID, Place> active) {
        ArrayNode out = json.createArrayNode();
        List<UUID> known = ChoiceLists.ids(current);
        for (UUID id : wanted) {
            int at = known.indexOf(id);
            ObjectNode choice = at >= 0 ? current.get(at).deepCopy() : json.createObjectNode();
            if (at < 0) {
                choice.set("place", json.valueToTree(PlaceResponse.forStorage(active.get(id))));
                choice.putObject("distance").putNull("meters").put("status", "unknown");
            }
            choice.put("rank", out.size() + 1).put("isUsedForCost", out.isEmpty());
            out.add(choice);
        }
        return out;
    }

    private static ObjectNode stayOf(ArrayNode stays, UUID destinationId) {
        for (JsonNode s : stays) {
            if (destinationId.toString().equals(s.path("destinationId").asText())) {
                return (ObjectNode) s;
            }
        }
        return null;
    }

    private static FieldErrorItem notAllowed(String field) {
        return new FieldErrorItem(field, ErrorCode.ITINERARY_PLACE_NOT_ALLOWED.name(),
                ErrorCode.ITINERARY_PLACE_NOT_ALLOWED.messageVi());
    }

    private ArrayNode read(String value) {
        try {
            return (ArrayNode) json.readTree(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("corrupt itinerary choices", e);
        }
    }

    private String write(JsonNode value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot serialize itinerary choices", e);
        }
    }
}
