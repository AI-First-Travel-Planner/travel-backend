package com.aitravelplanner.account.application;

import com.aitravelplanner.account.persistence.RefreshTokenEntity;
import com.aitravelplanner.account.persistence.RefreshTokenRepository;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
public class RefreshTokenService {
    private final RefreshTokenRepository tokenRepository;

    public RefreshTokenService(RefreshTokenRepository tokenRepository) {
        this.tokenRepository = tokenRepository;
    }

    @Transactional
    public RefreshTokenEntity createRefreshToken(UUID accountId, String deviceInfo) {
        if (accountId == null) throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED);
        LocalDateTime now = LocalDateTime.now();
        RefreshTokenEntity token = new RefreshTokenEntity();
        token.setId(UUID.randomUUID());
        token.setAccountId(accountId);
        token.setTokenHash(UUID.randomUUID().toString());
        token.setDeviceInfo(deviceInfo);
        token.setExpiresAt(now.plusDays(30));
        token.setRevoked(false);
        token.setCreatedAt(now);
        return tokenRepository.save(token);
    }

    @Transactional(readOnly = true)
    public boolean validateRefreshToken(UUID accountId, String tokenHash) {
        return tokenRepository.findByAccountIdAndExpiresAtAfter(accountId, LocalDateTime.now())
            .stream()
            .anyMatch(t -> t.getTokenHash().equals(tokenHash) && !t.isRevoked());
    }

    @Transactional
    public void revokeRefreshToken(UUID tokenId) {
        tokenRepository.findById(tokenId).ifPresent(token -> {
            token.setRevoked(true);
            tokenRepository.save(token);
        });
    }

    @Scheduled(fixedRate = 3600000)
    @Transactional
    public void cleanupExpiredTokens() {
        tokenRepository.deleteByExpiresAtBefore(LocalDateTime.now());
    }
}