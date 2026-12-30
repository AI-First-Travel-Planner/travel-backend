# 31/12/2026 — TASK-190: giữ ghi chú, ngân sách khi chọn phương án mới

Căn cứ: TASK-190 (CR-022 câu 4), `itinerary-api.md` v0.21 §2.6 (PR travel-spec 271, merge ngày 31/12/2026). Sang xác nhận câu 1 và câu 2 của CR-022, Bình báo lại ngày 31/12/2026. Specs ghim ở 0cc4586.

## Đã làm
- Đọc ghi chú, ngân sách của lịch cũ trước khi xoá ngày, ghép vào hoạt động mới theo nơi (ba lượt của §6.1), ghi cùng giao dịch.
- Lịch cũ được đọc bằng truy vấn chỉ lấy cột, không lấy entity: hoạt động ghim giữ id cũ trong phương án mới, entity cũ còn trong phiên sẽ làm lần ghi báo trùng id.

## Test
- `ActivityExtrasMatcherTest` đạt.
- Toàn bộ test trên máy ảo Linux tại `98bdee4`: 2.225 test, 2.224 đạt, 1 đỏ, 0 bỏ qua. Test đỏ là `ListPlanOptionsIT.limitOffset_pagesByRank_outOfRange422`, đỏ y hệt trên `main` b84ed7e: chuyến thử bắt đầu Chủ nhật thì dữ liệu giả không đủ nơi mở cửa thứ Hai.
- `ItinerarySelectionExtrasIT` 4/4 đạt trên máy ảo.

## Khác phiếu
- Sửa thêm `ItineraryActivityRepository` (truy vấn ở trên).
