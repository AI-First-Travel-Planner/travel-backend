-- TASK-214 · Nhóm chat của chuyến (chat-api.md v0.3 §1.5, CR-027).
-- Cuộc của một chuyến thì trip_id có giá trị, hai cột cặp rỗng. Cuộc hai người giữ như cũ.

ALTER TABLE chat_conversation
    ADD COLUMN trip_id uuid REFERENCES trip (id) ON DELETE CASCADE,
    ADD CONSTRAINT uq_chat_conversation_trip UNIQUE (trip_id),
    ADD CONSTRAINT ck_chat_conversation_kind CHECK (trip_id IS NULL
        OR (low_account_id IS NULL AND high_account_id IS NULL));

ALTER TABLE chat_member
    -- Chỉ thấy tin có seq lớn hơn mốc này; cuộc hai người luôn 0
    ADD COLUMN joined_seq bigint NOT NULL DEFAULT 0;

ALTER TABLE chat_message
    -- Nơi tự thêm của chuyến; nơi trong danh mục vẫn ở place_id
    ADD COLUMN custom_place_id uuid REFERENCES itinerary_custom_place (id) ON DELETE SET NULL,
    ADD CONSTRAINT ck_chat_message_custom_place CHECK (custom_place_id IS NULL
        OR (place_id IS NULL AND recalled_at IS NULL));

CREATE INDEX ix_chat_message_custom_place ON chat_message (custom_place_id) WHERE custom_place_id IS NOT NULL;
