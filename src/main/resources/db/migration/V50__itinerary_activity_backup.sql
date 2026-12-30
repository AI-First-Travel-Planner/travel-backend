-- TASK-191 · Nơi dự phòng của hoạt động (itinerary-api.md v0.21 §2.9, §2.13, CR-022).
-- Không có khoá ngoại: sau khi đổi sang nơi dự phòng, nơi lui về có thể là nơi tự thêm (itinerary_custom_place).

ALTER TABLE itinerary_activity
    ADD COLUMN backup_place_id uuid
        CONSTRAINT itinerary_activity_backup_check CHECK (backup_place_id <> place_id);
