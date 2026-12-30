-- TASK-205 · Thông tin chuyến gom được trong cuộc hỏi chung (assistant-api.md v0.5 §3.8; CR-024).
-- Ảnh chụp sau mỗi lần cập nhật; bản mới nhất của cuộc là bản đang dùng. Xoá cùng tin nhắn.
ALTER TABLE assistant_message ADD COLUMN trip_draft jsonb;
