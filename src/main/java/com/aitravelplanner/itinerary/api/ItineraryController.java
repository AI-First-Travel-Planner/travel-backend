package com.aitravelplanner.itinerary.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.idempotency.IdempotentExecution;
import com.aitravelplanner.itinerary.api.dto.ActivitiesUpdateRequest;
import com.aitravelplanner.itinerary.api.dto.ItineraryResponse;
import com.aitravelplanner.itinerary.api.dto.OptimizationRequest;
import com.aitravelplanner.itinerary.api.dto.OptimizationResponse;
import com.aitravelplanner.itinerary.api.dto.PinRequest;
import com.aitravelplanner.itinerary.api.dto.SelectionRequest;
import com.aitravelplanner.itinerary.application.ItineraryEditService;
import com.aitravelplanner.itinerary.application.ItineraryOptimizationService;
import com.aitravelplanner.itinerary.application.ItineraryPinService;
import com.aitravelplanner.itinerary.application.ItineraryService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** {@code itinerary-api.md} §2.6–2.10. Mọi endpoint cần tài khoản ATP (guard chung {@code /api/app}). */
@RestController
public class ItineraryController {

    private final ItineraryService itineraries;
    private final ItineraryEditService edits;
    private final ItineraryPinService pins;
    private final ItineraryOptimizationService optimizations;
    private final IdempotentExecution idempotent;

    public ItineraryController(ItineraryService itineraries, ItineraryEditService edits,
                               ItineraryPinService pins, ItineraryOptimizationService optimizations,
                               IdempotentExecution idempotent) {
        this.itineraries = itineraries;
        this.edits = edits;
        this.pins = pins;
        this.optimizations = optimizations;
        this.idempotent = idempotent;
    }

    /** {@code 201} chọn mới hoặc thay lịch trình; {@code 200} đã chọn đúng phương án này. Chốt key cùng giao dịch. */
    @PostMapping(ApiPaths.ITINERARY_TRIP_SELECTION)
    @Idempotent
    public ResponseEntity<ApiResponse<ItineraryResponse>> select(@CurrentAccount AccountRef account,
                                                                 @PathVariable String tripId,
                                                                 @Valid @RequestBody SelectionRequest body) {
        return idempotent.runEntity(() -> {
            ItineraryService.Selection s = itineraries.select(account, tripId, body.jobId(), body.optionId());
            return ResponseEntity.status(s.created() ? HttpStatus.CREATED : HttpStatus.OK)
                    .body(ApiResponse.ok(ItineraryResponse.from(s.itinerary())));
        });
    }

    @GetMapping(ApiPaths.ITINERARY_TRIP_ITINERARY)
    public ApiResponse<ItineraryResponse> get(@CurrentAccount AccountRef account, @PathVariable String tripId) {
        return ApiResponse.ok(ItineraryResponse.from(itineraries.get(account, tripId)));
    }

    /** Lưu sửa tay; PUT tự idempotent nhờ {@code version}, không nhận {@code Idempotency-Key}. */
    @PutMapping(ApiPaths.ITINERARY_TRIP_ACTIVITIES)
    public ApiResponse<ItineraryResponse> saveActivities(@CurrentAccount AccountRef account,
                                                         @PathVariable String tripId,
                                                         @Valid @RequestBody ActivitiesUpdateRequest body) {
        return ApiResponse.ok(ItineraryResponse.from(
                edits.saveActivities(account, tripId, body.version(),
                new ItineraryEditService.Edits(body.toEdits(), body.toDining(), body.toLodging(), body.validUntil()))));
    }

    @PatchMapping(value = ApiPaths.ITINERARY_TRIP_ACTIVITY, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<ItineraryResponse> setPinned(@CurrentAccount AccountRef account,
                                                     @PathVariable String tripId,
                                                     @PathVariable String activityId,
                                                     @Valid @RequestBody PinRequest body) {
        return ApiResponse.ok(ItineraryResponse.from(
                pins.setPinned(account, tripId, activityId, body.version(), body.isPinned())));
    }

    /** Xem trước sắp lại cho bớt thời gian đi đường; không ghi gì nên không nhận {@code Idempotency-Key} (§2.10). */
    @PostMapping(ApiPaths.ITINERARY_TRIP_OPTIMIZATIONS)
    public ApiResponse<OptimizationResponse> previewOptimization(@CurrentAccount AccountRef account,
                                                                 @PathVariable String tripId,
                                                                 @Valid @RequestBody OptimizationRequest body) {
        return ApiResponse.ok(OptimizationResponse.from(body.version(), body.goal(),
                optimizations.preview(account, tripId, body.version())));
    }
}
