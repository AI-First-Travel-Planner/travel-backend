package com.aitravelplanner.media;

import com.aitravelplanner.media.application.MediaHolders;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/** Đối tượng giữ ảnh giả cho test (TASK-070 TC-10): v0.1 chưa có contract gắn ảnh nào. */
@Component
public class TestMediaHolders implements MediaHolders {

    public static final Set<UUID> HELD = ConcurrentHashMap.newKeySet();

    @Override
    public Set<UUID> held(Collection<UUID> mediaIds) {
        return mediaIds.stream().filter(HELD::contains).collect(Collectors.toSet());
    }
}
