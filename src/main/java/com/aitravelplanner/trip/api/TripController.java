package com.aitravelplanner.trip.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.idempotency.IdempotentExecution;
import com.aitravelplanner.common.security.AuthenticatedIdentity;
import com.aitravelplanner.trip.api.dto.DestinationResponse;
import com.aitravelplanner.trip.api.dto.TripRequest;
import com.aitravelplanner.trip.api.dto.TripDeletedResponse;
import com.aitravelplanner.trip.api.dto.TripPatchRequest;
import com.aitravelplanner.trip.api.dto.TripResponse;
import com.aitravelplanner.trip.api.dto.TripSummaryResponse;
import com.aitravelplanner.trip.application.DestinationPhotoService;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.MemberRole;
import com.aitravelplanner.trip.domain.Trip;
import com.aitravelplanner.trip.persistence.TripMemberStore;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** {@code trip-api.md} v0.1 §2.1 → §2.6. Mọi endpoint cần tài khoản ATP (guard chung của {@code /api/app}). */
@RestController
public class TripController {

    /** {@code trip-api.md} §2.5. Content-Type khác ⇒ {@code 400 COMMON_BAD_REQUEST} (handler chung). */
    static final String MERGE_PATCH_JSON = "application/merge-patch+json";

    private static final TripMemberStore.Membership OWNER_ALONE =
            new TripMemberStore.Membership(MemberRole.OWNER, 1);

    private final DestinationService destinations;
    private final DestinationPhotoService destinationPhotos;
    private final TripService trips;
    private final IdempotentExecution idempotent;

    public TripController(DestinationService destinations, DestinationPhotoService destinationPhotos,
                          TripService trips, IdempotentExecution idempotent) {
        this.destinations = destinations;
        this.destinationPhotos = destinationPhotos;
        this.trips = trips;
        this.idempotent = idempotent;
    }

    /** {@code limit}/{@code offset} ngoài khoảng ⇒ {@code 422 COMMON_VALIDATION_FAILED} (TASK-005 §11). */
    @GetMapping(ApiPaths.TRIP_DESTINATIONS)
    public ApiResponse<List<DestinationResponse>> destinations(
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        DestinationService.Page page = destinations.page(limit, offset);
        Map<UUID, List<DestinationPhotoService.SignedPhoto>> photos = destinationPhotos.byDestination();
        return ApiResponse.page(page.items().stream()
                        .map(d -> DestinationResponse.from(d, photos.getOrDefault(d.id(), List.of()))).toList(),
                new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }

    @PostMapping(ApiPaths.TRIP_TRIPS)
    @Idempotent
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<TripResponse> create(@CurrentAccount AccountRef account, @RequestBody TripRequest body) {
        // Lưu chuyến đi và chốt Idempotency-Key trong cùng một giao dịch (BUG-003).
        return idempotent.run(HttpStatus.CREATED,
                () -> ApiResponse.ok(TripResponse.from(trips.create(account, body.toInput()), OWNER_ALONE)));
    }

    /** {@code limit}/{@code offset} ngoài khoảng ⇒ {@code 422 COMMON_VALIDATION_FAILED} (TASK-006 §11). */
    @GetMapping(ApiPaths.TRIP_TRIPS)
    public ApiResponse<List<TripSummaryResponse>> list(
            @CurrentAccount AccountRef account,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        TripService.Page page = trips.list(account, limit, offset);
        java.util.Map<UUID, com.aitravelplanner.trip.domain.PlanningSummary> planning = trips.planningOfAll(page.items());
        Map<UUID, TripMemberStore.Membership> memberships = trips.memberships(account,
                page.items().stream().map(Trip::id).toList());
        java.util.Set<UUID> withItinerary = trips.withItinerary(page.items());
        return ApiResponse.page(page.items().stream()
                        .filter(t -> memberships.containsKey(t.id())) // vừa rời chuyến giữa hai lần đọc
                        .map(t -> TripSummaryResponse.from(t, planning.get(t.id()), withItinerary.contains(t.id()),
                                memberships.get(t.id())))
                        .toList(),
                new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }

    /** {@code tripId} nhận dạng chuỗi để id hỏng cũng ra {@code 404 TRIP_NOT_FOUND}, không phải {@code 400}. */
    @GetMapping(ApiPaths.TRIP_TRIP_BY_ID)
    public ApiResponse<TripResponse> get(@CurrentAccount AccountRef account, @PathVariable String tripId) {
        Trip trip = trips.get(account, tripId);
        return ApiResponse.ok(TripResponse.from(trip, trips.planningOf(trip.id()), trips.hasItinerary(trip.id()),
                trips.membershipOf(account, trip.id())));
    }

    /**
     * Body đọc thành cây JSON để phân biệt field vắng với {@code null} (merge-patch). Không có {@code Idempotency-Key}:
     * gửi lại cùng {@code version} cũ ⇒ {@code 409} (§2.5).
     */
    @PatchMapping(value = ApiPaths.TRIP_TRIP_BY_ID, consumes = MERGE_PATCH_JSON)
    public ApiResponse<TripResponse> update(@CurrentAccount AccountRef account, @PathVariable String tripId,
                                            @RequestBody JsonNode body) {
        Trip trip = trips.update(account, tripId, TripPatchRequest.parse(body));
        return ApiResponse.ok(TripResponse.from(trip, trips.planningOf(trip.id()), trips.hasItinerary(trip.id()),
                trips.membershipOf(account, trip.id())));
    }

    /** Không có {@code Idempotency-Key}: gọi lại ⇒ {@code 404 TRIP_NOT_FOUND}, App coi là đã xoá (§2.6). */
    @DeleteMapping(ApiPaths.TRIP_TRIP_BY_ID)
    public ApiResponse<TripDeletedResponse> delete(@CurrentAccount AccountRef account,
                                                   @AuthenticationPrincipal AuthenticatedIdentity identity,
                                                   @PathVariable String tripId) {
        Instant deletedAt = trips.delete(account, identity.subject(), tripId);
        return ApiResponse.ok(new TripDeletedResponse(UUID.fromString(tripId), deletedAt));
    }
}
