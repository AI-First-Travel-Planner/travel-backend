package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.DiningChoices.Meal;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Danh sách {@code DiningOption} đã lưu ({@code itinerary-api.md} §3.7 v0.13) — hàm thuần trên JSON, dùng chung cho
 * lịch đã chọn và danh sách phương án (TASK-080 §6 "Dữ liệu cũ").
 */
public final class DiningRows {

    private DiningRows() {
    }

    /**
     * Dòng lưu trước v0.13 (thiếu {@code meal}) ⇒ suy ra: quán ăn thứ nhất là trưa, thứ hai là tối, thứ ba trở đi là dự
     * phòng trưa rồi tối; cà phê giữ thứ tự, 2 dòng đầu đang chọn; dòng đầu mỗi bữa đang chọn. Dòng đã có {@code meal}
     * giữ nguyên. Không sửa {@code rows}.
     */
    public static ArrayNode normalize(JsonNode rows) {
        ArrayNode out = JsonNodeFactory.instance.arrayNode();
        if (rows == null || !rows.isArray()) {
            return out;
        }
        boolean legacy = false;
        for (JsonNode r : rows) {
            legacy |= Meal.from(r.path("meal").asText(null)) == null;
        }
        if (!legacy) {
            return rows.deepCopy();
        }
        List<JsonNode> restaurants = new ArrayList<>();
        List<JsonNode> cafes = new ArrayList<>();
        for (JsonNode r : rows) {
            (DiningChoices.isCafe(r.path("place").path("name").asText(null)) ? cafes : restaurants).add(r);
        }
        List<JsonNode> lunch = new ArrayList<>();
        List<JsonNode> dinner = new ArrayList<>();
        for (int k = 0; k < restaurants.size(); k++) {
            (k % 2 == 0 ? lunch : dinner).add(restaurants.get(k));
        }
        append(out, Meal.LUNCH, lunch, 1);
        append(out, Meal.DINNER, dinner, 1);
        append(out, Meal.CAFE, cafes, DiningChoices.CAFE_SELECTED);
        return out;
    }

    private static void append(ArrayNode out, Meal meal, List<JsonNode> rows, int selected) {
        for (int k = 0; k < rows.size(); k++) {
            boolean isSelected = k < selected;
            ObjectNode c = out.addObject();
            c.put("meal", meal.value());
            c.put("rank", k + 1);
            c.put("isSelected", isSelected);
            c.set("place", rows.get(k).path("place").deepCopy());
            c.put("isUsedForCost", isSelected && meal != Meal.CAFE);
        }
    }

    /** {@code place.id} của quán đang chọn ở bữa {@code meal}; không có ⇒ {@code null}. */
    public static UUID selected(JsonNode normalized, Meal meal) {
        for (JsonNode r : normalized) {
            if (meal.value().equals(r.path("meal").asText(null)) && r.path("isSelected").asBoolean(false)) {
                String id = r.path("place").path("id").asText(null);
                return id == null ? null : UUID.fromString(id);
            }
        }
        return null;
    }
}
