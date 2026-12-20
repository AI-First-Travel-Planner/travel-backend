-- TASK-068 · Hộp thông báo (notification-api.md v0.1 §2.1–2.4, §2.6, §3.7; CR-009).
-- Xoá tài khoản: hộp của người đó, công tắc đi theo FK cascade; người làm bị xoá khỏi nhóm gộp, thông báo cộng đồng
-- không còn người làm nào thì xoá theo (trigger). Đích (chuyến, bài, bình luận) không có FK: đích mất ⇒ hiện
-- "không còn" (target.available = false), không xoá thông báo.

CREATE TABLE notification (
    id                uuid        PRIMARY KEY,
    recipient_id      uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    type              varchar(40) NOT NULL,
    target_kind       varchar(20) NOT NULL,
    trip_id           uuid,
    job_id            uuid,
    post_id           uuid,
    comment_id        uuid,
    target_account_id uuid,
    option_count      smallint,
    destination_label varchar(300),
    created_at        timestamptz NOT NULL,
    read_at           timestamptz,
    CONSTRAINT ck_notification_type CHECK (type IN ('plan.job.completed', 'profile.follower.new',
        'feed.like.received', 'feed.comment.received', 'feed.reply.received')),
    CONSTRAINT ck_notification_target_kind CHECK (target_kind IN ('plan_options', 'profile', 'post'))
);

CREATE INDEX ix_notification_recipient_created ON notification (recipient_id, created_at DESC);
CREATE INDEX ix_notification_created ON notification (created_at);

-- Người làm của một thông báo; lượt thích gộp có nhiều dòng. Thông báo của hệ thống không có dòng nào.
CREATE TABLE notification_actor (
    notification_id uuid        NOT NULL REFERENCES notification (id) ON DELETE CASCADE,
    actor_id        uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    acted_at        timestamptz NOT NULL,
    CONSTRAINT pk_notification_actor PRIMARY KEY (notification_id, actor_id)
);

CREATE INDEX ix_notification_actor_actor ON notification_actor (actor_id);

CREATE FUNCTION notification_drop_without_actor() RETURNS trigger AS $$
BEGIN
    DELETE FROM notification n
    WHERE n.id = OLD.notification_id
      AND n.type <> 'plan.job.completed'
      AND NOT EXISTS (SELECT 1 FROM notification_actor a WHERE a.notification_id = OLD.notification_id);
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER tg_notification_actor_deleted
    AFTER DELETE ON notification_actor
    FOR EACH ROW EXECUTE FUNCTION notification_drop_without_actor();

-- Công tắc đẩy (§3.4). Chưa có dòng ⇒ giá trị mặc định.
CREATE TABLE notification_settings (
    account_id   uuid        PRIMARY KEY REFERENCES account (id) ON DELETE CASCADE,
    trip_changes boolean     NOT NULL,
    community    boolean     NOT NULL,
    updated_at   timestamptz NOT NULL
);
