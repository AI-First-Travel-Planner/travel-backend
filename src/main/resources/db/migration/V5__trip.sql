-- TASK-005 · Chuyến đi lõi (trip-api.md v0.1 §2.1, §2.2, §2.4, §3). Module sở hữu: trip.
-- Danh mục 6 điểm đến có id cố định giống nhau ở mọi môi trường (AC-BE-14.3).
-- Danh sách enum (interests, preferred_transport, lý do lệch) chỉ kiểm ở code.

CREATE TABLE destination (
    id         uuid         PRIMARY KEY,
    code       varchar(16)  NOT NULL UNIQUE,
    name       varchar(64)  NOT NULL,
    timezone   varchar(64)  NOT NULL,
    sort_order smallint     NOT NULL UNIQUE
);

INSERT INTO destination (id, code, name, timezone, sort_order) VALUES
    ('01900000-0000-7000-8000-000000000001', 'ha_noi',   'Hà Nội',   'Asia/Ho_Chi_Minh', 1),
    ('01900000-0000-7000-8000-000000000002', 'da_nang',  'Đà Nẵng',  'Asia/Ho_Chi_Minh', 2),
    ('01900000-0000-7000-8000-000000000003', 'hoi_an',   'Hội An',   'Asia/Ho_Chi_Minh', 3),
    ('01900000-0000-7000-8000-000000000004', 'da_lat',   'Đà Lạt',   'Asia/Ho_Chi_Minh', 4),
    ('01900000-0000-7000-8000-000000000005', 'tp_hcm',   'TP.HCM',   'Asia/Ho_Chi_Minh', 5),
    ('01900000-0000-7000-8000-000000000006', 'vung_tau', 'Vũng Tàu', 'Asia/Ho_Chi_Minh', 6)
ON CONFLICT (id) DO NOTHING;

CREATE TABLE trip (
    id                         uuid          PRIMARY KEY,
    account_id                 uuid          NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    version                    integer       NOT NULL DEFAULT 1,
    start_date                 date          NOT NULL,
    end_date                   date          NOT NULL,
    budget_vnd                 bigint        NOT NULL,
    departure_time             time,
    return_time                time,
    traveler_count             smallint,
    interests                  varchar(32)[],
    preferred_transport        varchar(32),
    timezone                   varchar(64)   NOT NULL,
    itinerary_mismatch         boolean       NOT NULL DEFAULT false,
    itinerary_mismatch_reasons varchar(32)[] NOT NULL DEFAULT '{}',
    created_at                 timestamptz   NOT NULL,
    updated_at                 timestamptz   NOT NULL,
    CONSTRAINT ck_trip_version_positive CHECK (version >= 1),
    CONSTRAINT ck_trip_end_not_before_start CHECK (end_date >= start_date),
    CONSTRAINT ck_trip_max_14_days CHECK (end_date - start_date <= 13),
    CONSTRAINT ck_trip_budget_positive CHECK (budget_vnd > 0),
    CONSTRAINT ck_trip_traveler_count_range CHECK (traveler_count IS NULL OR traveler_count BETWEEN 1 AND 20),
    CONSTRAINT ck_trip_interests_not_empty CHECK (interests IS NULL OR cardinality(interests) >= 1)
);

-- Phục vụ danh sách chuyến đi (task sau, ⏳ CQ-TR-02: sửa gần nhất trước).
CREATE INDEX ix_trip_account_updated ON trip (account_id, updated_at DESC);

CREATE TABLE trip_destination (
    trip_id        uuid     NOT NULL REFERENCES trip (id) ON DELETE CASCADE,
    position       smallint NOT NULL,
    destination_id uuid     NOT NULL REFERENCES destination (id),
    CONSTRAINT pk_trip_destination PRIMARY KEY (trip_id, position),
    CONSTRAINT ck_trip_destination_position CHECK (position BETWEEN 1 AND 5),
    -- ⏳ CQ-TR-01: tạm chặn trùng điểm đến; chốt cho phép ⇒ migration mới bỏ ràng buộc này.
    CONSTRAINT uq_trip_destination_once UNIQUE (trip_id, destination_id)
);
