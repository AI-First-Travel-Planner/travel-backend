package com.aitravelplanner.itinerary.api.controller;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.itinerary.api.dto.DelayAlertRequest;
import com.aitravelplanner.itinerary.api.dto.DelayAlertResponse;
import com.aitravelplanner.itinerary.api.dto.NearbySuggestionsRequest;
import com.aitravelplanner.itinerary.api.dto.NearbySuggestionsResponse;
import com.aitravelplanner.itinerary.api.dto.WeatherAdaptationRequest;
import com.aitravelplanner.itinerary.application.ItineraryService;
import com.aitravelplanner.itinerary.application.ItineraryView;
import com.aitravelplanner.itinerary.application.PlaceService;
import com.aitravelplanner.itinerary.domain.DelayRiskAssessor;
import com.aitravelplanner.itinerary.persistence.ItineraryEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import com.aitravelplanner.itinerary.persistence.PlaceEntity;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Trip;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Hỗ trợ trong chuyến (API-30, 31, 34). Toạ độ người dùng gửi chỉ dùng trong lần gọi — không lưu, không log
 * (rule 04, {@code 00-authority} §D). Phần cần AI/nguồn ngoài mà chưa có ⇒ 501, không trả dữ liệu đoán.
 */
@RestController
@Validated
@Tag(name = "Travel Assist", description = "Thời tiết, nguy cơ trễ, gợi ý gần vị trí")
public class TravelAssistController {

    static final int DEFAULT_RADIUS_METERS = 1500;
    static final int NEARBY_LIMIT = 5;

    private final ItineraryRepository itineraryRepository;
    private final ItineraryService itineraryService;
    private final TripService tripService;
    private final PlaceService placeService;

    public TravelAssistController(ItineraryRepository itineraryRepository, ItineraryService itineraryService,
                                  TripService tripService,
                                  @Qualifier("itineraryPlaceService") PlaceService placeService) {
        this.itineraryRepository = itineraryRepository;
        this.itineraryService = itineraryService;
        this.tripService = tripService;
        this.placeService = placeService;
    }

    @PostMapping(ApiPaths.AI + "/weather-adaptation")
    @Operation(summary = "API-30: Đề xuất đổi lịch theo thời tiết client gửi — 501, địa điểm chưa có thuộc tính "
            + "trong nhà/ngoài trời để biết hoạt động nào bị ảnh hưởng")
    public ApiResponse<Map<String, Object>> weatherAdaptation(@CurrentAccount AccountRef account,
                                                              @Valid @RequestBody WeatherAdaptationRequest request) {
        loadOwnedItinerary(account, request.itineraryId());
        throw new ApiException(ErrorCode.COMMON_NOT_IMPLEMENTED);
    }

    @PostMapping(ApiPaths.AI + "/delay-alert")
    @Operation(summary = "API-31: Nguy cơ trễ từ thời điểm + vị trí người dùng gửi (HIGH · NONE · UNKNOWN); "
            + "không lưu vị trí")
    public ApiResponse<DelayAlertResponse> delayAlert(@CurrentAccount AccountRef account,
                                                      @Valid @RequestBody DelayAlertRequest request) {
        ItineraryView view = loadOwnedItinerary(account, request.itineraryId());
        LocalDateTime local = request.now().atZoneSameInstant(ZoneId.of(view.timezone())).toLocalDateTime();
        List<DelayRiskAssessor.Stop> stops = view.days().stream()
                .filter(d -> local.toLocalDate().equals(d.date()))
                .flatMap(d -> d.activities().stream())
                .map(a -> {
                    Double lat = a.place() == null || a.place().coordinates() == null
                            || a.place().coordinates().lat() == null ? null
                            : a.place().coordinates().lat().doubleValue();
                    Double lng = a.place() == null || a.place().coordinates() == null
                            || a.place().coordinates().lng() == null ? null
                            : a.place().coordinates().lng().doubleValue();
                    return new DelayRiskAssessor.Stop(
                            a.place() == null ? "hoạt động" : a.place().name(),
                            a.startTime(), a.endTime(), lat, lng);
                })
                .toList();
        DelayRiskAssessor.Result result = DelayRiskAssessor.assess(stops, local.toLocalTime(),
                request.location().latitude(), request.location().longitude());
        return ApiResponse.ok(new DelayAlertResponse(request.itineraryId(), result.risk().name(),
                result.estimatedDelayMinutes(), result.suggestedActions()));
    }

    @PostMapping(ApiPaths.AI + "/nearby-suggestions")
    @Operation(summary = "API-34: Địa điểm gần vị trí người dùng gửi (gần trước; lọc theo chuyến nếu có tripId). "
            + "context chưa được diễn giải; không lưu vị trí")
    public ApiResponse<NearbySuggestionsResponse> nearbySuggestions(
            @CurrentAccount AccountRef account, @Valid @RequestBody NearbySuggestionsRequest request) {
        List<UUID> destinationIds = null;
        if (request.tripId() != null) {
            destinationIds = tripService.get(account, request.tripId().toString()).destinations().stream()
                    .map(Trip.Stop::destinationId)
                    .toList();
        }
        int radius = request.radiusMeters() == null ? DEFAULT_RADIUS_METERS : request.radiusMeters();
        return ApiResponse.ok(new NearbySuggestionsResponse(placeService.findNearby(request.latitude(),
                        request.longitude(), radius, NEARBY_LIMIT, destinationIds).stream()
                .map(n -> new NearbySuggestionsResponse.Suggestion(n.place().getId(), reasonOf(n.place(),
                        n.distanceMeters()), n.distanceMeters()))
                .toList()));
    }

    private ItineraryView loadOwnedItinerary(AccountRef account, UUID itineraryId) {
        ItineraryEntity entity = itineraryRepository.findById(itineraryId)
                .orElseThrow(() -> new ApiException(ErrorCode.ITINERARY_NOT_FOUND));
        try {
            return itineraryService.get(account, entity.getTripId().toString());
        } catch (ApiException e) {
            throw new ApiException(ErrorCode.ITINERARY_NOT_FOUND);
        }
    }

    private static String reasonOf(PlaceEntity place, int distanceMeters) {
        return place.getName() + " cách bạn khoảng " + distanceMeters + " m (đường chim bay).";
    }
}
