# 31/12/2026 — TASK-192: ngân sách riêng của hoạt động vào chi phí

Căn cứ: TASK-192 (CR-022 câu 3), `itinerary-api.md` v0.21 §3.8 ở nhánh spec của PR travel-spec 271, chưa merge. Code trước ở máy, chưa push, như TASK-189.

## Đã làm
- Hoạt động có ngân sách riêng đóng góp đúng số đó vào `attraction_tickets`, không nhân số người, không cộng giá vé, không bị tính là thiếu giá.
- La Cà xem trước chi phí theo hoạt động: hoạt động giữ id thì giữ ngân sách. Nơi bị đổi mà hoạt động có ngân sách riêng thì vẫn nêu được chênh lệch.
- Chuyến chia sẻ có bật "Chi phí": tổng gồm ngân sách riêng, không có số của từng hoạt động. Bình chốt ngày 31/12/2026.
- Giữ constructor cũ của `CostInput`, `DayCost`, `Variant` nên test cũ không phải sửa.

## Test
- Ca mới trong `CostCalculatorTest` đạt.
- `ItineraryBudgetCostIT` đã viết, chưa chạy: cần Docker, chạy trên máy ảo. Test này gồm cả TASK-189 TC-08 và TASK-191 TC-11 (ghi chú, ngân sách, nơi dự phòng không gửi AI, không có trong chuyến chia sẻ và chuyến chép).
