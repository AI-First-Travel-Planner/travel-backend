package com.aitravelplanner.integrations.identity;

import com.aitravelplanner.integrations.identity.IdentityVerificationException.Reason;
import com.google.firebase.auth.AuthErrorCode;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-002 · FR-T002-6 · ánh xạ claim và mã lỗi Firebase, không cần Firebase thật. */
class FirebaseIdentityProviderMappingTest {

    @Test
    void signInProvider_password_mapsToEmailPassword() {
        VerifiedIdentity id = FirebaseIdentityProvider.toIdentity("uid-1", "a@example.com", false,
                Map.of("firebase", Map.of("sign_in_provider", "password")));
        assertThat(id.signInMethod()).isEqualTo(SignInMethod.EMAIL_PASSWORD);
        assertThat(id.subject()).isEqualTo("uid-1");
        assertThat(id.emailVerified()).isFalse();
    }

    @Test
    void signInProvider_google_mapsToGoogle() {
        VerifiedIdentity id = FirebaseIdentityProvider.toIdentity("uid-2", "b@example.com", true,
                Map.of("firebase", Map.of("sign_in_provider", "google.com")));
        assertThat(id.signInMethod()).isEqualTo(SignInMethod.GOOGLE);
    }

    @Test
    void unsupportedOrMissingProvider_isRejectedAsInvalid() {
        for (Map<String, Object> claims : java.util.List.<Map<String, Object>>of(
                Map.of("firebase", Map.of("sign_in_provider", "anonymous")),
                Map.of("firebase", Map.of()),
                Map.of())) {
            assertThatThrownBy(() -> FirebaseIdentityProvider.toIdentity("uid", "c@example.com", true, claims))
                    .isInstanceOf(IdentityVerificationException.class)
                    .extracting(e -> ((IdentityVerificationException) e).reason())
                    .isEqualTo(Reason.INVALID);
        }
    }

    /** TASK-044 TC-22: token vừa OTP ⇒ {@code phone_password} + {@code otp}; thiếu số ⇒ không hợp lệ. */
    @Test
    void signInProvider_phone_mapsToPhonePassword_otp() {
        VerifiedIdentity id = FirebaseIdentityProvider.toIdentity("uid-p", null, false,
                Map.of("firebase", Map.of("sign_in_provider", "phone"), "phone_number", "+84912345678",
                        "iat", 1_800_000_000L));
        assertThat(id.signInMethod()).isEqualTo(SignInMethod.PHONE_PASSWORD);
        assertThat(id.otp()).isTrue();
        assertThat(id.phoneNumber()).isEqualTo("+84912345678");
        assertThat(id.issuedAt()).isEqualTo(java.time.Instant.ofEpochSecond(1_800_000_000L));
        assertThat(id.toString()).doesNotContain("+84912345678");

        assertThatThrownBy(() -> FirebaseIdentityProvider.toIdentity("uid-p", null, false,
                Map.of("firebase", Map.of("sign_in_provider", "phone"))))
                .isInstanceOf(IdentityVerificationException.class);
    }

    /** TASK-044 TC-22: token sau {@code signInWithCustomToken} (§2.12) ⇒ {@code phone_password}, không {@code otp}. */
    @Test
    void signInProvider_custom_mapsToPhonePassword_notOtp_emailOptional() {
        VerifiedIdentity id = FirebaseIdentityProvider.toIdentity("uid-c", null, false,
                Map.of("firebase", Map.of("sign_in_provider", "custom"), "phone_number", "+84912345678"));
        assertThat(id.signInMethod()).isEqualTo(SignInMethod.PHONE_PASSWORD);
        assertThat(id.otp()).isFalse();
    }

    /** Token {@code custom} thiếu {@code phone_number} (custom token phát cho việc khác) ⇒ không hợp lệ. */
    @Test
    void signInProvider_custom_withoutPhoneNumber_isRejectedAsInvalid() {
        assertThatThrownBy(() -> FirebaseIdentityProvider.toIdentity("uid-c", "c@example.com", true,
                Map.of("firebase", Map.of("sign_in_provider", "custom"))))
                .isInstanceOf(IdentityVerificationException.class);
    }

    @Test
    void missingEmail_isRejectedAsInvalid() {
        assertThatThrownBy(() -> FirebaseIdentityProvider.toIdentity("uid", null, true,
                Map.of("firebase", Map.of("sign_in_provider", "password"))))
                .isInstanceOf(IdentityVerificationException.class);
    }

    @Test
    void authErrorCodes_mapToReasons() {
        assertThat(FirebaseIdentityProvider.reasonFor(AuthErrorCode.EXPIRED_ID_TOKEN)).isEqualTo(Reason.EXPIRED);
        assertThat(FirebaseIdentityProvider.reasonFor(AuthErrorCode.CERTIFICATE_FETCH_FAILED))
                .isEqualTo(Reason.UNAVAILABLE);
        assertThat(FirebaseIdentityProvider.reasonFor(AuthErrorCode.INVALID_ID_TOKEN)).isEqualTo(Reason.INVALID);
        assertThat(FirebaseIdentityProvider.reasonFor(AuthErrorCode.REVOKED_ID_TOKEN)).isEqualTo(Reason.INVALID);
        assertThat(FirebaseIdentityProvider.reasonFor(null)).isEqualTo(Reason.INVALID);
    }

    @Test
    void identityToString_hidesPii() {
        VerifiedIdentity id = new VerifiedIdentity("uid-secret", "pii@example.com", true, SignInMethod.GOOGLE);
        assertThat(id.toString()).doesNotContain("uid-secret").doesNotContain("pii@example.com");
    }

    /** TASK-017 FR-T017-6: danh tính không còn ở IdP ⇒ coi như đã xoá; lỗi khác ⇒ chưa xoá được. */
    @Test
    void deleteUser_userNotFound_countsAsDeleted_otherErrorsDoNot() {
        assertThat(FirebaseIdentityProvider.isAlreadyDeleted(com.google.firebase.auth.AuthErrorCode.USER_NOT_FOUND))
                .isTrue();
        assertThat(FirebaseIdentityProvider.isAlreadyDeleted(null)).isFalse();
        assertThat(FirebaseIdentityProvider.isAlreadyDeleted(
                com.google.firebase.auth.AuthErrorCode.CERTIFICATE_FETCH_FAILED)).isFalse();
    }

    /** TASK-066 TC-10: claim {@code auth_time} (giây) ⇒ {@code authTime}; thiếu ⇒ {@code null}. */
    @Test
    void authTimeClaim_mapsToAuthTime_missingIsNull() {
        VerifiedIdentity id = FirebaseIdentityProvider.toIdentity("uid-1", "a@example.com", false,
                Map.of("firebase", Map.of("sign_in_provider", "password"), "auth_time", 1_800_000_000L,
                        "iat", 1_800_003_600L));
        assertThat(id.authTime()).isEqualTo(java.time.Instant.ofEpochSecond(1_800_000_000L));
        assertThat(id.issuedAt()).isEqualTo(java.time.Instant.ofEpochSecond(1_800_003_600L));

        VerifiedIdentity noAuthTime = FirebaseIdentityProvider.toIdentity("uid-1", "a@example.com", false,
                Map.of("firebase", Map.of("sign_in_provider", "password")));
        assertThat(noAuthTime.authTime()).isNull();
    }

    /** TASK-185 TC-13: claim {@code ct_iat} (giây) ⇒ {@code customTokenIssuedAt}; thiếu hoặc sai kiểu ⇒ {@code null}. */
    @Test
    void ctIatClaim_mapsToCustomTokenIssuedAt_missingOrWrongTypeIsNull() {
        Map<String, Object> custom = Map.of("sign_in_provider", "custom");
        assertThat(FirebaseIdentityProvider.toIdentity("uid-c", null, false, Map.of("firebase", custom,
                "phone_number", "+84912345678", "ct_iat", 1_800_000_000L)).customTokenIssuedAt())
                .isEqualTo(java.time.Instant.ofEpochSecond(1_800_000_000L));
        assertThat(FirebaseIdentityProvider.toIdentity("uid-c", null, false, Map.of("firebase", custom,
                "phone_number", "+84912345678")).customTokenIssuedAt()).isNull();
        assertThat(FirebaseIdentityProvider.toIdentity("uid-c", null, false, Map.of("firebase", custom,
                "phone_number", "+84912345678", "ct_iat", "1800000000")).customTokenIssuedAt()).isNull();
    }

    /** TASK-067 TC-12: claim {@code name} ⇒ {@code displayName}; thiếu ⇒ {@code null}. */
    @Test
    void nameClaim_mapsToDisplayName_missingIsNull() {
        VerifiedIdentity named = FirebaseIdentityProvider.toIdentity("uid-1", "a@gmail.com", true,
                Map.of("firebase", Map.of("sign_in_provider", "google.com"), "name", "An Nguyễn"));
        assertThat(named.displayName()).isEqualTo("An Nguyễn");

        VerifiedIdentity unnamed = FirebaseIdentityProvider.toIdentity("uid-1", "a@gmail.com", true,
                Map.of("firebase", Map.of("sign_in_provider", "google.com")));
        assertThat(unnamed.displayName()).isNull();
    }

    /** TASK-066 TC-13: chỉ gỡ khi danh tính có nhà cung cấp {@code password}. */
    @Test
    void hasPasswordProvider_onlyWhenPasswordLinked() {
        com.google.firebase.auth.UserInfo google = org.mockito.Mockito.mock(com.google.firebase.auth.UserInfo.class);
        org.mockito.Mockito.when(google.getProviderId()).thenReturn("google.com");
        com.google.firebase.auth.UserInfo password = org.mockito.Mockito.mock(com.google.firebase.auth.UserInfo.class);
        org.mockito.Mockito.when(password.getProviderId()).thenReturn("password");

        assertThat(FirebaseIdentityProvider.hasPasswordProvider(null)).isFalse();
        assertThat(FirebaseIdentityProvider.hasPasswordProvider(new com.google.firebase.auth.UserInfo[0])).isFalse();
        assertThat(FirebaseIdentityProvider.hasPasswordProvider(new com.google.firebase.auth.UserInfo[]{google})).isFalse();
        assertThat(FirebaseIdentityProvider.hasPasswordProvider(
                new com.google.firebase.auth.UserInfo[]{google, password})).isTrue();
    }

    // TASK-045 TC-19
    @Test
    void emailUpdateFailure_emailExists_inUse_otherwiseUnavailable() {
        assertThat(FirebaseIdentityProvider.emailUpdateFailure(com.google.firebase.auth.AuthErrorCode.EMAIL_ALREADY_EXISTS))
                .isInstanceOf(EmailAlreadyInUseException.class);
        assertThat(FirebaseIdentityProvider.emailUpdateFailure(com.google.firebase.auth.AuthErrorCode.USER_NOT_FOUND))
                .isInstanceOf(IdentityUnavailableException.class);
        assertThat(FirebaseIdentityProvider.emailUpdateFailure(null))
                .isInstanceOf(IdentityUnavailableException.class);
    }
}
