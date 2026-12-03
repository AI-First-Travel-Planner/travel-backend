package com.aitravelplanner.social.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface PostCommentRepository extends JpaRepository<PostCommentEntity, UUID> {

    /**
     * Find comments for a post with pagination, ordered by creation date descending
     */
    Page<PostCommentEntity> findByPostIdOrderByCreatedAtDesc(UUID postId, Pageable pageable);

    /**
     * Find replies to a comment
     */
    List<PostCommentEntity> findByParentCommentId(UUID parentCommentId);

    long countByPostId(UUID postId);
}
