package com.aitravelplanner.account.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-044 §10 TC-24 — chuẩn hoá số điện thoại Việt Nam (FR-T044-5, FR-T044-6). */
class PhoneNumbersTest {

    @Test
    void normalize_acceptsE164AndLocalForm() {
        assertThat(PhoneNumbers.normalize("+84912345678")).isEqualTo("+84912345678");
        assertThat(PhoneNumbers.normalize("0912345678")).isEqualTo("+84912345678");
    }

    @Test
    void normalize_rejectsOtherForms() {
        assertThat(PhoneNumbers.normalize("+8491234567")).isNull();
        assertThat(PhoneNumbers.normalize("84912345678")).isNull();
        assertThat(PhoneNumbers.normalize("+14155550100")).isNull();
        assertThat(PhoneNumbers.normalize("091234567")).isNull();
        assertThat(PhoneNumbers.normalize("09123456789")).isNull();
        assertThat(PhoneNumbers.normalize("+84 912 345 678")).isNull();
        assertThat(PhoneNumbers.normalize("")).isNull();
        assertThat(PhoneNumbers.normalize(null)).isNull();
    }

    @Test
    void isSupported_onlyVietnameseE164() {
        assertThat(PhoneNumbers.isSupported("+84912345678")).isTrue();
        assertThat(PhoneNumbers.isSupported("0912345678")).isFalse();
        assertThat(PhoneNumbers.isSupported("+14155550100")).isFalse();
        assertThat(PhoneNumbers.isSupported(null)).isFalse();
    }

    @Test
    void internalEmail_dropsPlus() {
        assertThat(PhoneNumbers.internalEmail("+84912345678")).isEqualTo("84912345678@phone.invalid");
    }
}
