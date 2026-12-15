package com.aitravelplanner.social.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface PostCommentRepository extends JpaRepository<PostCommentEntity, UUID> {

    /** Bình luận của một bài, mới nhất trước; cùng thời điểm thì id lớn trước. */
    @Query("select c from PostCommentEntity c where c.postId = :postId order by c.createdAt desc, c.id desc")
    Page<PostCommentEntity> findByPost(@Param("postId") UUID postId, Pageable pageable);

    /** Các câu trả lời của một bình luận. */
    List<PostCommentEntity> findByParentCommentId(UUID parentCommentId);

    long countByPostId(UUID postId);

    /** Số bình luận theo bài cho cả trang — một truy vấn, không N+1. */
    @Query("select c.postId as postId, count(c) as total from PostCommentEntity c "
            + "where c.postId in :postIds group by c.postId")
    List<PostLikeRepository.PostCount> countByPostIds(@Param("postIds") Collection<UUID> postIds);
}
