-- TASK-073 · Trợ lý La Cà (assistant-api.md v0.1; CR-011).
-- Câu người dùng gõ là dữ liệu cá nhân: đi theo FK tài khoản và chuyến đi, không ghi log.

CREATE TABLE assistant_conversation (
    id              uuid        PRIMARY KEY,
    account_id      uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    -- Trống ⇒ hỏi chung
    trip_id         uuid        REFERENCES trip (id) ON DELETE CASCADE,
    title           varchar(61) NOT NULL,
    created_at      timestamptz NOT NULL,
    last_message_at timestamptz NOT NULL,
    -- Xoá mềm để hoàn tác trong 30 giây, sau đó dọn hẳn
    deleted_at      timestamptz
);

CREATE INDEX ix_assistant_conversation_account ON assistant_conversation (account_id, last_message_at DESC);
CREATE INDEX ix_assistant_conversation_trip ON assistant_conversation (trip_id) WHERE trip_id IS NOT NULL;
CREATE INDEX ix_assistant_conversation_deleted ON assistant_conversation (deleted_at) WHERE deleted_at IS NOT NULL;

CREATE TABLE assistant_message (
    id                 uuid        PRIMARY KEY,
    conversation_id    uuid        NOT NULL REFERENCES assistant_conversation (id) ON DELETE CASCADE,
    -- Thứ tự trong cuộc: câu hỏi và trả lời của nó ghi cùng lúc
    seq                bigint      GENERATED ALWAYS AS IDENTITY,
    role               varchar(20) NOT NULL,
    status             varchar(20) NOT NULL,
    unsupported_reason varchar(30),
    content            text,
    suggestions        jsonb,
    proposal           jsonb,
    -- Ngày (giờ Việt Nam) đã trừ lượt, để hoàn đúng ngày
    quota_day          date,
    created_at         timestamptz NOT NULL,
    completed_at       timestamptz,
    CONSTRAINT ck_assistant_message_role CHECK (role IN ('user', 'assistant')),
    CONSTRAINT ck_assistant_message_status CHECK (status IN ('pending', 'completed', 'unsupported', 'failed')),
    CONSTRAINT ck_assistant_message_user CHECK (role = 'assistant' OR status = 'completed'),
    CONSTRAINT ck_assistant_message_reason CHECK ((status = 'unsupported') = (unsupported_reason IS NOT NULL)),
    CONSTRAINT ck_assistant_message_completed CHECK ((status = 'pending') = (completed_at IS NULL))
);

CREATE INDEX ix_assistant_message_conversation ON assistant_message (conversation_id, seq);
CREATE UNIQUE INDEX uq_assistant_message_pending ON assistant_message (conversation_id) WHERE status = 'pending';
CREATE INDEX ix_assistant_message_pending ON assistant_message (created_at) WHERE status = 'pending';

CREATE TABLE assistant_quota (
    account_id uuid    NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    day        date    NOT NULL,
    used       integer NOT NULL,
    -- Số lần gọi AI, không hoàn: chặn chi phí khi câu được hoàn lượt
    calls      integer NOT NULL DEFAULT 0,
    PRIMARY KEY (account_id, day),
    CONSTRAINT ck_assistant_quota_used CHECK (used >= 0 AND calls >= 0)
);
