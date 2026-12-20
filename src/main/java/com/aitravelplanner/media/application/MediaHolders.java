package com.aitravelplanner.media.application;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * Đối tượng giữ ảnh ({@code media-api.md} §1.2, §2.4). Mỗi contract gắn ảnh (hồ sơ, check-in, chuyến, chat, …) hiện thực
 * một bean. v0.1 chưa có hiện thực nào ⇒ mọi ảnh đều "không được giữ".
 */
public interface MediaHolders {

    /** @return các {@code mediaId} trong {@code mediaIds} đang được giữ */
    Set<UUID> held(Collection<UUID> mediaIds);
}
