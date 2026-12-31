-- TASK-212 · Đi cùng nhau (collab-api.md v0.1, CR-027). Trưởng nhóm là trip.account_id, không có dòng ở trip_member.

CREATE TABLE trip_member (
    id         uuid        PRIMARY KEY,
    trip_id    uuid        NOT NULL REFERENCES trip (id) ON DELETE CASCADE,
    -- Trống với người chỉ có tên
    account_id uuid        REFERENCES account (id) ON DELETE CASCADE,
    name       varchar(60),
    role       varchar(16) NOT NULL,
    joined_at  timestamptz NOT NULL,
    CONSTRAINT ck_trip_member_role CHECK (role IN ('editor', 'viewer', 'named_only')),
    CONSTRAINT ck_trip_member_named CHECK (CASE WHEN role = 'named_only' THEN account_id IS NULL AND name IS NOT NULL
        ELSE account_id IS NOT NULL AND name IS NULL END),
    CONSTRAINT uq_trip_member_account UNIQUE (trip_id, account_id)
);
CREATE UNIQUE INDEX uq_trip_member_name ON trip_member (trip_id, lower(name)) WHERE name IS NOT NULL;
CREATE INDEX ix_trip_member_account ON trip_member (account_id) WHERE account_id IS NOT NULL;

CREATE TABLE trip_invitation (
    id         uuid        PRIMARY KEY,
    trip_id    uuid        NOT NULL REFERENCES trip (id) ON DELETE CASCADE,
    invitee_id uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    inviter_id uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    role       varchar(16) NOT NULL,
    status     varchar(16) NOT NULL,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    CONSTRAINT ck_trip_invitation_role CHECK (role IN ('editor', 'viewer')),
    CONSTRAINT ck_trip_invitation_status CHECK (status IN ('pending', 'declined', 'accepted')),
    CONSTRAINT uq_trip_invitation UNIQUE (trip_id, invitee_id)
);
CREATE INDEX ix_trip_invitation_invitee ON trip_invitation (invitee_id, created_at DESC);
CREATE INDEX ix_trip_invitation_inviter ON trip_invitation (inviter_id);

CREATE TABLE trip_join_code (
    trip_id    uuid        PRIMARY KEY REFERENCES trip (id) ON DELETE CASCADE,
    code       varchar(6)  NOT NULL,
    expires_at timestamptz NOT NULL,
    CONSTRAINT uq_trip_join_code UNIQUE (code)
);

CREATE TABLE trip_join_request (
    id           uuid        PRIMARY KEY,
    trip_id      uuid        NOT NULL REFERENCES trip (id) ON DELETE CASCADE,
    applicant_id uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    created_at   timestamptz NOT NULL,
    CONSTRAINT uq_trip_join_request UNIQUE (trip_id, applicant_id)
);
CREATE INDEX ix_trip_join_request_applicant ON trip_join_request (applicant_id, created_at DESC);

-- Mỗi lần nhập mã một dòng; chỉ giữ 10 phút gần nhất
CREATE TABLE trip_join_attempt (
    account_id uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    at         timestamptz NOT NULL
);
CREATE INDEX ix_trip_join_attempt ON trip_join_attempt (account_id, at);

-- Mỗi thành viên có cuộc La Cà riêng về chuyến (trước đây chuyến chỉ có một người)
DROP INDEX uq_assistant_conversation_kept;
CREATE UNIQUE INDEX uq_assistant_conversation_kept ON assistant_conversation (trip_id, account_id) WHERE is_kept;

ALTER TABLE notification
    DROP CONSTRAINT ck_notification_type,
    DROP CONSTRAINT ck_notification_target_kind,
    ADD CONSTRAINT ck_notification_type CHECK (type IN ('plan.job.completed', 'profile.follower.new',
        'feed.like.received', 'feed.comment.received', 'feed.reply.received', 'chat.message.received',
        'trip.invitation.received', 'trip.join_request.received', 'trip.join_request.approved')),
    ADD CONSTRAINT ck_notification_target_kind CHECK (target_kind IN ('plan_options', 'profile', 'post',
        'chat_conversation', 'trip_invitations', 'trip_members', 'trip'));
