# 2026-12-03 · Tiến độ ngày · Đồng bộ main và tích hợp Mapbox Geocoding v6 cho điểm đến

## Mục Lục
1. [Việc đã làm](#việc-đã-làm)
2. [Quyết định nhỏ](#quyết-định-nhỏ)
3. [Vướng và chuyển BLOCKERS](#vướng-và-chuyển-blockers)
4. [Bằng chứng DoD](#bằng-chứng-dod)

## Việc đã làm
- Nhánh làm việc: `backend/feat/trip-management-sync` (đồng bộ trên nền `origin/main` `3976b0a` sau `TASK-018` và `BUG-007`).
- Đồng bộ `origin/main` mới nhất, xử lý xung đột sổ `BLOCKERS.md` và tách 168 file mở rộng thành 10 commit độc lập theo miền (`f667c09` → `eae3bad`).
- Tích hợp điều kiện `INTEGRATION_MAPS` (`mock` | `real`) và `MAPBOX_ACCESS_TOKEN` cho `GET /api/app/v1/trip/destinations`:
  - `application.yaml`, `.env.example`, `GeocodingConfig`: đọc `app.integration.maps.mode` (`INTEGRATION_MAPS`) và `app.integration.maps.mapbox.access-token` (`MAPBOX_ACCESS_TOKEN`); chặn khởi động nếu `real` thiếu token hoặc chạy `mock` ở profile `prod`.
  - `TripController`, `DestinationService`, `DestinationEntity`: bổ sung tham số tuỳ chọn `q` (`@Size(max = 100)`); giữ nguyên đọc bảng `destination` khi `INTEGRATION_MAPS=mock` hoặc khi bỏ trống `q`; khi `INTEGRATION_MAPS=real` và có `q` thì gọi Mapbox Geocoding v6 (`/search/geocode/v6/forward`), dùng lại bản ghi DB nếu trùng tên chuẩn hoá (kể cả tiền tố hành chính như `"Thành phố Đà Nẵng"`, `"Thành phố Hồ Chí Minh"`) hoặc lưu thêm bản ghi mới vào bảng `destination` để dùng tạo chuyến đi ngay.
  - Cố định `app.integration.maps.mode=mock` trong `WebLayerTest` và `TravelBackendApplicationTests` để bộ kiểm thử tích hợp mặc định không phụ thuộc cấu hình `.env` trên máy phát triển.

## Quyết định nhỏ
- Giữ nguyên phương thức `DestinationService.all()` và `DestinationService.page(int, int)` để mọi module hiện hữu (`TripService`, `PlaceService`, `RecommendationController`) không đổi hành vi đọc Database.
- Giới hạn `limit <= 10` khi gọi `MapboxGeocodingClient.search(...)` để tuân thủ trần tham số `limit` của Mapbox Geocoding API v6 ngay cả khi endpoint mặc định `limit = 20`.
- Sinh mã `code` `snake_case` tối đa 16 ký tự kèm hậu tố chống trùng (`_2`, `_3`...) phù hợp ràng buộc `varchar(16) UNIQUE` của bảng `destination` (V5).

## Vướng và chuyển BLOCKERS
- Không phát sinh blocker mới. Lưu ý: điểm đến mới thêm từ Mapbox ngoài 6 điểm đến mẫu tạo được chuyến đi (`POST /trip/trips`), nhưng tạo job lập lịch (`POST .../plan-jobs`) vẫn phụ thuộc nguồn dữ liệu địa điểm thật đang theo dõi tại `B-02` và `B-05`.

## Bằng chứng DoD
- Kiểm thử tự động: `./gradlew test` xanh — **571/571** bài test đạt (`0` lỗi, `0` bỏ qua).
- Test mới bổ sung: `GeocodingConfigTest` (6 ca), `DestinationServiceTest` (6 ca), `DestinationMapboxIT` (4 ca kiểm thử đầu-cuối với mock HTTP server Mapbox v6 và Testcontainers PostGIS).
