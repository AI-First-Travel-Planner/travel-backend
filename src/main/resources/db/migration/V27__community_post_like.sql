-- TASK-059 · Thích bài (community-api.md v0.1.2 §2.8). Bỏ chia sẻ hoặc xoá tài khoản ⇒ xoá lượt thích theo.

CREATE TABLE community_post_like (
    shared_trip_id uuid        NOT NULL REFERENCES community_shared_trip (id) ON DELETE CASCADE,
    account_id     uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    created_at     timestamptz NOT NULL,
    CONSTRAINT pk_community_post_like PRIMARY KEY (shared_trip_id, account_id)
);

CREATE INDEX ix_community_post_like_account ON community_post_like (account_id);
