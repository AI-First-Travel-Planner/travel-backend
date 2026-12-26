-- TASK-108 · CR-014 (place-api.md v0.3 §3.1, §3.5): loại quán ăn, số điện thoại. NULL = chưa có.
ALTER TABLE place
    ADD COLUMN dining_category varchar(32),
    ADD COLUMN phone           varchar(16),
    ADD CONSTRAINT ck_place_dining_category CHECK (dining_category IS NULL OR (type = 'dining' AND dining_category IN (
        'restaurant', 'cafe', 'street_food', 'seafood', 'dessert_drinks', 'bar')));
