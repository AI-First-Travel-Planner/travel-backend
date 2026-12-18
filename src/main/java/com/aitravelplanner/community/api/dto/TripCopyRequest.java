package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.common.api.json.StrictInteger;
import com.aitravelplanner.common.api.json.StrictLong;
import com.aitravelplanner.common.api.json.StrictString;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

/**
 * Body {@code POST /community/shared-trips/{sharedTripId}/copies} ({@code community-api.md} §2.9). Ngày nhận chuỗi để
 * bộ kiểm chuyến đi báo lỗi tại trường; sai kiểu JSON ⇒ {@code 400} như tạo chuyến.
 */
public record TripCopyRequest(@JsonDeserialize(using = StrictString.class) String startDate,
                              @JsonDeserialize(using = StrictLong.class) Long budgetVnd,
                              @JsonDeserialize(using = StrictInteger.class) Integer travelerCount) {
}
