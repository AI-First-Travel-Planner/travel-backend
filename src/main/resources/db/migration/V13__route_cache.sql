-- TASK-030 · ADR-E05 sửa 08/12/2026 S4: lưu đệm kết quả tuyến Valhalla, không hạn.
-- Không FK tới place: lệnh load xoá địa điểm không bị chặn, dòng mồ côi vô hại.
CREATE TABLE route_cache (
    from_place_id    uuid             NOT NULL,
    to_place_id      uuid             NOT NULL,
    profile          varchar(16)      NOT NULL,
    data_version     varchar(64)      NOT NULL,
    from_lat         double precision NOT NULL,
    from_lng         double precision NOT NULL,
    to_lat           double precision NOT NULL,
    to_lng           double precision NOT NULL,
    status           varchar(16)      NOT NULL,
    duration_seconds integer,
    distance_meters  integer,
    encoded_polyline text,
    created_at       timestamptz      NOT NULL,
    PRIMARY KEY (from_place_id, to_place_id, profile, data_version),
    CONSTRAINT ck_route_cache_profile CHECK (profile IN ('motor_scooter', 'pedestrian', 'auto')),
    CONSTRAINT ck_route_cache_status CHECK (status IN ('available', 'no_route')),
    CONSTRAINT ck_route_cache_values CHECK (status = 'no_route'
        OR (duration_seconds IS NOT NULL AND distance_meters IS NOT NULL AND encoded_polyline IS NOT NULL))
);
