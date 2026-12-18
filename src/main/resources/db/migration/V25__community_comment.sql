-- TASK-057 · Bình luận một tầng trả lời trên chuyến được chia sẻ (community-api.md v0.1.2 §2.8, §3.6).
-- Xoá chia sẻ ⇒ xoá bình luận của bài; xoá tài khoản ⇒ xoá bình luận người đó cả trên bài người khác (§3.13);
-- xoá bình luận gốc ⇒ xoá câu trả lời của nó.

CREATE TABLE community_comment (
    id                uuid         PRIMARY KEY,
    shared_trip_id    uuid         NOT NULL REFERENCES community_shared_trip (id) ON DELETE CASCADE,
    author_id         uuid         NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    parent_comment_id uuid         REFERENCES community_comment (id) ON DELETE CASCADE,
    content           varchar(300) NOT NULL,
    created_at        timestamptz  NOT NULL
);

CREATE INDEX ix_community_comment_thread ON community_comment (shared_trip_id, parent_comment_id, created_at, id);
CREATE INDEX ix_community_comment_parent ON community_comment (parent_comment_id);
CREATE INDEX ix_community_comment_author ON community_comment (author_id);
