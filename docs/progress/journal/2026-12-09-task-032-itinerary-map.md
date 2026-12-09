# 2026-12-09 — TASK-032 bản đồ lịch trình

## Quyết định
- Ghi nhận: Bình chốt đường (b) — "Mình chốt (b) cho TASK-032. Endpoint bản đồ đọc `encoded_polyline` từ chặng đã lưu trong `itinerary_leg`" → đường vẽ lưu cùng chặng (V14), endpoint bản đồ không đọc `route_cache`. Không treo luật nào.
- Lý do không đọc `route_cache`: dòng cache cùng khoá bị ghi đè khi toạ độ địa điểm đổi, bản đồ sẽ vẽ đường mới trong khi chặng giữ phút, mét cũ (AC-BE-29.5).

## Đã làm
- `JobRoutes.polyline(from, to)`: đường vẽ của cùng kết quả tuyến đã cho phút, mét; `Leg` giữ nguyên để test cũ không đổi.
- `IntracityLeg.encodedPolyline` → bản chụp phương án có khoá `encodedPolyline` ở chặng nội thành; `GET …/options` bỏ khoá này (contract `Leg` không có).
- Chọn phương án lưu `itinerary_leg.encoded_polyline` (V14, NULL được).
- `GET /api/app/v1/routing/trips/{tripId}/itinerary/map` (`route-api.md` v0.1 §2.1), mã lỗi `ROUTING_DATE_NOT_IN_ITINERARY`.

## Kiểm
- Test theo phiếu §10 TC-01 → TC-10. TC-11 (migration) phủ qua `ItineraryMapIT` chạy trên CSDL dựng từ V1 → V14.
- Build toàn bộ: 733 test, 0 lỗi.

## Còn lại
- `registry.md`: endpoint `scaffold` → `impl` ở PR spec sau khi merge (như TASK-019, TASK-024).
- Lịch trình lưu trước V14 trả đoạn `unavailable` tới khi chọn lại phương án.
- Tính lại chặng khi sửa tay: phiếu sau.
