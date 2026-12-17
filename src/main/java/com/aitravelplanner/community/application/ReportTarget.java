package com.aitravelplanner.community.application;

import com.aitravelplanner.community.domain.ReportTargetType;

import java.util.Optional;
import java.util.UUID;

/**
 * Điểm mở cho từng loại đối tượng báo cáo: phiếu sở hữu đối tượng (bài TASK-054, bình luận TASK-057) đăng ký một bean.
 * Gọi trong giao dịch đang mở.
 */
public interface ReportTarget {

    ReportTargetType type();

    /**
     * Chủ tài khoản của đối tượng mà {@code viewer} được thấy; không có, đã gỡ, hoặc chặn hai chiều ⇒ rỗng
     * ({@code 404 COMMUNITY_REPORT_TARGET_NOT_FOUND}).
     */
    Optional<UUID> ownerOf(UUID targetId, UUID viewer);
}
