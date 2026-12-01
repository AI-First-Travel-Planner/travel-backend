-- TASK-017 · Đăng xuất và xoá tài khoản trong ứng dụng (account-api.md v0.2 §2.6, §2.9; data-model.md §4.1, §4.4).
-- Module sở hữu: account.

-- Token đã đăng xuất: chỉ lưu SHA-256, tới hết hạn token. Thu hồi theo từng token (thiết bị khác không bị ảnh hưởng).
CREATE TABLE revoked_token (
    token_hash varchar(64)  PRIMARY KEY,
    account_id uuid         NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    expires_at timestamptz  NOT NULL
);

CREATE INDEX ix_revoked_token_expires_at ON revoked_token (expires_at);

-- Nhật ký xoá: KHÔNG FK (phải còn sau khi tài khoản bị xoá — DB-09 ngoại lệ có chủ đích), không dữ liệu cá nhân.
-- idp_deleted_at NULL = bước xoá danh tính IdP chưa xong; gọi lại DELETE /account/me chạy tiếp bước đó.
CREATE TABLE deletion_log (
    id             uuid         PRIMARY KEY,
    account_hash   varchar(128) NOT NULL,
    requested_via  varchar(8)   NOT NULL,
    deleted_at     timestamptz  NOT NULL,
    idp_deleted_at timestamptz,
    purge_after    timestamptz  NOT NULL,
    CONSTRAINT uq_deletion_log_account_hash UNIQUE (account_hash),
    CONSTRAINT ck_deletion_log_requested_via CHECK (requested_via IN ('app', 'web'))
);

CREATE INDEX ix_deletion_log_purge_after ON deletion_log (purge_after);
