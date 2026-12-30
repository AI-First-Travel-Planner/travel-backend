package com.aitravelplanner.community.application;

/**
 * Quyền trên bài check-in ({@code community-api.md} v0.3 §2): tác giả; hoặc không chặn hai chiều và {@code public},
 * hoặc {@code followers} mà người xem đang theo dõi tác giả. Một điều kiện SQL dùng chung cho xem, thích, bình luận,
 * lưu, ẩn, báo cáo và danh sách.
 */
public final class CheckInAccess {

    private CheckInAccess() {
    }

    /** Điều kiện trên bảng {@code community_check_in} bí danh {@code alias}; tham số tên {@code :viewer}. */
    public static String visibleSql(String alias) {
        String a = alias + ".";
        return "(" + a + "owner_id = :viewer OR (" + SharedTripAccess.notBlockedSql(alias) + " AND ("
                + a + "visibility = 'public' OR (" + a + "visibility = 'followers' AND EXISTS (SELECT 1 "
                + "FROM community_follow cf WHERE cf.follower_id = :viewer AND cf.followee_id = " + a + "owner_id)))))";
    }
}
