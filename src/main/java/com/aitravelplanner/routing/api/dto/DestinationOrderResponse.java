package com.aitravelplanner.routing.api.dto;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.routing.application.DestinationOrderService;
import com.aitravelplanner.routing.domain.DestinationOrderPlanner;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** {@code DestinationOrderSuggestion} — {@code route-api.md} v0.3 §3.2; luôn trả đủ field, kể cả {@code null}. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record DestinationOrderResponse(String status, TransportMode intercityTransport, List<UUID> inputOrder,
                                       List<UUID> suggestedOrder, Integer inputTotalTravelMinutes,
                                       Integer suggestedTotalTravelMinutes, List<DestinationLeg> inputLegs,
                                       List<DestinationLeg> suggestedLegs, Source source) {

    /** {@code DestinationLeg}; {@code travelMinutes} là {@code null} khi chưa có dữ liệu, không thay bằng 0. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record DestinationLeg(UUID fromDestinationId, UUID toDestinationId, Integer travelMinutes) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Source(String name, boolean isEstimate, Instant updatedAt) {
    }

    public static DestinationOrderResponse from(DestinationOrderService.Suggestion s) {
        return new DestinationOrderResponse(s.sufficient() ? "suggested" : "insufficient_data",
                s.intercityTransport(), s.inputOrder(), s.suggestedOrder(), s.inputTotalTravelMinutes(),
                s.suggestedTotalTravelMinutes(), legs(s.inputLegs()), legs(s.suggestedLegs()),
                new Source(DestinationOrderService.SOURCE_NAME, true, s.sourceUpdatedAt()));
    }

    private static List<DestinationLeg> legs(List<DestinationOrderPlanner.Leg> legs) {
        return legs == null ? null
                : legs.stream().map(l -> new DestinationLeg(l.from(), l.to(), l.minutes())).toList();
    }
}
