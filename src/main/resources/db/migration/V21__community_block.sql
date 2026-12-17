-- TASK-048 · Chặn hai chiều (community-api.md v0.1.2 §2.3, R-12.1). Xoá tài khoản ở bất kỳ phía nào xoá dòng (§3.13).

CREATE TABLE community_block (
    blocker_id uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    blocked_id uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL,
    CONSTRAINT pk_community_block PRIMARY KEY (blocker_id, blocked_id),
    CONSTRAINT ck_community_block_not_self CHECK (blocker_id <> blocked_id)
);

CREATE INDEX ix_community_block_blocked ON community_block (blocked_id);
CREATE INDEX ix_community_block_blocker_created ON community_block (blocker_id, created_at DESC);
