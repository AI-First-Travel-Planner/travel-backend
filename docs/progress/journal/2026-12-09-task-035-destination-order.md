# 2026-12-09 — TASK-035 bảng chặng liên tỉnh, gợi ý thứ tự điểm đến

## Quyết định
- Ghi nhận: Bình chốt 09/12/2026 gợi ý thứ tự điểm đến theo phương tiện liên tỉnh người dùng chọn; một bảng `intercity_leg` cho gợi ý và chặng lịch trình; thiếu dữ liệu ⇒ `insufficient_data`, không thay phương tiện; ô tô tính bằng Vietmap lúc nạp. Ghi ở ADR-E05 sửa 09/12/2026 lần 2, `route-api.md` v0.2 (CASC-E-014), `trip-api.md` v0.2 (CASC-E-015), DECISIONS 09/12/2026 (PR spec travel-spec #57). Không treo luật nào.
- Ghi nhận: Bình chốt hướng (a) cho hai điểm đến dùng chung sân bay: 4 dòng `plane` Đà Nẵng ↔ Hội An (45 phút), TP.HCM ↔ Vũng Tàu (150 phút) lấy số phút đường bộ, ghi chú "không bay, đi đường bộ".

## Đã làm
- `V15__intercity_leg.sql`: bảng `intercity_leg`, cột `trip.intercity_transport`.
- `data/intercity/intercity-legs.json`: dữ liệu Bình gom (bản v2, 61 dòng) cộng 4 dòng trên, `checkedOn` 2026-12-09.
- `IntercityLegLoadService` + lệnh `app.intercity.command=validate|load`: tệp sai ⇒ không ghi; dòng `private_car` thiếu ⇒ gọi tuyến `auto` (Vietmap `car`) giữa điểm đại diện, lỗi ⇒ bỏ cặp, in cảnh báo; chế độ `mock` không tính.
- `DestinationOrderPlanner` (hàm thuần, vét cạn, bằng tổng giữ thứ tự nhập) + `DestinationOrderService` + `GET /routing/destination-order`.
- `intercityTransport` ở `POST`, `PATCH`, `GET` chuyến đi; giá trị nội thành ⇒ `TRIP_ENUM_INVALID`.

## Còn lại
- Sau khi spec #57 merge: ghim `specs/`, đổi registry `destination-order` sang `impl`.
- Staging: chạy lệnh `load` với `INTEGRATION_ROUTES=vietmap` (30 lượt Vietmap).
- Phiếu sau: chặng `intercity` của phương án, lịch trình đọc bảng (AC-BE-29.7).
