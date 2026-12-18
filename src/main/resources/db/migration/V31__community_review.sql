-- TASK-064 · Đánh giá địa điểm của cộng đồng (community-api.md v0.1.2 §2.11). Tách khỏi place.rating (điểm theo nguồn
-- dữ liệu); không ghi vào place.

CREATE TABLE community_review (
    id         uuid          PRIMARY KEY,
    account_id uuid          NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    place_id   uuid          NOT NULL REFERENCES place (id) ON DELETE CASCADE,
    stars      smallint      NOT NULL,
    content    varchar(1000),
    created_at timestamptz   NOT NULL,
    updated_at timestamptz   NOT NULL,
    CONSTRAINT uq_community_review_account_place UNIQUE (account_id, place_id),
    CONSTRAINT ck_community_review_stars CHECK (stars BETWEEN 1 AND 5)
);

CREATE INDEX ix_community_review_place ON community_review (place_id, created_at DESC);
