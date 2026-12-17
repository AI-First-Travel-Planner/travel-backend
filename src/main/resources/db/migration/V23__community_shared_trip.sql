-- TASK-052 · Chia sẻ chuyến ba mức (community-api.md v0.1.2 §2.5, §3.3). Bài dựng thẳng từ chuyến, không chụp bản sao.
-- Xoá chuyến, xoá tài khoản ⇒ cascade (§3.13). community_link_access: ai đã mở bằng link (TASK-054 ghi).

CREATE TABLE community_shared_trip (
    id                 uuid         PRIMARY KEY,
    trip_id            uuid         NOT NULL REFERENCES trip (id) ON DELETE CASCADE,
    owner_id           uuid         NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    level              varchar(16)  NOT NULL,
    link_token         varchar(43),
    show_dates         boolean      NOT NULL,
    show_cost          boolean      NOT NULL,
    caption            varchar(300),
    published_at       timestamptz,
    content_updated_at timestamptz  NOT NULL,
    created_at         timestamptz  NOT NULL,
    updated_at         timestamptz  NOT NULL,
    CONSTRAINT uq_community_shared_trip_trip UNIQUE (trip_id),
    CONSTRAINT uq_community_shared_trip_link UNIQUE (link_token),
    CONSTRAINT ck_community_shared_trip_level CHECK (level IN ('private', 'link', 'public')),
    CONSTRAINT ck_community_shared_trip_token CHECK ((level = 'private') = (link_token IS NULL))
);

CREATE INDEX ix_community_shared_trip_feed ON community_shared_trip (level, content_updated_at DESC, id DESC);
CREATE INDEX ix_community_shared_trip_owner ON community_shared_trip (owner_id, updated_at DESC);

CREATE TABLE community_link_access (
    shared_trip_id uuid        NOT NULL REFERENCES community_shared_trip (id) ON DELETE CASCADE,
    account_id     uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    link_token     varchar(43) NOT NULL,
    granted_at     timestamptz NOT NULL,
    CONSTRAINT pk_community_link_access PRIMARY KEY (shared_trip_id, account_id)
);

CREATE INDEX ix_community_link_access_account ON community_link_access (account_id);
