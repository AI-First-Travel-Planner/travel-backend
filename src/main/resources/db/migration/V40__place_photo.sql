-- TASK-115 · CR-014 đợt 2 (place-api.md v0.4 §3.7, ADR-E11 mục 10): ảnh địa điểm do đội nạp. Chỉ giữ mã ảnh ở kho,
-- không giữ URL ký. license, license_url, source_url NULL = ảnh đội tự chụp hoặc giấy phép không có trang.
CREATE TABLE place_photo (
    place_id    uuid          NOT NULL REFERENCES place (id) ON DELETE CASCADE,
    position    smallint      NOT NULL CHECK (position BETWEEN 0 AND 4),
    public_id   varchar(255)  NOT NULL,
    width       integer       NOT NULL CHECK (width > 0),
    height      integer       NOT NULL CHECK (height > 0),
    author      varchar(255)  NOT NULL,
    license     varchar(64),
    license_url varchar(1024),
    source_url  varchar(1024),
    CONSTRAINT pk_place_photo PRIMARY KEY (place_id, position),
    CONSTRAINT uq_place_photo_public_id UNIQUE (place_id, public_id)
);
CREATE INDEX ix_place_photo_public_id ON place_photo (public_id);
