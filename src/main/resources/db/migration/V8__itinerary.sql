-- TASK-016 · Lịch trình đã lưu (itinerary-api.md v0.3 §3.3 → §3.6, §3.9; data-model.md §4.3). Module sở hữu: itinerary.
-- Mỗi chuyến đi tối đa một lịch trình. Chi phí ước tính và cảnh báo tính khi đọc — không lưu.

CREATE TABLE itinerary (
    id                      uuid         PRIMARY KEY,
    trip_id                 uuid         NOT NULL UNIQUE REFERENCES trip (id) ON DELETE CASCADE,
    version                 integer      NOT NULL,
    source_option_kind      varchar(16)  NOT NULL,
    -- Phương án đã chọn: không FK vì plan_option bị xoá ngay khi chọn; dùng để chọn lại cùng phương án trả 200.
    source_option_id        uuid         NOT NULL,
    timezone                varchar(64)  NOT NULL,
    unscheduled_suggestions jsonb        NOT NULL,
    lodging_options         jsonb        NOT NULL,
    selected_at             timestamptz  NOT NULL,
    updated_at              timestamptz  NOT NULL,
    CONSTRAINT ck_itinerary_version_positive CHECK (version >= 1),
    CONSTRAINT ck_itinerary_source_option_kind CHECK (source_option_kind IN ('valid', 'alternative'))
);

CREATE TABLE itinerary_day (
    id                      uuid         PRIMARY KEY,
    itinerary_id            uuid         NOT NULL REFERENCES itinerary (id) ON DELETE CASCADE,
    day_date                date         NOT NULL,
    day_index               smallint     NOT NULL,
    destination_id          uuid         NOT NULL REFERENCES destination (id),
    is_intercity_travel_day boolean      NOT NULL,
    dining_options          jsonb        NOT NULL,
    CONSTRAINT ck_itinerary_day_index CHECK (day_index >= 1),
    CONSTRAINT uq_itinerary_day_date UNIQUE (itinerary_id, day_date),
    CONSTRAINT uq_itinerary_day_index UNIQUE (itinerary_id, day_index)
);

CREATE TABLE itinerary_activity (
    id                 uuid         PRIMARY KEY,
    day_id             uuid         NOT NULL REFERENCES itinerary_day (id) ON DELETE CASCADE,
    -- ⏳ FK khi có bảng place (ADR-E04); dữ liệu địa điểm hiện đọc qua PlaceService.
    place_id           uuid         NOT NULL,
    start_time         time         NOT NULL,
    end_time           time         NOT NULL,
    is_pinned          boolean      NOT NULL,
    is_manually_edited boolean      NOT NULL,
    created_at         timestamptz  NOT NULL,
    updated_at         timestamptz  NOT NULL,
    CONSTRAINT ck_itinerary_activity_time CHECK (end_time > start_time)
);

CREATE INDEX ix_itinerary_activity_day_start ON itinerary_activity (day_id, start_time);

CREATE TABLE itinerary_leg (
    id                  uuid         PRIMARY KEY,
    day_id              uuid         NOT NULL REFERENCES itinerary_day (id) ON DELETE CASCADE,
    scope               varchar(16)  NOT NULL,
    from_activity_id    uuid         REFERENCES itinerary_activity (id) ON DELETE CASCADE,
    to_activity_id      uuid         REFERENCES itinerary_activity (id) ON DELETE CASCADE,
    from_destination_id uuid         NOT NULL REFERENCES destination (id),
    to_destination_id   uuid         NOT NULL REFERENCES destination (id),
    transport_mode      varchar(32),
    duration_minutes    integer,
    distance_meters     integer,
    cost_vnd            bigint,
    source              varchar(64)  NOT NULL,
    is_estimate         boolean      NOT NULL,
    source_updated_at   timestamptz,
    route_status        varchar(16)  NOT NULL,
    CONSTRAINT ck_itinerary_leg_scope CHECK (scope IN ('intracity', 'intercity')),
    CONSTRAINT ck_itinerary_leg_route_status CHECK (route_status IN ('available', 'unavailable'))
);

CREATE INDEX ix_itinerary_leg_day ON itinerary_leg (day_id);
