-- TASK-029 · OQ-BE-12 (Bình chốt 08/12/2026). Địa điểm bị bỏ khỏi tệp nạp mới mà lịch trình đã lưu hoặc phương án chờ
-- chọn còn tham chiếu: giữ dòng và id, ẩn khỏi tìm kiếm và tập ứng viên mới. NULL = đang dùng.
ALTER TABLE place ADD COLUMN retired_at timestamptz NULL;
