-- TASK-206 · Cuộc La Cà của từng chuyến đã chọn phương án (assistant-api.md v0.6 §2.4, §2.5; CR-024).
-- Giữ tới khi xoá chuyến hoặc tài khoản, không bị dọn sau 2 giờ. Cuộc đang có giữ nguyên cách cũ.
ALTER TABLE assistant_conversation ADD COLUMN is_kept boolean NOT NULL DEFAULT false;
ALTER TABLE assistant_conversation ADD CONSTRAINT ck_assistant_conversation_kept CHECK (NOT is_kept OR trip_id IS NOT NULL);
CREATE UNIQUE INDEX uq_assistant_conversation_kept ON assistant_conversation (trip_id) WHERE is_kept;
