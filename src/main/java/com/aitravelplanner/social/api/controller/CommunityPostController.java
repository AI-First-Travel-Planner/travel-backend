package com.aitravelplanner.social.api.controller;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.social.api.dto.CommunityPostRequest;
import com.aitravelplanner.social.api.dto.CommunityPostResponse;
import com.aitravelplanner.social.application.CommunityPostService;
import com.aitravelplanner.social.persistence.CommunityPostEntity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@Tag(name = "Community", description = "Bài viết cộng đồng")
public class CommunityPostController {

    private final CommunityPostService postService;

    public CommunityPostController(CommunityPostService postService) {
        this.postService = postService;
    }

    @PostMapping(ApiPaths.COMMUNITY + "/posts")
    @Operation(summary = "Đăng bài (ngoài contract v3.0); kèm itineraryId ⇒ chia sẻ lịch trình, "
            + "bài công khai ⇒ chuyến được công khai, dùng được cho API-15/32")
    public ResponseEntity<ApiResponse<CommunityPostResponse>> createPost(
            @CurrentAccount AccountRef account, @Valid @RequestBody CommunityPostRequest request) {
        CommunityPostEntity post = postService.create(account.id(), request.title(), request.content(),
                request.mediaUrls(), request.isPublic(), request.itineraryId());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(toResponse(post, account.id())));
    }

    @GetMapping(ApiPaths.COMMUNITY + "/posts")
    @Operation(summary = "Bài viết công khai, mới nhất trước (ngoài contract v3.0)")
    public ApiResponse<List<CommunityPostResponse>> getPosts(
            @CurrentAccount AccountRef account,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return publicPosts(account, page, size);
    }

    @GetMapping(ApiPaths.COMMUNITY + "/itineraries")
    @Operation(summary = "API-15: Duyệt lịch trình cộng đồng (bài viết công khai)")
    public ApiResponse<List<CommunityPostResponse>> browseItineraries(
            @CurrentAccount AccountRef account,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return publicPosts(account, page, size);
    }

    private ApiResponse<List<CommunityPostResponse>> publicPosts(AccountRef account, int page, int size) {
        Page<CommunityPostEntity> posts = postService.listPublic(page, size);
        return ApiResponse.page(posts.getContent().stream().map(p -> toResponse(p, account.id())).toList(),
                new ApiResponse.Pagination(size, page * size, posts.getTotalElements()));
    }

    private CommunityPostResponse toResponse(CommunityPostEntity p, UUID viewer) {
        CommunityPostService.PostStats stats = postService.statsOf(p.getId(), viewer);
        // TODO(display-name): authorName luôn null — chưa có nguồn tên hiển thị công khai sau khi bỏ user_profile
        // (TravelProfile TASK-004 không có tên; contract chưa có trường này). Không thay bằng email, Firebase UID
        // hay mã tài khoản. Journal 2026-11-15-remove-user-profile.
        return new CommunityPostResponse(p.getId(), p.getTitle(), p.getContent(),
                null, postService.mediaUrlsOf(p),
                p.isPublic(), p.getItineraryId(), p.getCreatedAt(), stats.likeCount(), stats.commentCount(), stats.liked());
    }
}
