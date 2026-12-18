-- TASK-061 · Lưu địa điểm (community-api.md v0.1.2 §2.10). Chạy mock: bảng place trống ⇒ lưu nơi chưa nạp bị khoá
-- ngoại chặn, API trả 404 COMMUNITY_PLACE_NOT_FOUND.

CREATE TABLE community_saved_place (
    account_id uuid         NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    place_id   uuid         NOT NULL REFERENCES place (id) ON DELETE CASCADE,
    note       varchar(200),
    saved_at   timestamptz  NOT NULL,
    CONSTRAINT pk_community_saved_place PRIMARY KEY (account_id, place_id)
);

CREATE INDEX ix_community_saved_place_account ON community_saved_place (account_id, saved_at DESC);
