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
 * <p>Phương thức đăng nhập theo {@code account-api.md} v1.0 §1.1 — xem {@link #mapSignInProvider}.
 */
public class FirebaseIdentityProvider implements IdentityProvider {

    private static final String PASSWORD_PROVIDER = "password";
    /** Claim riêng trong custom token: lúc cấp, giây epoch (TASK-185 §6.4). */
    private static final String CUSTOM_TOKEN_ISSUED_AT = "ct_iat";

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

    @Override
    public void attachPassword(String subject, String email, String password) {
        call("updateUser", () -> firebaseAuth.updateUser(
                new com.google.firebase.auth.UserRecord.UpdateRequest(subject).setEmail(email).setPassword(password)));
    }

    @Override
    public void detachPassword(String subject) {
        try {
            firebaseAuth.updateUser(new com.google.firebase.auth.UserRecord.UpdateRequest(subject)
                    .setProvidersToUnlink(java.util.List.of("password")));
        } catch (FirebaseAuthException | RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(FirebaseIdentityProvider.class)
                    .warn("IdP detach password failed: {}", e.getClass().getSimpleName());
        }
    }

    @Override
    public boolean unlinkPassword(String subject) {
        com.google.firebase.auth.UserRecord user;
        try {
            user = firebaseAuth.getUser(subject);
        } catch (FirebaseAuthException e) {
            if (e.getAuthErrorCode() == AuthErrorCode.USER_NOT_FOUND) {
                return false;
            }
            throw new IdentityUnavailableException("IdP getUser failed: " + e.getAuthErrorCode(), null);
        } catch (RuntimeException e) {
            throw new IdentityUnavailableException("IdP getUser failed: " + e.getClass().getSimpleName(), null);
        }
        if (!hasPasswordProvider(user.getProviderData())) {
            return false;
        }
        call("updateUser", () -> firebaseAuth.updateUser(new com.google.firebase.auth.UserRecord.UpdateRequest(subject)
                .setProvidersToUnlink(java.util.List.of(PASSWORD_PROVIDER))));
        return true;
    }

    static boolean hasPasswordProvider(com.google.firebase.auth.UserInfo[] providers) {
        if (providers == null) {
            return false;
        }
        for (com.google.firebase.auth.UserInfo p : providers) {
            if (p != null && PASSWORD_PROVIDER.equals(p.getProviderId())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void updatePassword(String subject, String password) {
        call("updateUser", () -> firebaseAuth.updateUser(
                new com.google.firebase.auth.UserRecord.UpdateRequest(subject).setPassword(password)));
    }

    @Override
    public void revokeSessions(String subject) {
        call("revokeRefreshTokens", () -> {
            firebaseAuth.revokeRefreshTokens(subject);
            return null;
        });
    }

    @Override
    public String currentEmail(String subject) {
        try {
            return firebaseAuth.getUser(subject).getEmail();
        } catch (FirebaseAuthException e) {
            if (e.getAuthErrorCode() == AuthErrorCode.USER_NOT_FOUND) {
                return null;
            }
            throw new IdentityUnavailableException("IdP getUser failed: " + e.getAuthErrorCode(), e);
        } catch (RuntimeException e) {
            throw new IdentityUnavailableException("IdP getUser failed", e);
        }
    }

    @Override
    public String createCustomToken(String subject, java.time.Instant issuedAt) {
        return call("createCustomToken", () -> firebaseAuth.createCustomToken(subject,
                Map.of(CUSTOM_TOKEN_ISSUED_AT, issuedAt.getEpochSecond())));
    }

    @Override
    public void updateEmail(String subject, String email, boolean emailVerified) {
        try {
            firebaseAuth.updateUser(new com.google.firebase.auth.UserRecord.UpdateRequest(subject).setEmail(email)
                    .setEmailVerified(emailVerified));
        } catch (FirebaseAuthException e) {
            throw emailUpdateFailure(e.getAuthErrorCode());
        } catch (RuntimeException e) {
            throw new IdentityUnavailableException("IdP updateUser failed: " + e.getClass().getSimpleName(), null);
        }
    }

    /** {@code EMAIL_ALREADY_EXISTS} ⇒ email đã có người dùng khác; lỗi khác ⇒ IdP lỗi (TASK-045 FR-T045-2). */
    static RuntimeException emailUpdateFailure(AuthErrorCode code) {
        if (code == AuthErrorCode.EMAIL_ALREADY_EXISTS) {
            return new EmailAlreadyInUseException("IdP updateUser: email already exists");
        }
        return new IdentityUnavailableException("IdP updateUser failed: " + code, null);
    }

    private interface FirebaseCall<T> {
        T run() throws FirebaseAuthException;
    }

    /** Lỗi IdP ⇒ {@link IdentityUnavailableException}; thông điệp chỉ có tên thao tác và mã lỗi, không có dữ liệu. */
    private static <T> T call(String operation, FirebaseCall<T> work) {
        try {
            return work.run();
        } catch (FirebaseAuthException e) {
            throw new IdentityUnavailableException("IdP " + operation + " failed: " + e.getAuthErrorCode(), null);
        } catch (RuntimeException e) {
            throw new IdentityUnavailableException("IdP " + operation + " failed: " + e.getClass().getSimpleName(),
                    null);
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
        if (uid == null || uid.isBlank()) {
            throw new IdentityVerificationException(Reason.INVALID);
        }
        String provider = signInProviderOf(claims);
        SignInMethod method = mapSignInProvider(provider);
        String phone = claims == null || !(claims.get("phone_number") instanceof String s) || s.isBlank() ? null : s;
        boolean otp = "phone".equals(provider);
        if (method != SignInMethod.PHONE_PASSWORD && (email == null || email.isBlank())) {
            throw new IdentityVerificationException(Reason.INVALID);
        }
        // Token phone, custom đều phải mang số: custom token phát cho việc khác không thành tài khoản số
        if (method == SignInMethod.PHONE_PASSWORD && phone == null) {
            throw new IdentityVerificationException(Reason.INVALID);
        }
        String name = claims == null || !(claims.get("name") instanceof String n) || n.isBlank() ? null : n;
        return new VerifiedIdentity(uid, email, emailVerified, method, phone, otp, epochSecondsOf(claims, "iat"),
                epochSecondsOf(claims, "auth_time"), name, epochSecondsOf(claims, CUSTOM_TOKEN_ISSUED_AT));
    }

    /**
     * {@code account-api.md} v1.0 §1.1: {@code password} → {@code email_password}, {@code google.com} → {@code google},
     * {@code phone} (vừa OTP) và {@code custom} (sau §2.12) → {@code phone_password}; giá trị khác bị từ chối.
     */
    static SignInMethod mapSignInProvider(String signInProvider) {
        if ("password".equals(signInProvider)) {
            return SignInMethod.EMAIL_PASSWORD;
        }
        if ("google.com".equals(signInProvider)) {
            return SignInMethod.GOOGLE;
        }
        if ("phone".equals(signInProvider) || "custom".equals(signInProvider)) {
            return SignInMethod.PHONE_PASSWORD;
        }
        throw new IdentityVerificationException(Reason.INVALID);
    }

    private static java.time.Instant epochSecondsOf(Map<String, Object> claims, String claim) {
        if (claims != null && claims.get(claim) instanceof Number n) {
            return java.time.Instant.ofEpochSecond(n.longValue());
        }
        return null;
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
