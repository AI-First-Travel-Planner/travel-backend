package com.aitravelplanner.account.application;

import com.aitravelplanner.account.persistence.SignInAttemptStore;
import com.aitravelplanner.integrations.identity.IdentityProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Bộ đếm sai mật khẩu của đăng nhập bằng số (TASK-044 FR-T044-7, {@code account-api.md} v1.0 §2.12): 5 lần sai liên
 * tiếp ⇒ khoá 15 phút (AC-F03.4). Khoá theo HMAC-SHA256 của số đã chuẩn hoá — không lưu số.
 */
@Component
public class SignInAttempts {

    static final int MAX_FAILURES = 5;
    static final Duration LOCK = Duration.ofMinutes(15);
    static final String DEV_KEY = "dev-only-phone-sign-in-key";

    private static final Logger log = LoggerFactory.getLogger(SignInAttempts.class);

    private final SignInAttemptStore store;
    private final Clock clock;
    private final SecretKeySpec key;

    public SignInAttempts(SignInAttemptStore store, Clock clock, PhoneSignInProperties properties,
                          IdentityProperties identity) {
        this.store = store;
        this.clock = clock;
        String secret = properties.hmacKey();
        if (secret == null || secret.isBlank()) {
            if (identity.identity().mode() == IdentityProperties.Mode.REAL) {
                throw new IllegalStateException("INTEGRATION_IDENTITY=real needs PHONE_SIGN_IN_HMAC_KEY "
                        + "(secret key for the phone sign-in failure counter)");
            }
            log.warn("PHONE_SIGN_IN_HMAC_KEY not set: using the dev-only key (identity mode mock)");
            secret = DEV_KEY;
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    /** HMAC hex của số đã chuẩn hoá. */
    public String keyOf(String e164) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(e164.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    /** Còn khoá ⇒ thời gian còn lại. */
    public Optional<Duration> lockedFor(String e164) {
        Instant now = clock.instant();
        return store.lockedUntil(keyOf(e164)).filter(until -> until.isAfter(now))
                .map(until -> Duration.between(now, until));
    }

    public void recordFailure(String e164) {
        Instant now = clock.instant();
        store.recordFailure(keyOf(e164), now, MAX_FAILURES, now.plus(LOCK));
    }

    public void reset(String e164) {
        store.delete(keyOf(e164));
    }

    /** Khoá cố định cho số mock (account-api §5). */
    public void seedLock(String e164, Instant until) {
        store.seedLock(keyOf(e164), until, clock.instant());
    }

    int deleteStale() {
        Instant now = clock.instant();
        return store.deleteStale(now.minus(Duration.ofHours(24)), now);
    }
}
