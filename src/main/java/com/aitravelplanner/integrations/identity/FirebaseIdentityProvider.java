package com.aitravelplanner.integrations.identity;

import com.aitravelplanner.integrations.identity.IdentityVerificationException.Reason;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseToken;

import java.util.Map;

/**
 * Kiểm Firebase ID token bằng Admin SDK (chữ ký, {@code iss}, {@code aud}, {@code exp}).
 * Khoá công khai được SDK cache, không gọi mạng mỗi request (NFR-ATP-10).
 * Không bật {@code checkRevoked}: thu hồi phiên làm ở task đăng xuất qua {@code sessions_valid_after}.
 *
 * <p>Phương thức đăng nhập nhận theo {@code account-api.md} v0.2 §1.1 (app đăng nhập thẳng IdP):
 * {@code password} → {@code email_password}, {@code google.com} → {@code google}; giá trị khác bị từ chối.
 * ⏳ ADR-E06 còn Proposed — nếu chốt A' (chỉ nhận {@code custom}) thì chỉ sửa {@link #mapSignInProvider}.
 */
public class FirebaseIdentityProvider implements IdentityProvider {

    private final FirebaseAuth firebaseAuth;

    public FirebaseIdentityProvider(FirebaseAuth firebaseAuth) {
        this.firebaseAuth = firebaseAuth;
    }

    @Override
    public VerifiedIdentity verify(String idToken) {
        if (idToken == null || idToken.isBlank()) {
            throw new IdentityVerificationException(Reason.INVALID);
        }
        FirebaseToken token;
        try {
            token = firebaseAuth.verifyIdToken(idToken);
        } catch (FirebaseAuthException e) {
            throw new IdentityVerificationException(reasonFor(e.getAuthErrorCode()), e);
        } catch (IllegalArgumentException e) {
            throw new IdentityVerificationException(Reason.INVALID, e);
        }
        return toIdentity(token.getUid(), token.getEmail(), token.isEmailVerified(), token.getClaims());
    }

    @Override
    public void deleteUser(String subject) {
        try {
            firebaseAuth.deleteUser(subject);
        } catch (FirebaseAuthException e) {
            if (isAlreadyDeleted(e.getAuthErrorCode())) {
                return;
            }
            throw new IdentityUnavailableException("IdP delete failed: " + e.getAuthErrorCode(), e);
        } catch (RuntimeException e) {
            throw new IdentityUnavailableException("IdP delete failed", e);
        }
    }

    @Override
    public boolean isEmailVerified(String subject) {
        try {
            return firebaseAuth.getUser(subject).isEmailVerified();
        } catch (FirebaseAuthException e) {
            if (e.getAuthErrorCode() == AuthErrorCode.USER_NOT_FOUND) {
                return false;
            }
            throw new IdentityUnavailableException("IdP getUser failed: " + e.getAuthErrorCode(), e);
        } catch (RuntimeException e) {
            throw new IdentityUnavailableException("IdP getUser failed", e);
        }
    }

    /** Danh tính không còn ở IdP ⇒ bước xoá coi như xong (TASK-017 FR-T017-6). */
    static boolean isAlreadyDeleted(AuthErrorCode code) {
        return code == AuthErrorCode.USER_NOT_FOUND;
    }

    static Reason reasonFor(AuthErrorCode code) {
        if (code == AuthErrorCode.EXPIRED_ID_TOKEN) {
            return Reason.EXPIRED;
        }
        if (code == AuthErrorCode.CERTIFICATE_FETCH_FAILED) {
            return Reason.UNAVAILABLE;
        }
        return Reason.INVALID;
    }

    static VerifiedIdentity toIdentity(String uid, String email, boolean emailVerified, Map<String, Object> claims) {
        if (uid == null || uid.isBlank() || email == null || email.isBlank()) {
            throw new IdentityVerificationException(Reason.INVALID);
        }
        SignInMethod method = mapSignInProvider(signInProviderOf(claims));
        return new VerifiedIdentity(uid, email, emailVerified, method);
    }

    static SignInMethod mapSignInProvider(String signInProvider) {
        if ("password".equals(signInProvider)) {
            return SignInMethod.EMAIL_PASSWORD;
        }
        if ("google.com".equals(signInProvider)) {
            return SignInMethod.GOOGLE;
        }
        throw new IdentityVerificationException(Reason.INVALID);
    }

    private static String signInProviderOf(Map<String, Object> claims) {
        if (claims == null) {
            return null;
        }
        Object firebase = claims.get("firebase");
        if (firebase instanceof Map<?, ?> firebaseClaims) {
            Object provider = firebaseClaims.get("sign_in_provider");
            return provider instanceof String s ? s : null;
        }
        return null;
    }
}
