-- TASK-187, TASK-188 · Bài check-in (community-api.md v0.3 §2.12, §2.8, §2.10).
-- Vị trí người dùng chỉ dùng trong lời gọi, không có cột nào lưu.

CREATE TABLE community_check_in (
    id             uuid        PRIMARY KEY,
    owner_id       uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    -- Không cascade: nơi có bài chỉ được ẩn, không được xoá (CommunityPlaceUsage)
    place_id       uuid        NOT NULL REFERENCES place (id),
    destination_id uuid        NOT NULL REFERENCES destination (id),
    story          varchar(2000),
    rating_food    smallint,
    rating_price   smallint,
    rating_space   smallint,
    rating_service smallint,
    cost_vnd       bigint,
    visibility     varchar(16) NOT NULL,
    is_verified    boolean     NOT NULL,
    visited_on     date        NOT NULL,
    version        integer     NOT NULL,
    created_at     timestamptz NOT NULL,
    updated_at     timestamptz NOT NULL,
    CONSTRAINT ck_community_check_in_visibility CHECK (visibility IN ('public', 'followers', 'private')),
    CONSTRAINT ck_community_check_in_ratings CHECK (rating_food BETWEEN 1 AND 5 AND rating_price BETWEEN 1 AND 5
        AND rating_space BETWEEN 1 AND 5 AND rating_service BETWEEN 1 AND 5),
    CONSTRAINT ck_community_check_in_cost CHECK (cost_vnd BETWEEN 1 AND 10000000000),
    CONSTRAINT ck_community_check_in_version CHECK (version >= 1)
);

CREATE INDEX ix_community_check_in_owner ON community_check_in (owner_id, created_at DESC, id DESC);
CREATE INDEX ix_community_check_in_feed ON community_check_in (created_at DESC, id DESC) WHERE visibility <> 'private';
CREATE INDEX ix_community_check_in_place ON community_check_in (place_id);

CREATE TABLE community_check_in_photo (
    check_in_id uuid     NOT NULL REFERENCES community_check_in (id) ON DELETE CASCADE,
    position    smallint NOT NULL,
    -- Kiểm lúc commit: xoá tài khoản xoá ảnh và bài trong một lệnh, thứ tự do Postgres chọn
    media_id    uuid     NOT NULL REFERENCES media (id) DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT pk_community_check_in_photo PRIMARY KEY (check_in_id, position),
    CONSTRAINT uq_community_check_in_photo_media UNIQUE (media_id),
    CONSTRAINT ck_community_check_in_photo_position CHECK (position BETWEEN 1 AND 6)
);

CREATE TABLE community_saved_check_in (
    account_id  uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    check_in_id uuid        NOT NULL REFERENCES community_check_in (id) ON DELETE CASCADE,
    saved_at    timestamptz NOT NULL,
    CONSTRAINT pk_community_saved_check_in PRIMARY KEY (account_id, check_in_id)
);

CREATE INDEX ix_community_saved_check_in_check_in ON community_saved_check_in (check_in_id);

-- Thích, bình luận, ẩn dùng chung cho hai loại bài: đúng một trong shared_trip_id, check_in_id; post_id để đọc và làm
-- khoá. Bản máy chủ cũ chỉ ghi shared_trip_id nên vẫn chạy được trong lúc chuyển bản.
ALTER TABLE community_post_like DROP CONSTRAINT pk_community_post_like;
ALTER TABLE community_post_like ALTER COLUMN shared_trip_id DROP NOT NULL;
ALTER TABLE community_post_like
    ADD COLUMN check_in_id uuid REFERENCES community_check_in (id) ON DELETE CASCADE,
    ADD COLUMN post_id uuid GENERATED ALWAYS AS (COALESCE(shared_trip_id, check_in_id)) STORED,
    ADD CONSTRAINT ck_community_post_like_one_post CHECK (num_nonnulls(shared_trip_id, check_in_id) = 1),
    ADD CONSTRAINT pk_community_post_like PRIMARY KEY (post_id, account_id);
CREATE INDEX ix_community_post_like_shared_trip ON community_post_like (shared_trip_id);
CREATE INDEX ix_community_post_like_check_in ON community_post_like (check_in_id);

ALTER TABLE community_comment ALTER COLUMN shared_trip_id DROP NOT NULL;
ALTER TABLE community_comment
    ADD COLUMN check_in_id uuid REFERENCES community_check_in (id) ON DELETE CASCADE,
    ADD COLUMN post_id uuid GENERATED ALWAYS AS (COALESCE(shared_trip_id, check_in_id)) STORED,
    ADD CONSTRAINT ck_community_comment_one_post CHECK (num_nonnulls(shared_trip_id, check_in_id) = 1);
CREATE INDEX ix_community_comment_post ON community_comment (post_id, parent_comment_id, created_at, id);
CREATE INDEX ix_community_comment_check_in ON community_comment (check_in_id);

ALTER TABLE community_hidden_post DROP CONSTRAINT pk_community_hidden_post;
ALTER TABLE community_hidden_post ALTER COLUMN shared_trip_id DROP NOT NULL;
ALTER TABLE community_hidden_post
    ADD COLUMN check_in_id uuid REFERENCES community_check_in (id) ON DELETE CASCADE,
    ADD COLUMN post_id uuid GENERATED ALWAYS AS (COALESCE(shared_trip_id, check_in_id)) STORED,
    ADD CONSTRAINT ck_community_hidden_post_one_post CHECK (num_nonnulls(shared_trip_id, check_in_id) = 1),
    ADD CONSTRAINT pk_community_hidden_post PRIMARY KEY (account_id, post_id);
CREATE INDEX ix_community_hidden_post_check_in ON community_hidden_post (check_in_id);

-- Loại bài của thông báo, để chọn câu hiển thị kể cả khi bài đã xoá; NULL: chuyến được chia sẻ hoặc không phải bài.
ALTER TABLE notification ADD COLUMN post_kind varchar(16);
ALTER TABLE notification ADD CONSTRAINT ck_notification_post_kind
    CHECK (post_kind IN ('shared_trip', 'check_in'));
