-- TASK-035 · ADR-E05 sửa 09/12/2026 lần 2 S15–S17: thời gian giữa hai điểm đến theo phương tiện liên tỉnh.
-- Không có dòng = thiếu dữ liệu ("chưa xác định"); không thay bằng phương tiện khác.
ALTER TABLE trip ADD COLUMN intercity_transport varchar(32);
ALTER TABLE trip ADD CONSTRAINT ck_trip_intercity_transport
    CHECK (intercity_transport IN ('plane', 'train', 'coach', 'private_car'));

CREATE TABLE intercity_leg (
    from_destination_id uuid         NOT NULL REFERENCES destination (id),
    to_destination_id   uuid         NOT NULL REFERENCES destination (id),
    transport_mode      varchar(32)  NOT NULL,
    duration_minutes    integer      NOT NULL,
    distance_meters     integer,
    source_name         varchar(128) NOT NULL,
    source_url          varchar(512),
    note                varchar(256),
    updated_at          timestamptz  NOT NULL,
    PRIMARY KEY (from_destination_id, to_destination_id, transport_mode),
    CONSTRAINT ck_intercity_leg_direction CHECK (from_destination_id <> to_destination_id),
    CONSTRAINT ck_intercity_leg_mode CHECK (transport_mode IN ('plane', 'train', 'coach', 'private_car')),
    CONSTRAINT ck_intercity_leg_duration CHECK (duration_minutes > 0),
    CONSTRAINT ck_intercity_leg_distance CHECK (distance_meters IS NULL OR distance_meters >= 0)
);
