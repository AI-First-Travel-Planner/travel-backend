package com.aitravelplanner.community.application;

import com.aitravelplanner.community.domain.ReportTargetType;
import com.aitravelplanner.community.persistence.PostCommentRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Báo cáo bình luận ({@code targetType = comment}, TASK-057 FR-T057-5): bình luận trên bài người gọi xem được, tác giả
 * không chặn hai chiều; chủ = tác giả.
 */
@Component
public class CommentReportTarget implements ReportTarget {

    private final PostCommentRepository comments;

    public CommentReportTarget(PostCommentRepository comments) {
        this.comments = comments;
    }

    @Override
    public ReportTargetType type() {
        return ReportTargetType.COMMENT;
    }

    @Override
    public Optional<UUID> ownerOf(UUID targetId, UUID viewer) {
        return comments.authorIfReportable(targetId, viewer);
    }
}
