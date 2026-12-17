package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.common.api.json.StrictString;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

/** Body {@code POST /community/reports} ({@code community-api.md} §2.4). Sai kiểu JSON ⇒ {@code 400}. */
public record ReportRequest(
        @JsonDeserialize(using = StrictString.class) String targetType,
        @JsonDeserialize(using = StrictString.class) String targetId,
        @JsonDeserialize(using = StrictString.class) String reason) {
}
