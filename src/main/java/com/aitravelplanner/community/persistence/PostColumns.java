package com.aitravelplanner.community.persistence;

import com.aitravelplanner.community.domain.PostKind;

/** Cột chứa id bài ở {@code community_post_like}, {@code community_comment}, {@code community_hidden_post} khi ghi. */
final class PostColumns {

    private PostColumns() {
    }

    static String of(PostKind kind) {
        return switch (kind) {
            case SHARED_TRIP -> "shared_trip_id";
            case CHECK_IN -> "check_in_id";
        };
    }
}
