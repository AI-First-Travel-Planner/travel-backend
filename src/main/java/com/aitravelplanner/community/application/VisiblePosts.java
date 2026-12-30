package com.aitravelplanner.community.application;

import com.aitravelplanner.community.persistence.PostRepository;
import com.aitravelplanner.community.persistence.PostRepository.Ref;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Một chỗ hỏi quyền xem bài cho cả hai loại (TASK-188 FR-T188-1): mọi thao tác theo {@code postId} đi qua đây. Tham gia
 * giao dịch đang mở.
 */
@Component
public class VisiblePosts {

    private final PostRepository posts;

    public VisiblePosts(PostRepository posts) {
        this.posts = posts;
    }

    /** Bài {@code viewer} xem được; không có hoặc không có quyền ⇒ rỗng. */
    public Optional<Ref> find(UUID postId, UUID viewer) {
        return Optional.ofNullable(posts.visible(List.of(postId), viewer).get(postId));
    }

    public Set<UUID> among(Collection<UUID> postIds, UUID viewer) {
        return posts.visible(postIds, viewer).keySet();
    }
}
