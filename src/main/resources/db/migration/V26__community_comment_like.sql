-- TASK-058 · Thích bình luận (community-api.md v0.1.2 §2.8). Xoá bình luận hoặc tài khoản ⇒ xoá lượt thích theo.

CREATE TABLE community_comment_like (
    comment_id uuid        NOT NULL REFERENCES community_comment (id) ON DELETE CASCADE,
    account_id uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL,
    CONSTRAINT pk_community_comment_like PRIMARY KEY (comment_id, account_id)
);

CREATE INDEX ix_community_comment_like_account ON community_comment_like (account_id);
