package com.aitravelplanner.community.application;

import com.aitravelplanner.community.persistence.CommunityProfileRepository;
import com.aitravelplanner.media.application.MediaHolders;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** Hồ sơ cộng đồng giữ ảnh đại diện (TASK-176 FR-T176-5, FR-T176-6). */
@Component
public class CommunityAvatarHolder implements MediaHolders {

    private final CommunityProfileRepository profiles;

    public CommunityAvatarHolder(CommunityProfileRepository profiles) {
        this.profiles = profiles;
    }

    @Override
    public Set<UUID> held(Collection<UUID> mediaIds) {
        return profiles.avatarsAmong(mediaIds);
    }
}
