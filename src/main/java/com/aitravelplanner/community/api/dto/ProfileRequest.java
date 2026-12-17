package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.common.api.json.StrictString;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

/** Body {@code PUT /community/me/profile} ({@code community-api.md} §2.1). Sai kiểu JSON ⇒ {@code 400}. */
public record ProfileRequest(
        @JsonDeserialize(using = StrictString.class) String displayName,
        @JsonDeserialize(using = StrictString.class) String username,
        @JsonDeserialize(using = StrictString.class) String bio,
        @JsonDeserialize(using = StrictString.class) String profileVisibility) {
}
