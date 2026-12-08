# 09/12/2026 — TASK-031: tuyến xe bằng Vietmap Route v4, đi bộ ước lượng, ngưỡng lượt gọi theo ngày

Ghi nhận: Bình chốt 09/12/2026 ("chốt vietmap", rồi "làm") — tuyến xe máy, taxi, ô tô gọi Vietmap Route v4 (gói Trial, không gắn thanh toán); đi bộ dùng Valhalla khi có `VALHALLA_URL`, không có thì ước lượng chim bay × 1,3, 5 km/h; tự ngừng ở 450 lượt/ngày; `route_cache` giữ kết quả Vietmap không hạn (đồ án, không phục vụ người dùng thật). Căn cứ kiến trúc: ADR-E05 "Sửa 09/12/2026" S9–S14 (travel-spec, chờ Sang duyệt ở PR). Phiếu `TASK-031`.

## Đã làm
- `integrations/routes`:
  - `VietmapRouteProvider`: `GET /api/route/v4`, `motorcycle`/`car`; `code = OK` ⇒ giây = ⌈ms/1000⌉, mét làm tròn, `points` giữ nguyên (đã là `polyline5`); `ZERO_RESULTS` ⇒ không có tuyến; mã khác, HTTP lỗi, quá giờ, JSON thiếu ⇒ `RouteUnavailableException`. Lỗi mạng không giữ nguyên nhân vì thông điệp gốc có URL chứa khoá. Bộ đếm lượt gọi theo ngày giờ Việt Nam, mọi lần gọi đi ra đều tính.
  - `EstimatedWalkingProvider`: kết quả trạng thái mới `estimated` (có giây, mét, không đường vẽ).
  - `ModalRouteProvider`: đi bộ → nguồn đi bộ, còn lại → nguồn xe.
  - `RouteProvider` thêm `dataVersion(profile)`, `sourceName(profile)`, `sourceUpdatedAt(profile)` (mặc định như cũ, tên nguồn "OpenStreetMap (Valhalla)").
  - `RouteIntegrationConfig`: chế độ `vietmap` (bắt buộc `VIETMAP_API_KEY`, `VIETMAP_DAILY_LIMIT` > 0); prod chạy được.
- `RouteService`: khoá cache theo phiên bản dữ liệu của profile; không lưu `estimated`; bỏ hằng `SOURCE_NAME`, tên nguồn lấy theo profile.
- `JobRoutes`: lỗi ghi theo nguồn (phiên bản dữ liệu) thay cho một cờ chung — Vietmap lỗi thì đi bộ ước lượng vẫn tính; chặng ước lượng có phút, mét, `available = false`; ngưỡng 1.000 m so trên mét ước lượng.
- `PlanPipeline`: `source.name`, `updatedAt` của chặng theo nguồn của profile.
- `application.yaml`, `.env.example`, rule 02 dòng "Bản đồ / tuyến".
- Sửa test cùng commit `feat`: `task031_tc08_walkingLegs…` ban đầu đòi mọi chặng đi bộ có thời gian, nhưng bộ dữ liệu Đà Nẵng có địa điểm thiếu toạ độ ⇒ chặng đó chưa xác định đúng FR-T030-9. Đổi thành: mọi chặng đúng nguồn và `unavailable`, ít nhất một chặng có thời gian. Đây là test mới của phiếu này, chưa merge; không đụng expected value cũ.

## Kiểm 3 câu giao dịch
- Chết giữa chừng: không thêm ghi CSDL nào; `route_cache` như TASK-030. Bộ đếm trong bộ nhớ mất khi khởi động lại — chấp nhận (TASK-031 §11.2), vượt thật thì Vietmap trả `OVER_DAILY_LIMIT`, không mất phí.
- Chồng request: bộ đếm `synchronized`; hai job song song không vượt ngưỡng.
- Ghi lỗi: lỗi Vietmap và ước lượng không ghi cache (`task031_tc06…`, `task031_tc10…`).

## Còn lại
- Bình đặt `INTEGRATION_ROUTES=vietmap`, `VIETMAP_API_KEY` trên Railway sau khi merge.
- Kiểm tay với khoá thật trên máy dev (script ngoài repo, không lưu khoá).
- App thử bản đồ Vietmap rồi quyết có đổi ADR-E05 mục 1, 2.
