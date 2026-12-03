package com.aitravelplanner.social.api.controller;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.itinerary.application.PlaceService;
import com.aitravelplanner.itinerary.application.RecommendationLogService;
import com.aitravelplanner.itinerary.domain.RecommendationType;
import com.aitravelplanner.itinerary.persistence.PlaceEntity;
import com.aitravelplanner.social.api.dto.LivePlaceResponse;
import com.aitravelplanner.social.api.dto.PlaceRecommendationResponse;
import com.aitravelplanner.trip.application.DestinationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Gợi ý = địa điểm thật của điểm đến theo loại, điểm đánh giá cao trước. Chưa có mô hình xếp hạng cá nhân
 * ⇒ không trả relevanceScore/lý do giả. API-16 → 19 ghi một dòng {@code recommendation_log} (đọc qua API-20/21).
 */
@RestController
@RequestMapping(ApiPaths.RECOMMENDATIONS)
@Validated
@Tag(name = "Recommendations", description = "Địa điểm, quán ăn, chỗ ở, di chuyển theo điểm đến; địa điểm quanh vị trí")
public class RecommendationController {

    static final List<String> SIGHTS = List.of("ATTRACTION", "ACTIVITY");
    static final List<String> FOOD = List.of("RESTAURANT");
    static final List<String> STAY = List.of("ACCOMMODATION");
    static final List<String> TRANSPORT = List.of("TRANSPORT");

    private final PlaceService placeService;
    private final DestinationService destinationService;
    private final RecommendationLogService logService;

    public RecommendationController(PlaceService placeService, DestinationService destinationService,
                                    RecommendationLogService logService) {
        this.placeService = placeService;
        this.destinationService = destinationService;
        this.logService = logService;
    }

    @GetMapping("/places")
    @Operation(summary = "API-16: Điểm tham quan / hoạt động")
    public ApiResponse<List<PlaceRecommendationResponse>> getPlaceRecommendations(
            @CurrentAccount AccountRef account,
            @RequestParam UUID destinationId, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return top(account, RecommendationType.PLACE, destinationId, SIGHTS, page, size);
    }

    @GetMapping("/restaurants")
    @Operation(summary = "API-17: Quán ăn")
    public ApiResponse<List<PlaceRecommendationResponse>> getRestaurantRecommendations(
            @CurrentAccount AccountRef account,
            @RequestParam UUID destinationId, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return top(account, RecommendationType.RESTAURANT, destinationId, FOOD, page, size);
    }

    @GetMapping("/hotels")
    @Operation(summary = "API-18: Chỗ ở")
    public ApiResponse<List<PlaceRecommendationResponse>> getHotelRecommendations(
            @CurrentAccount AccountRef account,
            @RequestParam UUID destinationId, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return top(account, RecommendationType.HOTEL, destinationId, STAY, page, size);
    }

    @GetMapping("/transports")
    @Operation(summary = "API-19: Phương tiện / điểm di chuyển")
    public ApiResponse<List<PlaceRecommendationResponse>> getTransportRecommendations(
            @CurrentAccount AccountRef account,
            @RequestParam UUID destinationId, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return top(account, RecommendationType.TRANSPORT, destinationId, TRANSPORT, page, size);
    }

    /**
     * API-33. Không lưu toạ độ, cũng không ghi {@code recommendation_log}: danh sách địa điểm gần người dùng kèm thời
     * điểm chính là lịch sử vị trí (rule 04, {@code 00-authority} §D).
     */
    @GetMapping("/live")
    @Operation(summary = "API-33: Địa điểm quanh toạ độ người dùng gửi (gần trước; không lưu vị trí)")
    public ApiResponse<LivePlaceResponse> getLiveRecommendations(
            @RequestParam @DecimalMin("-90") @DecimalMax("90") double lat,
            @RequestParam @DecimalMin("-180") @DecimalMax("180") double lng,
            @RequestParam(defaultValue = "1500") @Min(1) @Max(50000) int radius,
            @RequestParam(defaultValue = "5") @Min(1) @Max(50) int limit) {
        return ApiResponse.ok(new LivePlaceResponse(placeService.findNearby(lat, lng, radius, limit, null).stream()
                .map(n -> new LivePlaceResponse.Item(n.place().getId(), n.place().getName(), n.distanceMeters(),
                        n.place().getEstimatedCost()))
                .toList()));
    }

    private ApiResponse<List<PlaceRecommendationResponse>> top(AccountRef account, RecommendationType type,
                                                              UUID destinationId, List<String> types, int page,
                                                              int size) {
        long started = System.currentTimeMillis();
        boolean exists = destinationService.all().stream().anyMatch(d -> d.id().equals(destinationId));
        if (!exists) {
            throw new ApiException(ErrorCode.PLACE_DESTINATION_NOT_FOUND);
        }
        Page<PlaceEntity> places = placeService.topPlacesByTypes(destinationId, types, PageRequest.of(page, size));
        List<PlaceRecommendationResponse> items = places.getContent().stream()
                .map(RecommendationController::toResponse).toList();

        Map<String, Object> request = new LinkedHashMap<>();
        request.put("destinationId", destinationId);
        request.put("placeTypes", types);
        request.put("page", page);
        request.put("size", size);
        logService.record(account.id(), null, type, request,
                Map.of("placeIds", items.stream().map(PlaceRecommendationResponse::id).toList()),
                System.currentTimeMillis() - started);

        return ApiResponse.page(items, new ApiResponse.Pagination(size, page * size, places.getTotalElements()));
    }

    private static PlaceRecommendationResponse toResponse(PlaceEntity p) {
        return new PlaceRecommendationResponse(p.getId(), p.getName(), p.getType(), p.getRating(), p.getAddress(),
                p.getLatitude(), p.getLongitude(), p.getEstimatedCost(), p.getAvgVisitMinutes(), p.getOpeningHours(),
                p.getProviderUrl());
    }
}
