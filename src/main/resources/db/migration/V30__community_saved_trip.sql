-- TASK-062 · Lưu chuyến được chia sẻ (community-api.md v0.1.2 §2.10). Mất quyền xem ⇒ dòng giữ, không hiện.

CREATE TABLE community_saved_trip (
    account_id     uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    shared_trip_id uuid        NOT NULL REFERENCES community_shared_trip (id) ON DELETE CASCADE,
    saved_at       timestamptz NOT NULL,
    CONSTRAINT pk_community_saved_trip PRIMARY KEY (account_id, shared_trip_id)
);

CREATE INDEX ix_community_saved_trip_account ON community_saved_trip (account_id, saved_at DESC);
CREATE INDEX ix_community_saved_trip_shared_trip ON community_saved_trip (shared_trip_id);
