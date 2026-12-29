package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.idempotency.IdempotentExecution;
import com.aitravelplanner.community.api.dto.CommentLikeResponse;
import com.aitravelplanner.community.api.dto.CommentRequest;
import com.aitravelplanner.community.api.dto.CommentResponse;
import com.aitravelplanner.community.application.PostCommentService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** {@code community-api.md} v0.1.2 §2.8: đọc, viết, xoá, thích bình luận của bài. */
@RestController
public class PostCommentController {

    private final PostCommentService service;
    private final IdempotentExecution idempotent;

    public PostCommentController(PostCommentService service, IdempotentExecution idempotent) {
        this.service = service;
        this.idempotent = idempotent;
    }

    @GetMapping(ApiPaths.COMMUNITY_POST_COMMENTS)
    public ApiResponse<List<CommentResponse>> list(
            @CurrentAccount AccountRef account,
            @PathVariable String postId,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        PostCommentService.Page page = service.list(account, postId, limit, offset);
        return ApiResponse.page(page.items().stream().map(CommentResponse::from).toList(),
                new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }

    @PostMapping(ApiPaths.COMMUNITY_POST_COMMENTS)
    @Idempotent(codec = CommentBodyCodec.class)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CommentResponse> create(@CurrentAccount AccountRef account, @PathVariable String postId,
                                               @RequestBody CommentRequest body) {
        // Ghi bình luận và chốt Idempotency-Key trong cùng một giao dịch (BUG-003).
        return idempotent.run(HttpStatus.CREATED, () -> ApiResponse.ok(CommentResponse.from(
                service.create(account, postId, body.content(), body.replyToCommentId()))));
    }

    @DeleteMapping(ApiPaths.COMMUNITY_POST_COMMENT)
    public ApiResponse<CommentResponse.Deleted> delete(@CurrentAccount AccountRef account,
                                                       @PathVariable String postId,
                                                       @PathVariable String commentId) {
        return ApiResponse.ok(new CommentResponse.Deleted(service.delete(account, postId, commentId)));
    }

    @PutMapping(ApiPaths.COMMUNITY_POST_COMMENT_LIKE)
    public ApiResponse<CommentLikeResponse> like(@CurrentAccount AccountRef account, @PathVariable String postId,
                                                 @PathVariable String commentId) {
        return ApiResponse.ok(CommentLikeResponse.from(service.setLiked(account, postId, commentId, true)));
    }

    @DeleteMapping(ApiPaths.COMMUNITY_POST_COMMENT_LIKE)
    public ApiResponse<CommentLikeResponse> unlike(@CurrentAccount AccountRef account, @PathVariable String postId,
                                                   @PathVariable String commentId) {
        return ApiResponse.ok(CommentLikeResponse.from(service.setLiked(account, postId, commentId, false)));
    }
}
