package com.aitravelplanner.community.application;

import com.aitravelplanner.community.domain.ShareLevel;

import java.util.Objects;
import java.util.UUID;

/**
 * Quyền trên chuyến được chia sẻ ({@code community-api.md} §2, TASK-054 FR-T054-1): một kiểm tra dùng chung cho xem,
 * thích, bình luận, chép, lưu. Có hai dạng giữ khớp nhau: hàm {@link #canView} và điều kiện SQL {@link #visibleSql}
 * để danh sách lọc ngay trong truy vấn.
 */
public final class SharedTripAccess {

    private SharedTripAccess() {
    }

    /**
     * Chủ chuyến; hoặc không chặn hai chiều với chủ và ({@code public}, hoặc {@code link} mà người xem đã mở bằng
     * link hiện tại).
     *
     * @param currentToken {@code link_token} hiện tại của chuyến
     * @param grantedToken token người xem đã mở ({@code community_link_access}); chưa mở ⇒ {@code null}
     */
    public static boolean canView(UUID viewer, UUID owner, ShareLevel level, String currentToken,
                                  String grantedToken, boolean blockedEitherWay) {
        if (viewer.equals(owner)) {
            return true;
        }
        if (blockedEitherWay) {
            return false;
        }
        return switch (level) {
            case PUBLIC -> true;
            case LINK -> currentToken != null && Objects.equals(currentToken, grantedToken);
            case PRIVATE -> false;
        };
    }

    /**
     * Cùng điều kiện với {@link #canView} trên bảng {@code community_shared_trip} bí danh {@code alias}; tham số tên
     * {@code :viewer}.
     */
    public static String visibleSql(String alias) {
        String a = alias + ".";
        return "(" + a + "owner_id = :viewer OR ("
                + "NOT EXISTS (SELECT 1 FROM community_block b WHERE (b.blocker_id = :viewer AND b.blocked_id = "
                + a + "owner_id) OR (b.blocker_id = " + a + "owner_id AND b.blocked_id = :viewer)) AND ("
                + a + "level = 'public' OR (" + a + "level = 'link' AND EXISTS (SELECT 1 FROM community_link_access la "
                + "WHERE la.shared_trip_id = " + a + "id AND la.account_id = :viewer AND la.link_token = "
                + a + "link_token)))))";
    }

    /** Không chặn hai chiều giữa {@code :viewer} và chủ chuyến bí danh {@code alias}, hoặc là chủ. */
    public static String notBlockedSql(String alias) {
        String a = alias + ".";
        return "(" + a + "owner_id = :viewer OR NOT EXISTS (SELECT 1 FROM community_block b WHERE "
                + "(b.blocker_id = :viewer AND b.blocked_id = " + a + "owner_id) OR (b.blocker_id = " + a + "owner_id "
                + "AND b.blocked_id = :viewer)))";
    }
}
