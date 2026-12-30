package com.aitravelplanner.media.application;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * Đối tượng giữ ảnh ({@code media-api.md} §1.2, §2.4). Mỗi contract gắn ảnh (hồ sơ, check-in, chuyến, chat, …) hiện thực
 * một bean; hiện có ảnh đại diện (TASK-176). Lúc thôi giữ, đối tượng gọi {@link MediaService#release}.
 */
public interface MediaHolders {

    /** Gọi trong giao dịch đã khoá các dòng ảnh. @return các {@code mediaId} trong {@code mediaIds} đang được giữ */
    Set<UUID> held(Collection<UUID> mediaIds);
}
