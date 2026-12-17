-- TASK-047 · Theo dõi một chiều (community-api.md v0.1.2 §2.2). Số đếm tính khi đọc, không lưu cột đếm.
-- Xoá tài khoản ở bất kỳ phía nào xoá dòng (§3.13), số đếm người kia giảm theo.

CREATE TABLE community_follow (
    follower_id uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    followee_id uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    created_at  timestamptz NOT NULL,
    CONSTRAINT pk_community_follow PRIMARY KEY (follower_id, followee_id),
    CONSTRAINT ck_community_follow_not_self CHECK (follower_id <> followee_id)
);

CREATE INDEX ix_community_follow_followee ON community_follow (followee_id, created_at DESC);
