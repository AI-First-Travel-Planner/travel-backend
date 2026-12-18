package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.community.application.PostLikeService;
import com.aitravelplanner.community.application.PostLikeService.LikeResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

/** {@code community-api.md} v0.1.2 §2.8: thích, bỏ thích bài. */
@RestController
public class PostLikeController {

    private final PostLikeService service;

    public PostLikeController(PostLikeService service) {
        this.service = service;
    }

    @PutMapping(ApiPaths.COMMUNITY_POST_LIKE)
    public ApiResponse<Liked> like(@CurrentAccount AccountRef account, @PathVariable String postId) {
        return ApiResponse.ok(Liked.from(service.setLiked(account, postId, true)));
    }

    @DeleteMapping(ApiPaths.COMMUNITY_POST_LIKE)
    public ApiResponse<Liked> unlike(@CurrentAccount AccountRef account, @PathVariable String postId) {
        return ApiResponse.ok(Liked.from(service.setLiked(account, postId, false)));
    }

    /** {@code { isLiked, likeCount }}. */
    public record Liked(boolean isLiked, int likeCount) {
        static Liked from(LikeResult r) {
            return new Liked(r.isLiked(), r.likeCount());
        }
    }
}
