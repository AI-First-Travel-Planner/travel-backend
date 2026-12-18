-- TASK-055 · Ẩn một bài khỏi bảng tin của mình (community-api.md v0.1.2 §2.3). Chỉ ảnh hưởng người gọi.
-- Xoá tài khoản hoặc bỏ chia sẻ chuyến ⇒ xoá dòng ẩn theo.

CREATE TABLE community_hidden_post (
    account_id     uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    shared_trip_id uuid        NOT NULL REFERENCES community_shared_trip (id) ON DELETE CASCADE,
    created_at     timestamptz NOT NULL,
    CONSTRAINT pk_community_hidden_post PRIMARY KEY (account_id, shared_trip_id)
);

CREATE INDEX ix_community_hidden_post_shared_trip ON community_hidden_post (shared_trip_id);
