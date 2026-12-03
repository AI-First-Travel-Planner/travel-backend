-- TASK-020 · Dữ liệu địa điểm (ADR-E04, data-model.md §4.1, place-api.md v0.1 §3.1 → §3.4). Module sở hữu: place.
-- Nạp bằng lệnh load từ data/places/<code>.json; không seed. Thiếu ≠ 0: cột giá trị NULL + trạng thái/nguồn rõ.
-- Chưa có FK itinerary_activity.place_id → place: địa điểm mock không nằm trong bảng này (TASK-020 §11).

CREATE TABLE place (
    id                       uuid           PRIMARY KEY,
    destination_id           uuid           NOT NULL REFERENCES destination (id),
    -- Khoá ổn định khi nạp lại (AC-BE-44.6): osm:node/…, osm:way/…, osm:relation/…, manual:<slug>
    source_ref               varchar(64)    NOT NULL UNIQUE,
    type                     varchar(16)    NOT NULL,
    name                     varchar(255)   NOT NULL,
    location                 geography(Point, 4326),
    interest_tags            varchar(32)[]  NOT NULL DEFAULT '{}',
    dishes                   text[],
    visit_minutes            integer,
    visit_source             varchar(64),
    visit_updated_at         timestamptz,
    price_amount_vnd         bigint,
    price_unit               varchar(16)    NOT NULL,
    price_source             varchar(64),
    price_updated_at         timestamptz,
    rating                   numeric(2, 1),
    rating_count             integer,
    provider_url             varchar(1024),
    opening_hours_status     varchar(8)     NOT NULL,
    opening_hours_source     varchar(64),
    opening_hours_updated_at timestamptz,
    source                   varchar(64)    NOT NULL,
    source_updated_at        timestamptz,
    created_at               timestamptz    NOT NULL,
    updated_at               timestamptz    NOT NULL,
    CONSTRAINT ck_place_type CHECK (type IN ('attraction', 'lodging', 'dining')),
    CONSTRAINT ck_place_price_unit CHECK (price_unit IN ('per_person', 'per_room_night')),
    CONSTRAINT ck_place_opening_hours_status CHECK (opening_hours_status IN ('known', 'unknown')),
    CONSTRAINT ck_place_visit_minutes CHECK (visit_minutes IS NULL OR visit_minutes > 0),
    CONSTRAINT ck_place_price_amount CHECK (price_amount_vnd IS NULL OR price_amount_vnd >= 0)
);

CREATE INDEX ix_place_location ON place USING gist (location);
CREATE INDEX ix_place_destination_type ON place (destination_id, type);

CREATE TABLE place_opening_period (
    id          uuid      PRIMARY KEY,
    place_id    uuid      NOT NULL REFERENCES place (id) ON DELETE CASCADE,
    day_of_week smallint  NOT NULL,
    is_closed   boolean   NOT NULL,
    open_time   time,
    close_time  time,
    CONSTRAINT ck_place_opening_period_day CHECK (day_of_week BETWEEN 1 AND 7),
    CONSTRAINT ck_place_opening_period_closed CHECK (
        (is_closed AND open_time IS NULL AND close_time IS NULL)
        OR (NOT is_closed AND open_time IS NOT NULL AND close_time IS NOT NULL))
);

CREATE INDEX ix_place_opening_period_place ON place_opening_period (place_id);

-- ⏳ CQ-PL-02: ngày đóng cửa cụ thể
CREATE TABLE place_closed_date (
    place_id  uuid  NOT NULL REFERENCES place (id) ON DELETE CASCADE,
    closed_on date  NOT NULL,
    PRIMARY KEY (place_id, closed_on)
);
