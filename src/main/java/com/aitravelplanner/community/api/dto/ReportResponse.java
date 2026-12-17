package com.aitravelplanner.community.api.dto;

import java.time.Instant;
import java.util.UUID;

/** {@code POST /community/reports} ({@code community-api.md} §2.4). Không có người báo. */
public record ReportResponse(UUID reportId, Instant createdAt) {
}
