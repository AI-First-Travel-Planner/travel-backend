package com.aitravelplanner.itinerary.api.dto;

import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.itinerary.application.ItineraryPinService;
import com.aitravelplanner.itinerary.application.ItineraryPinService.Change;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Body của PATCH hoạt động ({@code itinerary-api.md} §2.9): {@code version} và ít nhất một field để đổi. Vắng là giữ,
 * {@code null} là xoá; riêng {@code isPinned} không nhận {@code null}.
 */
public record ActivityPatchRequest(JsonNode body) {

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public ActivityPatchRequest {
    }

    /** Dạng dữ liệu sai ⇒ {@code 422 COMMON_VALIDATION_FAILED}, gom mọi trường sai. */
    public ItineraryPinService.Patch toPatch() {
        List<FieldErrorItem> errors = new ArrayList<>();
        Integer version = ActivityFields.version(body, errors);
        Boolean pinned = null;
        if (body.has("isPinned")) {
            if (body.get("isPinned").isBoolean()) {
                pinned = body.get("isPinned").booleanValue();
            } else {
                errors.add(ActivityFields.malformed("isPinned", "Không phải true hoặc false"));
            }
        }
        Change<String> note = body.has("note")
                ? new Change<>(ActivityFields.note(body.get("note"), "note", errors)) : null;
        Change<Long> budget = body.has("budgetVnd")
                ? new Change<>(ActivityFields.budget(body.get("budgetVnd"), "budgetVnd", errors)) : null;
        Change<UUID> backup = body.has("backupPlaceId")
                ? new Change<>(ActivityFields.uuid(body.get("backupPlaceId"), "backupPlaceId", errors)) : null;
        if (errors.isEmpty() && pinned == null && note == null && budget == null && backup == null) {
            errors.add(ActivityFields.malformed("isPinned", "Cần ít nhất một trường để đổi"));
        }
        ActivityFields.requireNone(errors);
        return new ItineraryPinService.Patch(version, pinned, note, budget, backup);
    }

    /** Body có thể có ghi chú: không in ra. */
    @Override
    public String toString() {
        return "ActivityPatchRequest[]";
    }
}
