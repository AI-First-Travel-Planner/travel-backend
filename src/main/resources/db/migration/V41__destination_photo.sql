-- TASK-174 · travel-backend issue 119 (trip-api.md v0.5 §3.1, ADR-E11 mục 11): ảnh điểm đến do đội nạp. Module sở hữu:
-- trip. Chỉ giữ mã ảnh ở kho, không giữ URL ký. license_url NULL = Public domain không có trang giấy phép.
CREATE TABLE destination_photo (
    destination_id uuid          NOT NULL REFERENCES destination (id),
    position       smallint      NOT NULL CHECK (position BETWEEN 0 AND 3),
    public_id      varchar(255)  NOT NULL,
    width          integer       NOT NULL CHECK (width > 0),
    height         integer       NOT NULL CHECK (height > 0),
    author         varchar(255)  NOT NULL,
    license        varchar(64)   NOT NULL,
    license_url    varchar(1024),
    source_url     varchar(1024) NOT NULL,
    CONSTRAINT pk_destination_photo PRIMARY KEY (destination_id, position),
    CONSTRAINT uq_destination_photo_public_id UNIQUE (destination_id, public_id),
    CONSTRAINT ck_destination_photo_landscape CHECK (width > height)
);
