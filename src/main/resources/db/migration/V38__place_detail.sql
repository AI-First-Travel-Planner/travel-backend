-- TASK-106 · CR-013 (place-api.md v0.2 §3.1, §3.5): địa chỉ, loại nơi, bài giới thiệu. NULL = chưa có.
ALTER TABLE place
    ADD COLUMN address                 varchar(255),
    ADD COLUMN category                varchar(32),
    ADD COLUMN introduction_text       varchar(1000),
    ADD COLUMN introduction_source_url varchar(1024),
    ADD CONSTRAINT ck_place_category CHECK (category IS NULL OR (type = 'attraction' AND category IN (
        'beach', 'museum', 'temple_church', 'park_nature', 'market_shopping', 'bridge', 'entertainment',
        'landmark'))),
    ADD CONSTRAINT ck_place_introduction CHECK (
        (introduction_text IS NULL) = (introduction_source_url IS NULL));
