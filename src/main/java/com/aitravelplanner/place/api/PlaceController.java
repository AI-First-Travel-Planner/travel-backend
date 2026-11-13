package com.aitravelplanner.place.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.place.api.dto.PlaceResponse;
import com.aitravelplanner.place.application.PlaceService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** {@code place-api.md} v0.1 §2.1. Cần tài khoản ATP (guard chung của {@code /api/app}). */
@RestController
public class PlaceController {

    private final PlaceService places;

    public PlaceController(PlaceService places) {
        this.places = places;
    }

    /** Tham số nhận dạng chuỗi: mọi giá trị sai ⇒ {@code 422 PLACE_QUERY_INVALID} (không rơi về {@code 400}). */
    @GetMapping(ApiPaths.PLACE_DESTINATION_PLACES)
    public ApiResponse<List<PlaceResponse>> search(@PathVariable String destinationId,
                                                   @RequestParam(required = false) String type,
                                                   @RequestParam(required = false) String q,
                                                   @RequestParam(required = false) String limit,
                                                   @RequestParam(required = false) String offset) {
        PlaceService.Page page = places.search(destinationId, type, q, limit, offset);
        return ApiResponse.page(page.items().stream().map(PlaceResponse::from).toList(),
                new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }
}
