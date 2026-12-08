# 08/12/2026 — TASK-030: chặng nội thành bằng Valhalla, `route_cache`, thời gian chặng khi xếp giờ

Ghi nhận: Bình chốt 08/12/2026 ("ok" cho hai đề xuất) — phạm vi đường (a): adapter + cache + chặng khi tạo phương án, tính lại chặng khi sửa tay để phiếu sau; OQ-BE-11(b) quy tắc tất định: không có phương tiện hiệu lực nội thành ⇒ tuyến đi bộ < 1.000 m là `walking`, còn lại `taxi_ride_hailing`. Căn cứ kiến trúc: ADR-E05 sửa 08/12/2026 (travel-spec PR #48). Phiếu `TASK-030`.

## Đã làm
- `integrations/routes`: `RouteProvider`, `ValhallaRouteProvider` (`POST /route`, `directions_type=none`, polyline6 → `polyline5`; lỗi 400 mã 442/171/154 ⇒ không có tuyến; 5xx, quá giờ, JSON hỏng ⇒ `RouteUnavailableException`), `MockRouteProvider` (chim bay × 1,3), `RouteIntegrationConfig` (`INTEGRATION_ROUTES`, prod cấm mock, `real` bắt buộc `VALHALLA_URL`, `VALHALLA_DATA_VERSION`).
- `V13__route_cache.sql`; `RouteCacheStore` ghi `ON CONFLICT DO UPDATE`; lưu cả `no_route`, không lưu lỗi.
- `routing`: `RouteService` (cache theo cặp địa điểm + profile + `data_version`, toạ độ khác ⇒ gọi lại; hệ số 1,5 áp khi đổi sang phút cho ô tô, xe máy), `JobRoutes` (phương tiện chặng theo FR-T030-6, nhớ theo cặp trong job, dịch vụ lỗi lần đầu ⇒ không gọi nữa trong job).
- `PlanScheduler`: thêm `LegTimes`; khoảng cách giữa hoạt động liền nhau và tới/từ hoạt động giữ lại ≥ thời gian chặng nếu biết, đệm 15 phút nếu chưa. `legMinutesBefore` giữ cho TASK-009.
- `PlanPipeline` tính chặng sau xếp giờ (`GeneratedOption.intracityLegs`); bản chụp có chặng `intracity` sau chặng `intercity`. Constructor cũ (test) không tính chặng.
- `PUT …/activities`: ngày có hoạt động thêm, xoá, đổi giờ, đổi địa điểm ⇒ xoá chặng `intracity` của ngày đó; chỉ đổi ghim ⇒ giữ.
- `application.yaml`, `.env.example`, rule 02 dòng "Bản đồ / tuyến".

## Kiểm với Valhalla thật (máy dev, `valhalla-spike` 127.0.0.1:8002)
Hồ Gươm → Lăng Bác: `motor_scooter` 614 giây · 3.243 m · 170 điểm đường vẽ; `pedestrian` 1.860 giây · 2.614 m; `auto` 609 giây; điểm giữa biển ⇒ không có tuyến (154). Test tạm, không commit.

## Kiểm 3 câu giao dịch
- Chết giữa chừng: ghi `route_cache` là từng câu lệnh tự commit, ngoài giao dịch job — job chết thì dòng cache đã ghi vẫn đúng (kết quả tuyến không phụ thuộc job). Xoá chặng khi sửa tay nằm trong giao dịch của `PUT`, lỗi ⇒ rollback cùng thay đổi hoạt động.
- Chồng request: hai job cùng cặp ghi cùng khoá ⇒ `ON CONFLICT DO UPDATE`, không lỗi (`RouteServiceIT`). `PUT` đã khoá chuyến đi + `version` như TASK-025.
- Ghi lỗi: dịch vụ lỗi không ghi cache (`providerDown_notCached`); ràng buộc `ck_route_cache_values` chặn dòng `available` thiếu số.

## Còn lại
- Staging chạy `INTEGRATION_ROUTES=mock` tới khi dựng Valhalla (phiếu hạ tầng).
- Tính lại chặng khi sửa tay, endpoint bản đồ (đường vẽ đang chỉ nằm trong `route_cache`), thứ tự điểm đến — phiếu sau.
- Chi phí chặng giữ `unknown` (CQ-IT-04).
