-- TASK-204 · Thông báo tin nhắn riêng (notification-api.md v0.2 §1.3, §3.2, §3.7; CR-026).
-- conversation_id không có khoá ngoại: bảng của module chat. Người gửi hoặc người nhận xoá tài khoản thì dòng đi theo
-- account và notification_actor như các loại khác.

ALTER TABLE notification
    ADD COLUMN conversation_id  uuid,
    -- Số tin và số thứ tự tin cuối của nhóm gộp
    ADD COLUMN message_count    integer,
    ADD COLUMN last_message_seq bigint,
    DROP CONSTRAINT ck_notification_type,
    DROP CONSTRAINT ck_notification_target_kind,
    ADD CONSTRAINT ck_notification_type CHECK (type IN ('plan.job.completed', 'profile.follower.new',
        'feed.like.received', 'feed.comment.received', 'feed.reply.received', 'chat.message.received')),
    ADD CONSTRAINT ck_notification_target_kind CHECK (target_kind IN ('plan_options', 'profile', 'post',
        'chat_conversation')),
    ADD CONSTRAINT ck_notification_chat CHECK (num_nonnulls(conversation_id, message_count, last_message_seq)
        = CASE WHEN type = 'chat.message.received' THEN 3 ELSE 0 END);

CREATE INDEX ix_notification_conversation ON notification (recipient_id, conversation_id, created_at DESC)
    WHERE conversation_id IS NOT NULL;
