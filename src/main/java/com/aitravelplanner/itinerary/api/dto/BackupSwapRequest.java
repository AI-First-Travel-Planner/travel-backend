package com.aitravelplanner.itinerary.api.dto;

import com.aitravelplanner.common.api.FieldErrorItem;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/** Body {@code POST …/backup-swap} ({@code itinerary-api.md} §2.13): {@code { "version": 3 }}. */
public record BackupSwapRequest(JsonNode body) {

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public BackupSwapRequest {
    }

    /** Thiếu hoặc sai kiểu ⇒ {@code 422 COMMON_VALIDATION_FAILED}. */
    public int version() {
        List<FieldErrorItem> errors = new ArrayList<>();
        Integer version = ActivityFields.version(body, errors);
        ActivityFields.requireNone(errors);
        return version;
    }
}
