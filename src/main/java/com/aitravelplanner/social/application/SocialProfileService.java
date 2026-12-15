package com.aitravelplanner.social.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.social.persistence.SocialProfileEntity;
import com.aitravelplanner.social.persistence.SocialProfileRepository;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Public social profile management decoupled from core {@code account}. */
@Service
public class SocialProfileService {

    private final SocialProfileRepository profileRepository;

    public SocialProfileService(SocialProfileRepository profileRepository) {
        this.profileRepository = profileRepository;
    }

    @Transactional(readOnly = true)
    public Optional<SocialProfileEntity> findByAccountId(UUID accountId) {
        return profileRepository.findById(accountId);
    }

    @Transactional(readOnly = true)
    public SocialProfileEntity requireByAccountId(UUID accountId) {
        return profileRepository.findById(accountId)
                .orElseThrow(() -> new ApiException(ErrorCode.COMMON_NOT_FOUND));
    }

    @Transactional
    public SocialProfileEntity upsert(UUID accountId, String displayName, String avatarUrl, String bio) {
        if (displayName == null || displayName.isBlank() || displayName.trim().length() > 120) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED);
        }
        String normalizedAvatar = avatarUrl == null || avatarUrl.isBlank() ? null : avatarUrl.trim();
        String normalizedBio = bio == null || bio.isBlank() ? null : bio.trim();
        if ((normalizedAvatar != null && normalizedAvatar.length() > 1024)
                || (normalizedBio != null && normalizedBio.length() > 500)) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED);
        }
        LocalDateTime now = LocalDateTime.now();
        SocialProfileEntity entity = profileRepository.findById(accountId)
                .orElseGet(() -> SocialProfileEntity.builder()
                        .accountId(accountId)
                        .createdAt(now)
                        .build());
        entity.setDisplayName(displayName.trim());
        entity.setAvatarUrl(normalizedAvatar);
        entity.setBio(normalizedBio);
        entity.setUpdatedAt(now);
        return profileRepository.save(entity);
    }

    @Transactional(readOnly = true)
    public String displayNameOf(UUID accountId) {
        if (accountId == null) {
            return null;
        }
        return profileRepository.findById(accountId)
                .map(SocialProfileEntity::getDisplayName)
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public Map<UUID, String> displayNamesOf(Collection<UUID> accountIds) {
        if (accountIds == null || accountIds.isEmpty()) {
            return Map.of();
        }
        return profileRepository.findByAccountIdIn(accountIds).stream()
                .collect(Collectors.toMap(SocialProfileEntity::getAccountId, SocialProfileEntity::getDisplayName));
    }
}
