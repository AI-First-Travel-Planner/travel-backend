-- TASK-003 · Tài khoản ATP và bản ghi đồng ý 18+ (account-api.md v0.2 §2.2, §3.1; ADR-E02 Decision 2, 6).
-- Không lưu mật khẩu: danh tính và mật khẩu do Firebase Authentication giữ (AC-F01.4, NFR-ATP-01).

CREATE TABLE account (
    id                   uuid         PRIMARY KEY,
    firebase_uid         varchar(128) NOT NULL,
    email                varchar(254) NOT NULL,
    email_verification   varchar(16)  NOT NULL,
    sign_in_methods      varchar(32)[] NOT NULL,
    sessions_valid_after timestamptz,
    created_at           timestamptz  NOT NULL,
    updated_at           timestamptz  NOT NULL,
    CONSTRAINT uq_account_firebase_uid UNIQUE (firebase_uid),
    CONSTRAINT ck_account_email_verification
        CHECK (email_verification IN ('verified', 'unverified', 'not_required')),
    CONSTRAINT ck_account_sign_in_methods_not_empty CHECK (cardinality(sign_in_methods) >= 1)
);

-- Email không UNIQUE: xoá tài khoản rồi đăng ký lại cùng email là tài khoản mới (AC-F08.4).

CREATE TABLE consent (
    id            uuid        PRIMARY KEY,
    account_id    uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    terms_version varchar(32) NOT NULL,
    accepted_at   timestamptz NOT NULL
);

CREATE INDEX ix_consent_account_id ON consent (account_id);
