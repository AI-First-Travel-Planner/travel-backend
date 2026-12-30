-- TASK-203 · Công tắc đẩy tin nhắn riêng (notification-api.md v0.2 §3.4; CR-026). Mặc định tắt, kể cả tài khoản cũ.

ALTER TABLE notification_settings
    ADD COLUMN messages boolean NOT NULL DEFAULT false;
