-- TASK-044 · Tài khoản số điện thoại + mật khẩu (account-api.md v1.0 §2.11–2.13, ADR-E06 sửa 16/12/2026 P2).
-- Module sở hữu: account. Mật khẩu vẫn chỉ Firebase giữ; không có cột mật khẩu.

ALTER TABLE account ALTER COLUMN email DROP NOT NULL;

ALTER TABLE account ADD COLUMN phone_number varchar(16);
ALTER TABLE account ADD CONSTRAINT uq_account_phone_number UNIQUE (phone_number);
ALTER TABLE account ADD CONSTRAINT ck_account_phone_number CHECK (phone_number ~ '^\+84[0-9]{9}$');
ALTER TABLE account ADD CONSTRAINT ck_account_email_or_phone CHECK (email IS NOT NULL OR phone_number IS NOT NULL);

-- Đếm sai mật khẩu của POST /account/sessions: khoá là HMAC của số đã chuẩn hoá, không lưu số.
-- Không FK: đếm cả số chưa đăng ký (không tiết lộ số đã có tài khoản).
CREATE TABLE sign_in_attempt (
    key_hash     varchar(64)  PRIMARY KEY,
    failed_count smallint     NOT NULL DEFAULT 0,
    locked_until timestamptz,
    updated_at   timestamptz  NOT NULL,
    CONSTRAINT ck_sign_in_attempt_failed_count CHECK (failed_count >= 0)
);

CREATE INDEX ix_sign_in_attempt_updated_at ON sign_in_attempt (updated_at);
