package com.aitravelplanner.community.application;

import com.aitravelplanner.community.domain.ReportTargetType;
import com.aitravelplanner.community.persistence.PostRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/** Báo cáo bài ({@code targetType = post}, TASK-054 FR-T054-5): bài cả hai loại người gọi xem được, TASK-188. */
@Component
public class PostReportTarget implements ReportTarget {

    private final VisiblePosts posts;

    public PostReportTarget(VisiblePosts posts) {
        this.posts = posts;
    }

    @Override
    public ReportTargetType type() {
        return ReportTargetType.POST;
    }

    @Override
    public Optional<UUID> ownerOf(UUID targetId, UUID viewer) {
        return posts.find(targetId, viewer).map(PostRepository.Ref::ownerId);
    }
}
