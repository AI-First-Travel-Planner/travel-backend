-- TASK-180 · CR-020: ảnh ngoài kho cho quán ăn, chỗ ở, chỉ dùng ở bản demo nội bộ (cờ PLACES_EXTERNAL_PHOTOS, mặc định tắt).
-- Bảng riêng để gỡ hết bằng một lệnh và không lẫn với place_photo (ảnh có giấy phép). url là link gốc, chưa có tham số cỡ.
CREATE TABLE place_external_photo (
    place_id   uuid          PRIMARY KEY REFERENCES place (id) ON DELETE CASCADE,
    url        varchar(1024) NOT NULL CHECK (url LIKE 'https://lh3.googleusercontent.com/%' AND url NOT LIKE '%=%'),
    width      integer       NOT NULL CHECK (width BETWEEN 1 AND 1600),
    height     integer       NOT NULL CHECK (height BETWEEN 1 AND 1600),
    source     varchar(64)   NOT NULL CHECK (source = 'Google Maps'),
    source_url varchar(1024) NOT NULL CHECK (source_url LIKE 'https://%')
);
