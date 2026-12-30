-- TASK-170 · CR-019: nơi người dùng tự thêm vào lịch (place-api.md v0.7 §3.8, itinerary-api.md v0.20 §3.14).
-- Tên, địa chỉ, toạ độ có thể là nhà riêng: chỉ nằm ở bảng này, không ghi vào bảng place, mất theo chuyến đi.
CREATE TABLE itinerary_custom_place (
    id             uuid             PRIMARY KEY,
    trip_id        uuid             NOT NULL REFERENCES trip (id) ON DELETE CASCADE,
    -- Điểm đến của ngày gần nhất nơi này nằm; chỉ dùng khi không suy được từ ngày.
    destination_id uuid             NOT NULL REFERENCES destination (id),
    origin         varchar(16)      NOT NULL,
    kind           varchar(16)      NOT NULL,
    name           varchar(100)     NOT NULL,
    address        varchar(200),
    lat            double precision,
    lng            double precision,
    created_at     timestamptz      NOT NULL,
    CONSTRAINT ck_itinerary_custom_place_origin CHECK (origin IN ('user_manual', 'user_pinned')),
    CONSTRAINT ck_itinerary_custom_place_kind CHECK (kind IN ('attraction', 'dining', 'lodging')),
    CONSTRAINT ck_itinerary_custom_place_coordinates CHECK (
        (origin = 'user_manual' AND lat IS NULL AND lng IS NULL)
        OR (origin = 'user_pinned' AND lat IS NOT NULL AND lng IS NOT NULL
            AND lat BETWEEN -90 AND 90 AND lng BETWEEN -180 AND 180))
);

CREATE INDEX ix_itinerary_custom_place_trip ON itinerary_custom_place (trip_id);
