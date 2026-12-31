package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.idempotency.IdempotentExecution;
import com.aitravelplanner.community.api.dto.AttachTripRequest;
import com.aitravelplanner.community.api.dto.CheckInEditRequest;
import com.aitravelplanner.community.api.dto.CheckInRequest;
import com.aitravelplanner.community.api.dto.CheckInResponse;
import com.aitravelplanner.community.api.dto.FeedItemResponse;
import com.aitravelplanner.community.api.dto.PlaceSuggestionsRequest;
import com.aitravelplanner.community.api.dto.SavedItemResponse;
import com.aitravelplanner.community.api.dto.TripMemoryResponse;
import com.aitravelplanner.community.application.CheckInPlaceSuggestionService;
import com.aitravelplanner.community.application.CheckInQueryService;
import com.aitravelplanner.community.application.CheckInService;
import com.aitravelplanner.community.application.PostReadService;
import com.aitravelplanner.community.application.SavedCheckInService;
import com.aitravelplanner.community.application.TripMemoryService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** {@code community-api.md} v0.6 §2.10, §2.12, §2.13: bài check-in, gắn chuyến, Kỷ niệm của chuyến, mở một bài theo id, gợi ý
 * nơi, lưu bài. */
@RestController
public class CheckInController {

    private final CheckInService service;
    private final CheckInQueryService queries;
    private final CheckInPlaceSuggestionService suggestions;
    private final PostReadService posts;
    private final SavedCheckInService saved;
    private final TripMemoryService memories;
    private final IdempotentExecution idempotent;

    public CheckInController(CheckInService service, CheckInQueryService queries,
                             CheckInPlaceSuggestionService suggestions, PostReadService posts,
                             SavedCheckInService saved, TripMemoryService memories,
                             IdempotentExecution idempotent) {
        this.service = service;
        this.queries = queries;
        this.suggestions = suggestions;
        this.posts = posts;
        this.saved = saved;
        this.memories = memories;
        this.idempotent = idempotent;
    }

    @PostMapping(ApiPaths.COMMUNITY_CHECKIN_PLACE_SUGGESTIONS)
    public ApiResponse<CheckInPlaceSuggestionService.Result> suggest(@CurrentAccount AccountRef account,
                                                                     @RequestBody PlaceSuggestionsRequest body) {
        return ApiResponse.ok(suggestions.suggest(account, body.location(), body.q(), body.limit()));
    }

    @PostMapping(ApiPaths.COMMUNITY_POSTS)
    @Idempotent(codec = CheckInBodyCodec.class)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CheckInResponse> create(@CurrentAccount AccountRef account, @RequestBody CheckInRequest b) {
        // Ghi bài, giữ ảnh và chốt Idempotency-Key trong cùng một giao dịch (BUG-003).
        return idempotent.run(HttpStatus.CREATED, () -> ApiResponse.ok(CheckInResponse.from(service.create(account,
                new CheckInService.NewFields(b.placeId(), b.mediaIds(), b.story(), b.ratings(), b.costVnd(),
                        b.visibility(), b.visitedOn(), b.location(), b.tripId())))));
    }

    @GetMapping(ApiPaths.COMMUNITY_POST)
    public ApiResponse<FeedItemResponse> open(@CurrentAccount AccountRef account, @PathVariable String postId) {
        return ApiResponse.ok(FeedItemResponse.of(posts.open(account, postId)));
    }

    @PatchMapping(ApiPaths.COMMUNITY_POST)
    public ApiResponse<CheckInResponse> edit(@CurrentAccount AccountRef account, @PathVariable String postId,
                                             @RequestBody CheckInEditRequest b) {
        return ApiResponse.ok(CheckInResponse.from(service.edit(account, postId, new CheckInService.EditFields(
                b.version(), b.story(), b.ratings(), b.costVnd(), b.visibility(), b.mediaIds()))));
    }

    @DeleteMapping(ApiPaths.COMMUNITY_POST)
    public ApiResponse<CheckInResponse.Deleted> delete(@CurrentAccount AccountRef account,
                                                       @PathVariable String postId) {
        return ApiResponse.ok(new CheckInResponse.Deleted(service.delete(account, postId)));
    }

    @PutMapping(ApiPaths.COMMUNITY_POST_TRIP)
    public ApiResponse<CheckInResponse> attachTrip(@CurrentAccount AccountRef account, @PathVariable String postId,
                                                   @RequestBody AttachTripRequest b) {
        return ApiResponse.ok(CheckInResponse.from(service.attachTrip(account, postId, b.tripId())));
    }

    @DeleteMapping(ApiPaths.COMMUNITY_POST_TRIP)
    public ApiResponse<CheckInResponse> detachTrip(@CurrentAccount AccountRef account, @PathVariable String postId) {
        return ApiResponse.ok(CheckInResponse.from(service.detachTrip(account, postId)));
    }

    @GetMapping(ApiPaths.TRIP_MEMORIES)
    public ApiResponse<List<TripMemoryResponse>> memories(@CurrentAccount AccountRef account,
                                                          @PathVariable String tripId,
                                                          @RequestParam(defaultValue = "30") @Min(1) @Max(50) int limit,
                                                          @RequestParam(defaultValue = "0") @Min(0) int offset) {
        TripMemoryService.Page page = memories.list(account, tripId, limit, offset);
        return ApiResponse.page(page.items().stream().map(TripMemoryResponse::from).toList(),
                new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }

    @GetMapping(ApiPaths.COMMUNITY_PROFILE_CHECK_INS)
    public ApiResponse<List<CheckInResponse>> ofProfile(@CurrentAccount AccountRef account,
                                                        @PathVariable UUID accountId,
                                                        @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
                                                        @RequestParam(defaultValue = "0") @Min(0) int offset) {
        CheckInQueryService.Page page = queries.listOfAuthor(account, accountId, limit, offset);
        return ApiResponse.page(page.items().stream().map(CheckInResponse::from).toList(),
                new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }

    @PutMapping(ApiPaths.COMMUNITY_SAVED_CHECK_IN)
    public ApiResponse<SavedItemResponse> save(@CurrentAccount AccountRef account, @PathVariable String postId) {
        return ApiResponse.ok(SavedItemResponse.of(saved.save(account, postId)));
    }

    @DeleteMapping(ApiPaths.COMMUNITY_SAVED_CHECK_IN)
    public ApiResponse<SavedItemResponse.Unsaved> unsave(@CurrentAccount AccountRef account,
                                                         @PathVariable String postId) {
        saved.unsave(account, postId);
        return ApiResponse.ok(SavedItemResponse.Unsaved.INSTANCE);
    }
}
