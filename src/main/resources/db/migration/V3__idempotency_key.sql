-- TASK-003 · Khoá chống gửi trùng cho mọi POST tạo dữ liệu hoặc gọi AI (R-BE-02, ADR-E02 Decision 6).
-- Không có FK về account: POST /account/me chạy khi tài khoản chưa tồn tại, phạm vi khoá theo sub của IdP.

CREATE TABLE idempotency_key (
    id              uuid         PRIMARY KEY,
    scope           varchar(160) NOT NULL,
    method          varchar(8)   NOT NULL,
    path            varchar(255) NOT NULL,
    idem_key        varchar(64)  NOT NULL,
    request_hash    varchar(64)  NOT NULL,
    state           varchar(16)  NOT NULL,
    response_status integer,
    response_body   text,
    created_at      timestamptz  NOT NULL,
    expires_at      timestamptz  NOT NULL,
    CONSTRAINT uq_idempotency_key UNIQUE (scope, method, path, idem_key),
    CONSTRAINT ck_idempotency_key_state CHECK (state IN ('in_progress', 'completed'))
);

CREATE INDEX ix_idempotency_key_expires_at ON idempotency_key (expires_at);
