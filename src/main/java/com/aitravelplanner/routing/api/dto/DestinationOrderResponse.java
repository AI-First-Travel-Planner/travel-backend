package com.aitravelplanner.routing.api.dto;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.routing.application.DestinationOrderService;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** {@code DestinationOrderSuggestion} — {@code route-api.md} v0.2 §3.2; luôn trả đủ field, kể cả {@code null}. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record DestinationOrderResponse(String status, TransportMode intercityTransport, List<UUID> inputOrder,
                                       List<UUID> suggestedOrder, Integer inputTotalTravelMinutes,
                                       Integer suggestedTotalTravelMinutes, Source source) {

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Source(String name, boolean isEstimate, Instant updatedAt) {
    }

    public static DestinationOrderResponse from(DestinationOrderService.Suggestion s) {
        return new DestinationOrderResponse(s.sufficient() ? "suggested" : "insufficient_data",
                s.intercityTransport(), s.inputOrder(), s.suggestedOrder(), s.inputTotalTravelMinutes(),
                s.suggestedTotalTravelMinutes(),
                new Source(DestinationOrderService.SOURCE_NAME, true, s.sourceUpdatedAt()));
    }
}
