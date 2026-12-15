package com.aitravelplanner.social.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.social.persistence.SocialProfileEntity;
import com.aitravelplanner.social.persistence.SocialProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Hồ sơ công khai Social: tạo/cập nhật, chuẩn hoá chuỗi, kiểm độ dài và lỗi không tìm thấy. */
class SocialProfileServiceTest {

    private static final UUID ME = UUID.fromString("0192f000-0000-7000-8000-0000000000a1");

    private SocialProfileRepository profiles;
    private SocialProfileService service;

    @BeforeEach
    void setUp() {
        profiles = mock(SocialProfileRepository.class);
        service = new SocialProfileService(profiles);
    }

    private static void assertCode(Throwable t, ErrorCode code) {
        assertThat(t).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    @Test
    void requireByAccountId_missing_throwsNotFound() {
        when(profiles.findById(ME)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.requireByAccountId(ME))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_NOT_FOUND));
    }

    @Test
    void upsert_trimsAndNullifiesBlankOptionalFields() {
        when(profiles.findById(ME)).thenReturn(Optional.empty());
        when(profiles.save(any())).thenAnswer(i -> i.getArgument(0));

        SocialProfileEntity saved = service.upsert(ME, "  Minh Anh  ", "   ", " ");

        assertThat(saved.getAccountId()).isEqualTo(ME);
        assertThat(saved.getDisplayName()).isEqualTo("Minh Anh");
        assertThat(saved.getAvatarUrl()).isNull();
        assertThat(saved.getBio()).isNull();
    }

    @Test
    void upsert_rejectsInvalidLengths_andBlankDisplayName() {
        assertThatThrownBy(() -> service.upsert(ME, " ", null, null))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));
        assertThatThrownBy(() -> service.upsert(ME, "a".repeat(121), null, null))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));
        assertThatThrownBy(() -> service.upsert(ME, "Ok", "https://x/" + "a".repeat(1020), null))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));
        assertThatThrownBy(() -> service.upsert(ME, "Ok", null, "a".repeat(501)))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));

        verify(profiles, never()).save(any());
    }

    @Test
    void displayNamesOf_emptyInput_runsNoQuery() {
        assertThat(service.displayNamesOf(List.of())).isEmpty();
        assertThat(service.displayNameOf(null)).isNull();

        verify(profiles, never()).findByAccountIdIn(any());
    }
}
