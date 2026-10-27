-- Khởi đầu schema: bật PostGIS cho truy vấn địa điểm theo khoảng cách/vùng (ADR-E02 Decision 2).
-- Bảng nghiệp vụ được thêm bằng migration riêng theo từng TASK.
CREATE EXTENSION IF NOT EXISTS postgis;
