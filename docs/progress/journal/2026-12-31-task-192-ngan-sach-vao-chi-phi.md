# 31/12/2026 — TASK-192: ngân sách riêng của hoạt động vào chi phí

Căn cứ: TASK-192 (CR-022 câu 3), `itinerary-api.md` v0.21 §3.8 (PR travel-spec 271, merge ngày 31/12/2026). Sang xác nhận câu 1 và câu 2 của CR-022, Bình báo lại ngày 31/12/2026. Specs ghim ở 0cc4586.

## Đã làm
- Hoạt động có ngân sách riêng đóng góp đúng số đó vào `attraction_tickets`, không nhân số người, không cộng giá vé, không bị tính là thiếu giá.
- La Cà xem trước chi phí theo hoạt động: hoạt động giữ id thì giữ ngân sách. Nơi bị đổi mà hoạt động có ngân sách riêng thì vẫn nêu được chênh lệch.
- Chuyến chia sẻ có bật "Chi phí": tổng gồm ngân sách riêng, không có số của từng hoạt động. Bình chốt ngày 31/12/2026.
- Giữ constructor cũ của `CostInput`, `DayCost`, `Variant` nên test cũ không phải sửa.

## Test
- Ca mới trong `CostCalculatorTest` đạt.
- Toàn bộ test trên máy ảo Linux tại `98bdee4`: 2.225 test, 2.224 đạt, 1 đỏ, 0 bỏ qua. Test đỏ là `ListPlanOptionsIT.limitOffset_pagesByRank_outOfRange422`, đỏ y hệt trên `main` b84ed7e: chuyến thử bắt đầu Chủ nhật thì dữ liệu giả không đủ nơi mở cửa thứ Hai.
- `ItineraryBudgetCostIT` 5/5 đạt trên máy ảo. Test này gồm cả TASK-189 TC-08 và TASK-191 TC-11 (ghi chú, ngân sách, nơi dự phòng không gửi AI, không có trong chuyến chia sẻ và chuyến chép).
