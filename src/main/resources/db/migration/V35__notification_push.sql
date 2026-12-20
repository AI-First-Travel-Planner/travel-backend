-- TASK-069 · Máy nhận đẩy và hàng chờ đẩy FCM (notification-api.md v0.1 §2.5, §3.6, §3.7; ADR-E12).
-- Xoá tài khoản: máy, hàng chờ đi theo FK cascade. Token FCM nhạy cảm: không ghi log.

CREATE TABLE notification_device (
    device_id   uuid          PRIMARY KEY,
    account_id  uuid          NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    fcm_token   varchar(4096) NOT NULL,
    permission  varchar(10)   NOT NULL,
    platform    varchar(10)   NOT NULL,
    app_version varchar(32)   NOT NULL,
    created_at  timestamptz   NOT NULL,
    updated_at  timestamptz   NOT NULL,
    CONSTRAINT ck_notification_device_permission CHECK (permission IN ('granted', 'denied', 'unknown')),
    CONSTRAINT ck_notification_device_platform CHECK (platform IN ('android'))
);

-- Token duy nhất theo băm: btree không nhận khoá dài tới 4096 ký tự.
CREATE UNIQUE INDEX uq_notification_device_token ON notification_device (md5(fcm_token));
CREATE INDEX ix_notification_device_account ON notification_device (account_id);
CREATE INDEX ix_notification_device_updated ON notification_device (updated_at);

-- Mỗi dòng: một thông báo tới một máy. Gửi xong hoặc bỏ ⇒ xoá dòng.
CREATE TABLE push_outbox (
    id              uuid        PRIMARY KEY,
    notification_id uuid        NOT NULL REFERENCES notification (id) ON DELETE CASCADE,
    device_id       uuid        NOT NULL REFERENCES notification_device (device_id) ON DELETE CASCADE,
    created_at      timestamptz NOT NULL,
    next_attempt_at timestamptz NOT NULL,
    attempts        smallint    NOT NULL DEFAULT 0,
    lease_until     timestamptz,
    CONSTRAINT uq_push_outbox_notification_device UNIQUE (notification_id, device_id)
);

CREATE INDEX ix_push_outbox_due ON push_outbox (next_attempt_at);
CREATE INDEX ix_push_outbox_device ON push_outbox (device_id);

-- Lúc thông báo được xếp đẩy (giới hạn 60 lần mỗi giờ mỗi người, §1.3). NULL = không đẩy.
ALTER TABLE notification ADD COLUMN pushed_at timestamptz;
CREATE INDEX ix_notification_recipient_pushed ON notification (recipient_id, pushed_at) WHERE pushed_at IS NOT NULL;
