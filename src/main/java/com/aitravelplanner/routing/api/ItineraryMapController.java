package com.aitravelplanner.routing.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.routing.api.dto.ItineraryMapResponse;
import com.aitravelplanner.routing.application.ItineraryMapService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** {@code route-api.md} v0.1 §2.1 — dữ liệu bản đồ của lịch trình đã lưu (TASK-032). */
@RestController
public class ItineraryMapController {

    private final ItineraryMapService maps;

    public ItineraryMapController(ItineraryMapService maps) {
        this.maps = maps;
    }

    @GetMapping(ApiPaths.ROUTING_TRIP_ITINERARY_MAP)
    public ApiResponse<ItineraryMapResponse> map(@CurrentAccount AccountRef account, @PathVariable String tripId,
                                                 @RequestParam(required = false) String date) {
        return ApiResponse.ok(ItineraryMapResponse.from(maps.map(account, tripId, date)));
    }
}
