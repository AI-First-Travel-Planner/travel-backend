package com.aitravelplanner.account.api.dto;

import com.aitravelplanner.account.domain.TravelProfile;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.common.domain.TravelStyle;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/** {@code TravelProfile} của {@code account-api.md} §3.2 — luôn trả đủ 6 trường, kể cả khi {@code null}. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record TravelProfileResponse(Integer age, List<Interest> interests, TravelStyle travelStyle,
                                    Long usualBudgetVnd, TransportMode preferredTransport, Instant updatedAt) {

    public static TravelProfileResponse from(TravelProfile p) {
        return new TravelProfileResponse(p.age(), p.interests(), p.travelStyle(), p.usualBudgetVnd(),
                p.preferredTransport(), p.updatedAt());
    }

    @Override
    public String toString() {
        return "TravelProfileResponse[updatedAt=" + updatedAt + "]";
    }
}
