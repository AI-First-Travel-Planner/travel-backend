package com.aitravelplanner.community.application;

import com.aitravelplanner.community.persistence.CheckInRepository;
import com.aitravelplanner.media.application.MediaHolders;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** Bài check-in giữ ảnh của bài (TASK-187 FR-T187-7). */
@Component
public class CheckInPhotoHolder implements MediaHolders {

    private final CheckInRepository checkIns;

    public CheckInPhotoHolder(CheckInRepository checkIns) {
        this.checkIns = checkIns;
    }

    @Override
    public Set<UUID> held(Collection<UUID> mediaIds) {
        return checkIns.photosAmong(mediaIds);
    }
}
