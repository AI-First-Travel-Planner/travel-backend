-- TASK-060 · Chép chuyến được chia sẻ (community-api.md v0.1.2 §2.9). Mỗi người chép một chuyến chia sẻ một lần;
-- xoá chuyến gốc (bỏ chia sẻ) hoặc chuyến đã chép ⇒ xoá bản ghi, chuyến còn lại giữ nguyên.

CREATE TABLE community_trip_copy (
    account_id     uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    shared_trip_id uuid        NOT NULL REFERENCES community_shared_trip (id) ON DELETE CASCADE,
    trip_id        uuid        NOT NULL REFERENCES trip (id) ON DELETE CASCADE,
    created_at     timestamptz NOT NULL,
    CONSTRAINT pk_community_trip_copy PRIMARY KEY (account_id, shared_trip_id),
    CONSTRAINT uq_community_trip_copy_trip UNIQUE (trip_id)
);

CREATE INDEX ix_community_trip_copy_shared_trip ON community_trip_copy (shared_trip_id);
