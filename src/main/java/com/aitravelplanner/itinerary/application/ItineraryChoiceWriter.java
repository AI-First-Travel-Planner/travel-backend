package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.itinerary.domain.ChoiceLists;
import com.aitravelplanner.itinerary.persistence.ItineraryDayEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryEntity;
import com.aitravelplanner.place.api.dto.PlaceResponse;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.domain.DiningChoices;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Đổi quán của ngày và nơi ở của điểm đến trong một lần lưu lịch trình ({@code itinerary-api.md} §2.8, TASK-078). Chỉ sửa
 * entity; bên gọi giữ khoá, kiểm {@code version} và lưu. Có lỗi ⇒ ném trước khi sửa entity nào.
 */
@Component
class ItineraryChoiceWriter {

    private final ObjectMapper json;

    ItineraryChoiceWriter(ObjectMapper json) {
        this.json = json;
    }

    /**
     * @param dining  danh sách mới của từng ngày, theo hạng; ngày vắng mặt ⇒ giữ nguyên
     * @param lodging danh sách mới của từng điểm đến, theo hạng
     */
    void apply(Map<LocalDate, List<UUID>> dining, Map<UUID, List<UUID>> lodging, ItineraryEntity itinerary,
               List<ItineraryDayEntity> days, Map<UUID, Place> active) {
        List<FieldErrorItem> errors = new ArrayList<>();
        List<Runnable> writes = new ArrayList<>();
        for (int i = 0; i < days.size(); i++) {
            ItineraryDayEntity day = days.get(i);
            List<UUID> wanted = dining.get(day.getDayDate());
            if (wanted == null) {
                continue;
            }
            ArrayNode current = read(day.getDiningOptions());
            if (!ChoiceLists.isAllowed(wanted, ChoiceLists.ids(current), active, PlaceType.DINING,
                    day.getDestinationId())) {
                errors.add(notAllowed("days[" + i + "].diningPlaceIds"));
                continue;
            }
            String updated = write(reorder(current, wanted, active, false));
            writes.add(() -> day.replaceDiningOptions(updated));
        }
        ArrayNode stays = read(itinerary.getLodgingOptions());
        lodging.forEach((destinationId, wanted) -> {
            ObjectNode stay = stayOf(stays, destinationId);
            if (stay == null || !ChoiceLists.isAllowed(wanted, ChoiceLists.ids(stay.path("choices")), active,
                    PlaceType.LODGING, destinationId)) {
                errors.add(notAllowed("lodgingOptions"));
                return;
            }
            stay.set("choices", reorder(stay.path("choices"), wanted, active, true));
        });
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.ITINERARY_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
        writes.forEach(Runnable::run);
        if (!lodging.isEmpty()) {
            itinerary.replaceLodgingOptions(write(stays));
        }
    }

    /** Hạng theo thứ tự mới. Tính tiền: nơi ở hạng 1; quán ăn đầu tiên, không tính quán cà phê (TASK-043 Q6). */
    private ArrayNode reorder(JsonNode current, List<UUID> wanted, Map<UUID, Place> active, boolean lodging) {
        ArrayNode out = json.createArrayNode();
        List<UUID> known = ChoiceLists.ids(current);
        boolean costed = false;
        for (UUID id : wanted) {
            int at = known.indexOf(id);
            ObjectNode choice = at >= 0 ? current.get(at).deepCopy() : json.createObjectNode();
            if (at < 0) {
                choice.set("place", json.valueToTree(PlaceResponse.from(active.get(id))));
                if (lodging) {
                    choice.putObject("distance").putNull("meters").put("status", "unknown");
                }
            }
            if (!lodging) {
                // diningPlaceIds chưa chia bữa: lưu như dòng cũ, lúc đọc suy ra bữa theo thứ tự (TASK-080 §6).
                choice.remove(List.of("meal", "isSelected"));
            }
            boolean uses = !costed && (lodging || !DiningChoices.isCafe(choice.path("place").path("name").asText(null)));
            costed |= uses;
            choice.put("rank", out.size() + 1).put("isUsedForCost", uses);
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
