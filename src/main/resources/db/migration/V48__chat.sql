-- TASK-193, TASK-194 · Nhắn riêng hai người (chat-api.md v0.1).

CREATE TABLE chat_conversation (
    id              uuid        PRIMARY KEY,
    -- Cặp xếp thứ tự nên hai chiều là một dòng; NULL ⇒ người đó đã xoá tài khoản
    low_account_id  uuid        REFERENCES account (id) ON DELETE SET NULL,
    high_account_id uuid        REFERENCES account (id) ON DELETE SET NULL,
    last_seq        bigint      NOT NULL DEFAULT 0,
    last_sync_seq   bigint      NOT NULL DEFAULT 0,
    last_message_at timestamptz,
    created_at      timestamptz NOT NULL,
    CONSTRAINT uq_chat_conversation_pair UNIQUE (low_account_id, high_account_id),
    CONSTRAINT ck_chat_conversation_pair CHECK (low_account_id < high_account_id)
);

CREATE INDEX ix_chat_conversation_high ON chat_conversation (high_account_id);

CREATE TABLE chat_member (
    conversation_id uuid        NOT NULL REFERENCES chat_conversation (id) ON DELETE CASCADE,
    account_id      uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    -- Lúc tự mở cuộc: có thì thấy cuộc cả khi chưa có tin
    opened_at       timestamptz,
    last_read_seq   bigint      NOT NULL DEFAULT 0,
    is_muted        boolean     NOT NULL DEFAULT false,
    CONSTRAINT pk_chat_member PRIMARY KEY (conversation_id, account_id)
);

CREATE INDEX ix_chat_member_account ON chat_member (account_id);

CREATE TABLE chat_message (
    id                uuid        PRIMARY KEY,
    conversation_id   uuid        NOT NULL REFERENCES chat_conversation (id) ON DELETE CASCADE,
    sender_id         uuid        REFERENCES account (id) ON DELETE SET NULL,
    client_message_id uuid        NOT NULL,
    seq               bigint      NOT NULL,
    sync_seq          bigint      NOT NULL,
    kind              varchar(16) NOT NULL,
    text              varchar(2000),
    -- Chữ thường, bỏ dấu; xoá cùng lúc thu hồi
    text_search       text,
    media_id          uuid        REFERENCES media (id) ON DELETE SET NULL,
    -- Không cascade: nơi có trong tin chỉ được ẩn, không được xoá (ChatPlaceUsage)
    place_id          uuid        REFERENCES place (id),
    destination_id    uuid        REFERENCES destination (id),
    -- Không khoá ngoại: bài nằm ở hai bảng của module community
    post_id           uuid,
    reply_to_id       uuid        REFERENCES chat_message (id) ON DELETE SET NULL,
    recalled_at       timestamptz,
    created_at        timestamptz NOT NULL,
    CONSTRAINT uq_chat_message_seq UNIQUE (conversation_id, seq),
    CONSTRAINT uq_chat_message_sync_seq UNIQUE (conversation_id, sync_seq),
    CONSTRAINT uq_chat_message_client UNIQUE (conversation_id, sender_id, client_message_id),
    CONSTRAINT uq_chat_message_media UNIQUE (media_id),
    CONSTRAINT ck_chat_message_kind CHECK (kind IN ('text', 'image', 'place', 'post')),
    CONSTRAINT ck_chat_message_recalled CHECK (recalled_at IS NULL OR num_nonnulls(text, text_search, media_id,
        place_id, destination_id, post_id) = 0)
);

CREATE INDEX ix_chat_message_sender ON chat_message (sender_id, created_at);
CREATE INDEX ix_chat_message_place ON chat_message (place_id) WHERE place_id IS NOT NULL;
CREATE INDEX ix_chat_message_reply_to ON chat_message (reply_to_id) WHERE reply_to_id IS NOT NULL;

CREATE TABLE chat_heart (
    message_id uuid NOT NULL REFERENCES chat_message (id) ON DELETE CASCADE,
    account_id uuid NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    CONSTRAINT pk_chat_heart PRIMARY KEY (message_id, account_id)
);

CREATE INDEX ix_chat_heart_account ON chat_heart (account_id);
