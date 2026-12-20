-- TASK-070 · Ảnh dùng chung (media-api.md v0.1.1 §2.1–2.4, §3; CR-008, ADR-E11).
-- Xoá tài khoản: bản ghi ảnh đi theo FK cascade; trước đó Backend chép store_public_id vào media_store_deletion
-- (không FK) để xoá byte ảnh ở kho trong vòng 7 ngày. Không lưu tên tệp gốc, chữ ký, URL ký.

CREATE TABLE media (
    id                    uuid         PRIMARY KEY,
    account_id            uuid         NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    kind                  varchar(30)  NOT NULL,
    status                varchar(20)  NOT NULL,
    moderation            varchar(20)  NOT NULL,
    rejection_reason      varchar(30),
    failure_reason        varchar(30),
    content_type          varchar(20)  NOT NULL,
    size_bytes            bigint       NOT NULL,
    width                 integer,
    height                integer,
    -- Mã ở kho, tách khỏi id: ẩn ảnh = đổi sang mã ngẫu nhiên (ADR-E11 mục 5)
    store_public_id       varchar(255) NOT NULL,
    upload_expires_at     timestamptz  NOT NULL,
    created_at            timestamptz  NOT NULL,
    processing_at         timestamptz,
    moderation_checked_at timestamptz,
    ready_at              timestamptz,
    updated_at            timestamptz  NOT NULL,
    CONSTRAINT uq_media_store_public_id UNIQUE (store_public_id),
    CONSTRAINT ck_media_kind CHECK (kind IN ('trip_cover', 'trip_memory', 'receipt', 'assistant_attachment',
        'checkin', 'avatar', 'chat_image', 'contribution')),
    CONSTRAINT ck_media_status CHECK (status IN ('awaiting_upload', 'processing', 'ready', 'rejected', 'failed')),
    CONSTRAINT ck_media_moderation CHECK (moderation IN ('not_required', 'pending', 'passed', 'failed')),
    CONSTRAINT ck_media_rejection CHECK (rejection_reason IS NULL OR rejection_reason IN ('too_large',
        'unsupported_type', 'unreadable_image', 'moderation_failed')),
    CONSTRAINT ck_media_failure CHECK (failure_reason IS NULL OR failure_reason IN ('gps_strip_failed',
        'moderation_timeout')),
    CONSTRAINT ck_media_failure_iff_failed CHECK ((status = 'failed') = (failure_reason IS NOT NULL)),
    CONSTRAINT ck_media_rejection_iff_rejected CHECK ((status = 'rejected') = (rejection_reason IS NOT NULL))
);

CREATE INDEX ix_media_account_created ON media (account_id, created_at);
CREATE INDEX ix_media_created ON media (created_at);
CREATE INDEX ix_media_processing ON media (processing_at) WHERE status = 'processing';

-- Hàng chờ xoá byte ảnh ở kho (ADR-E11 mục 6). Xoá xong hoặc kho báo không có ⇒ xoá dòng.
CREATE TABLE media_store_deletion (
    id              uuid         PRIMARY KEY,
    store_public_id varchar(255) NOT NULL,
    created_at      timestamptz  NOT NULL,
    next_attempt_at timestamptz  NOT NULL,
    attempts        smallint     NOT NULL DEFAULT 0,
    -- Kho nhận chữ ký tới 1 giờ: xoá xong trước mốc này thì xoá lại một lần ở mốc này, phòng app tải lại bằng chữ ký cũ
    final_sweep_at  timestamptz  NOT NULL,
    CONSTRAINT uq_media_store_deletion_public_id UNIQUE (store_public_id)
);

CREATE INDEX ix_media_store_deletion_due ON media_store_deletion (next_attempt_at);
