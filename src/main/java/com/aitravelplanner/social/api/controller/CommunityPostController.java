package com.aitravelplanner.social.api.controller;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.social.api.dto.CommunityPostRequest;
import com.aitravelplanner.social.api.dto.CommunityPostResponse;
import com.aitravelplanner.social.api.dto.CommunityPostUpdateRequest;
import com.aitravelplanner.social.api.dto.PostCommentRequest;
import com.aitravelplanner.social.api.dto.PostCommentResponse;
import com.aitravelplanner.social.api.dto.PostCommentUpdateRequest;
import com.aitravelplanner.social.api.dto.SavedItineraryResponse;
import com.aitravelplanner.social.application.CommunityPostService;
import com.aitravelplanner.social.application.PostInteractionService;
import com.aitravelplanner.social.application.SocialProfileService;
import com.aitravelplanner.social.persistence.CommunityPostEntity;
import com.aitravelplanner.social.persistence.PostCommentEntity;
import com.aitravelplanner.social.persistence.SavedItineraryEntity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Bài viết cộng đồng, tương tác và lịch trình đã lưu. Controller chỉ nhận request, lấy danh tính từ tài khoản xác thực
 * ({@code @CurrentAccount}, không bao giờ từ body/query) và dựng response; quyền truy cập do service kiểm.
 */
@RestController
@Validated
@Tag(name = "community-controller", description = "Bài viết cộng đồng, tương tác và lịch trình đã lưu")
public class CommunityPostController {

    private final CommunityPostService postService;
    private final PostInteractionService interactionService;
    private final SocialProfileService profileService;

    public CommunityPostController(CommunityPostService postService,
                                   PostInteractionService interactionService,
                                   SocialProfileService profileService) {
        this.postService = postService;
        this.interactionService = interactionService;
        this.profileService = profileService;
    }

    @PostMapping(ApiPaths.COMMUNITY + "/posts")
    @Operation(summary = "Đăng bài (ngoài contract v3.0); kèm itineraryId ⇒ chia sẻ lịch trình của chính mình")
    public ResponseEntity<ApiResponse<CommunityPostResponse>> createPost(
            @CurrentAccount AccountRef account, @Valid @RequestBody CommunityPostRequest request) {
        CommunityPostEntity post = postService.create(account.id(), request.title(), request.content(),
                request.mediaUrls(), request.isPublic(), request.itineraryId());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(single(post, account.id())));
    }

    @GetMapping(ApiPaths.COMMUNITY + "/posts")
    @Operation(summary = "News Feed: bài viết công khai, mới nhất trước (ngoài contract v3.0)")
    public ApiResponse<List<CommunityPostResponse>> getPosts(
            @CurrentAccount AccountRef account,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return pageOf(postService.listPublic(page, size), account.id(), page, size);
    }

    @GetMapping(ApiPaths.COMMUNITY + "/posts/me")
    @Operation(summary = "Bài viết của bản thân (kể cả riêng tư), mới nhất trước")
    public ApiResponse<List<CommunityPostResponse>> getMyPosts(
            @CurrentAccount AccountRef account,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return pageOf(postService.listByAuthor(account.id(), page, size), account.id(), page, size);
    }

    @GetMapping(ApiPaths.COMMUNITY + "/posts/{postId}")
    @Operation(summary = "Chi tiết bài viết; bài riêng tư chỉ chủ bài xem được (người khác nhận 404)")
    public ApiResponse<CommunityPostResponse> getPost(@CurrentAccount AccountRef account, @PathVariable UUID postId) {
        return ApiResponse.ok(single(postService.get(postId, account.id()), account.id()));
    }

    @PutMapping(ApiPaths.COMMUNITY + "/posts/{postId}")
    @Operation(summary = "Sửa bài viết của chính mình (tiêu đề, nội dung, ảnh, công khai/riêng tư)")
    public ApiResponse<CommunityPostResponse> updatePost(
            @CurrentAccount AccountRef account, @PathVariable UUID postId,
            @Valid @RequestBody CommunityPostUpdateRequest request) {
        CommunityPostEntity post = postService.update(postId, account.id(), request.title(), request.content(),
                request.mediaUrls(), request.isPublic());
        return ApiResponse.ok(single(post, account.id()));
    }

    @DeleteMapping(ApiPaths.COMMUNITY + "/posts/{postId}")
    @Operation(summary = "Xoá bài viết của chính mình (kèm lượt thích và bình luận)")
    public ApiResponse<Void> deletePost(@CurrentAccount AccountRef account, @PathVariable UUID postId) {
        postService.delete(postId, account.id());
        return ApiResponse.ok(null);
    }

    @GetMapping(ApiPaths.COMMUNITY + "/itineraries")
    @Operation(summary = "Duyệt lịch trình cộng đồng: chỉ bài công khai có chia sẻ lịch trình")
    public ApiResponse<List<CommunityPostResponse>> browseItineraries(
            @CurrentAccount AccountRef account,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return pageOf(postService.listSharedItineraries(page, size), account.id(), page, size);
    }

    @PostMapping(ApiPaths.COMMUNITY + "/posts/{postId}/like")
    @Operation(summary = "Thích bài viết cộng đồng")
    public ApiResponse<PostInteractionService.LikeState> likePost(
            @CurrentAccount AccountRef account,
            @PathVariable UUID postId) {
        return ApiResponse.ok(interactionService.like(postId, account.id()));
    }

    @DeleteMapping(ApiPaths.COMMUNITY + "/posts/{postId}/like")
    @Operation(summary = "Bỏ thích bài viết cộng đồng")
    public ApiResponse<PostInteractionService.LikeState> unlikePost(
            @CurrentAccount AccountRef account,
            @PathVariable UUID postId) {
        return ApiResponse.ok(interactionService.unlike(postId, account.id()));
    }

    @GetMapping(ApiPaths.COMMUNITY + "/posts/{postId}/comments")
    @Operation(summary = "Danh sách bình luận của bài viết, mới nhất trước")
    public ApiResponse<List<PostCommentResponse>> listComments(
            @CurrentAccount AccountRef account,
            @PathVariable UUID postId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        Page<PostCommentEntity> comments = interactionService.listComments(postId, account.id(), page, size);
        Set<UUID> authorIds = comments.getContent().stream()
                .map(PostCommentEntity::getAccountId)
                .collect(Collectors.toSet());
        Map<UUID, String> names = profileService.displayNamesOf(authorIds);
        List<PostCommentResponse> items = comments.getContent().stream()
                .map(c -> toCommentResponse(c, names.get(c.getAccountId())))
                .toList();
        return ApiResponse.page(items, new ApiResponse.Pagination(size, page * size, comments.getTotalElements()));
    }

    @PostMapping(ApiPaths.COMMUNITY + "/posts/{postId}/comments")
    @Operation(summary = "Thêm bình luận vào bài viết")
    public ResponseEntity<ApiResponse<PostCommentResponse>> addComment(
            @CurrentAccount AccountRef account,
            @PathVariable UUID postId,
            @Valid @RequestBody PostCommentRequest request) {
        PostCommentEntity comment = interactionService.addComment(
                postId, account.id(), request.parentCommentId(), request.content());
        String authorName = profileService.displayNameOf(account.id());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(toCommentResponse(comment, authorName)));
    }

    @PutMapping(ApiPaths.COMMUNITY + "/posts/{postId}/comments/{commentId}")
    @Operation(summary = "Sửa bình luận của chính mình")
    public ApiResponse<PostCommentResponse> editComment(
            @CurrentAccount AccountRef account,
            @PathVariable UUID postId,
            @PathVariable UUID commentId,
            @Valid @RequestBody PostCommentUpdateRequest request) {
        PostCommentEntity comment = interactionService.editComment(postId, commentId, account.id(), request.content());
        return ApiResponse.ok(toCommentResponse(comment, profileService.displayNameOf(account.id())));
    }

    @DeleteMapping(ApiPaths.COMMUNITY + "/posts/{postId}/comments/{commentId}")
    @Operation(summary = "Xóa bình luận của chính mình")
    public ApiResponse<Void> deleteComment(
            @CurrentAccount AccountRef account,
            @PathVariable UUID postId,
            @PathVariable UUID commentId) {
        interactionService.deleteComment(postId, commentId, account.id());
        return ApiResponse.ok(null);
    }

    @PostMapping(ApiPaths.COMMUNITY + "/itineraries/{itineraryId}/save")
    @Operation(summary = "Lưu lịch trình của mình hoặc lịch trình đang chia sẻ công khai")
    public ApiResponse<PostInteractionService.SaveState> saveItinerary(
            @CurrentAccount AccountRef account,
            @PathVariable UUID itineraryId) {
        return ApiResponse.ok(interactionService.saveItinerary(itineraryId, account.id()));
    }

    @DeleteMapping(ApiPaths.COMMUNITY + "/itineraries/{itineraryId}/save")
    @Operation(summary = "Bỏ lưu lịch trình")
    public ApiResponse<PostInteractionService.SaveState> unsaveItinerary(
            @CurrentAccount AccountRef account,
            @PathVariable UUID itineraryId) {
        return ApiResponse.ok(interactionService.unsaveItinerary(itineraryId, account.id()));
    }

    @GetMapping(ApiPaths.COMMUNITY + "/itineraries/saved")
    @Operation(summary = "Danh sách lịch trình đã lưu của bản thân")
    public ApiResponse<List<SavedItineraryResponse>> listSavedItineraries(
            @CurrentAccount AccountRef account,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        Page<SavedItineraryEntity> saved = interactionService.listSavedItineraries(account.id(), page, size);
        List<SavedItineraryResponse> items = saved.getContent().stream()
                .map(s -> new SavedItineraryResponse(s.getId(), s.getItineraryId(), s.getSavedAt()))
                .toList();
        return ApiResponse.page(items, new ApiResponse.Pagination(size, page * size, saved.getTotalElements()));
    }

    /** Một bài: tên tác giả và thống kê tra riêng. */
    private CommunityPostResponse single(CommunityPostEntity post, UUID viewer) {
        return toResponse(post, postService.statsOf(post.getId(), viewer), profileService.displayNameOf(post.getAccountId()));
    }

    /** Một trang bài: tên tác giả và thống kê tra theo lô (số truy vấn cố định, không N+1). */
    private ApiResponse<List<CommunityPostResponse>> pageOf(Page<CommunityPostEntity> posts, UUID viewer,
                                                            int page, int size) {
        List<CommunityPostEntity> content = posts.getContent();
        Map<UUID, String> names = profileService.displayNamesOf(
                content.stream().map(CommunityPostEntity::getAccountId).collect(Collectors.toSet()));
        Map<UUID, CommunityPostService.PostStats> stats = postService.statsOf(
                content.stream().map(CommunityPostEntity::getId).toList(), viewer);
        List<CommunityPostResponse> items = content.stream()
                .map(p -> toResponse(p, stats.getOrDefault(p.getId(), new CommunityPostService.PostStats(0, 0, false)),
                        names.get(p.getAccountId())))
                .toList();
        return ApiResponse.page(items, new ApiResponse.Pagination(size, page * size, posts.getTotalElements()));
    }

    private CommunityPostResponse toResponse(CommunityPostEntity p, CommunityPostService.PostStats stats,
                                             String authorName) {
        return new CommunityPostResponse(p.getId(), p.getTitle(), p.getContent(),
                authorName, postService.mediaUrlsOf(p),
                p.isPublic(), p.getItineraryId(), p.getCreatedAt(), stats.likeCount(), stats.commentCount(), stats.liked());
    }

    private PostCommentResponse toCommentResponse(PostCommentEntity c, String authorName) {
        return new PostCommentResponse(
                c.getId(), c.getPostId(), c.getAccountId(), authorName,
                c.getParentCommentId(), c.getContent(), c.getCreatedAt());
    }
}
