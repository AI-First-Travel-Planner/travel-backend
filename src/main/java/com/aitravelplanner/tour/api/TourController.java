package com.aitravelplanner.tour.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.tour.api.dto.TourResponses;
import com.aitravelplanner.tour.application.TourService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** {@code tour-api.md} v0.1 (TASK-218). */
@RestController
public class TourController {

    private final TourService tours;

    public TourController(TourService tours) {
        this.tours = tours;
    }

    @GetMapping(ApiPaths.TOUR_TOURS)
    public ApiResponse<List<TourResponses.Summary>> list(@RequestParam(required = false) String destinationId,
                                                         @RequestParam(required = false) String q,
                                                         @RequestParam(required = false) String limit,
                                                         @RequestParam(required = false) String offset) {
        TourService.Page page = tours.list(destinationId, q, limit, offset);
        return ApiResponse.page(page.items().stream().map(TourResponses.Summary::from).toList(),
                new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }

    @GetMapping(ApiPaths.TOUR_TOUR)
    public ApiResponse<TourResponses.Detail> detail(@CurrentAccount AccountRef account, @PathVariable String tourId,
                                                    @RequestParam(required = false) String tripId) {
        return ApiResponse.ok(TourResponses.Detail.from(tours.detail(account, tourId, tripId)));
    }
}
