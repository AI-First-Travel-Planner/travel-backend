package com.aitravelplanner.itinerary.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.idempotency.IdempotentExecution;
import com.aitravelplanner.itinerary.api.dto.ActivitiesUpdateRequest;
import com.aitravelplanner.itinerary.api.dto.ActivityPatchRequest;
import com.aitravelplanner.itinerary.api.dto.AddActivityRequest;
import com.aitravelplanner.itinerary.api.dto.BackupSwapRequest;
import com.aitravelplanner.itinerary.api.dto.ItineraryResponse;
import com.aitravelplanner.itinerary.api.dto.ItineraryResultResponse;
import com.aitravelplanner.itinerary.api.dto.OptimizationRequest;
import com.aitravelplanner.itinerary.api.dto.OptimizationResponse;
import com.aitravelplanner.itinerary.api.dto.SelectionRequest;
import com.aitravelplanner.itinerary.application.ItineraryAddService;
import com.aitravelplanner.itinerary.application.ItineraryBackupService;
import com.aitravelplanner.itinerary.application.ItineraryEditService;
import com.aitravelplanner.itinerary.application.ItineraryOptimizationService;
import com.aitravelplanner.itinerary.application.ItineraryPinService;
import com.aitravelplanner.itinerary.application.ItineraryService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** {@code itinerary-api.md} §2.6–2.12. Mọi endpoint cần tài khoản ATP (guard chung {@code /api/app}). */
@RestController
public class ItineraryController {

    private final ItineraryService itineraries;
    private final ItineraryEditService edits;
    private final ItineraryAddService adds;
    private final ItineraryPinService pins;
    private final ItineraryBackupService backups;
    private final ItineraryOptimizationService optimizations;
    private final IdempotentExecution idempotent;

    public ItineraryController(ItineraryService itineraries, ItineraryEditService edits,
                               ItineraryAddService adds,
                               ItineraryPinService pins, ItineraryBackupService backups,
                               ItineraryOptimizationService optimizations, IdempotentExecution idempotent) {
        this.itineraries = itineraries;
        this.edits = edits;
        this.adds = adds;
        this.pins = pins;
        this.backups = backups;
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

    /** Thêm một nơi. Ghi lịch và chốt key trong một giao dịch; chặng của ngày vừa thêm tính sau khi commit. */
    @PostMapping(ApiPaths.ITINERARY_TRIP_ACTIVITIES)
    @Idempotent
    public ResponseEntity<ApiResponse<ItineraryResultResponse>> addActivity(@CurrentAccount AccountRef account,
                                                                            @PathVariable String tripId,
                                                                            @RequestBody AddActivityRequest body) {
        ItineraryAddService.NewPlace place = body.toNewPlace();
        AtomicReference<ItineraryAddService.Added> added = new AtomicReference<>();
        idempotent.runEntity(() -> {
            added.set(adds.add(account, tripId, place));
            return created(added.get());
        });
        return created(adds.withLegs(account, tripId, added.get()));
    }

    private static ResponseEntity<ApiResponse<ItineraryResultResponse>> created(ItineraryAddService.Added added) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(ItineraryResultResponse.from(added)));
    }

    /** Bỏ một dòng "Chưa xếp giờ"; gửi lại với {@code version} cũ ⇒ {@code 409}, không nhận {@code Idempotency-Key}. */
    @DeleteMapping(ApiPaths.ITINERARY_TRIP_UNSCHEDULED_SUGGESTION)
    public ApiResponse<ItineraryResponse> removeSuggestion(@CurrentAccount AccountRef account,
                                                           @PathVariable String tripId,
                                                           @PathVariable String suggestionId,
                                                           @RequestParam(required = false) String version) {
        return ApiResponse.ok(ItineraryResponse.from(
                adds.removeSuggestion(account, tripId, suggestionId, parseVersion(version))));
    }

    private static int parseVersion(String version) {
        try {
            return Integer.parseInt(version);
        } catch (NumberFormatException e) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS,
                    List.of(new FieldErrorItem("version", ErrorCode.COMMON_VALIDATION_FAILED.name(),
                            "Thiếu hoặc không phải số nguyên"))));
        }
    }

    /** Cố định, ghi chú, ngân sách riêng, nơi dự phòng; không tính là sửa tay (§2.9). */
    @PatchMapping(value = ApiPaths.ITINERARY_TRIP_ACTIVITY, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<ItineraryResponse> patchActivity(@CurrentAccount AccountRef account,
                                                     @PathVariable String tripId,
                                                     @PathVariable String activityId,
                                                     @RequestBody ActivityPatchRequest body) {
        return ApiResponse.ok(ItineraryResponse.from(
                pins.patch(account, tripId, activityId, body.toPatch())));
    }

    /** Đổi sang nơi dự phòng; gửi lại với {@code version} cũ ⇒ {@code 409}, không nhận {@code Idempotency-Key} (§2.13). */
    @PostMapping(ApiPaths.ITINERARY_TRIP_BACKUP_SWAP)
    public ApiResponse<ItineraryResponse> swapBackup(@CurrentAccount AccountRef account, @PathVariable String tripId,
                                                     @PathVariable String activityId,
                                                     @RequestBody BackupSwapRequest body) {
        return ApiResponse.ok(ItineraryResponse.from(backups.swap(account, tripId, activityId, body.version())));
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
