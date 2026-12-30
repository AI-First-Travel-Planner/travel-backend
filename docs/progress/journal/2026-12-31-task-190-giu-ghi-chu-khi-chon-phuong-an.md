# 31/12/2026 — TASK-190: giữ ghi chú, ngân sách khi chọn phương án mới

Căn cứ: TASK-190 (CR-022 câu 4), `itinerary-api.md` v0.21 §2.6 (PR travel-spec 271, merge ngày 31/12/2026). Sang xác nhận câu 1 và câu 2 của CR-022, Bình báo lại ngày 31/12/2026. Specs ghim ở 0cc4586.

## Đã làm
- Đọc ghi chú, ngân sách của lịch cũ trước khi xoá ngày, ghép vào hoạt động mới theo nơi (ba lượt của §6.1), ghi cùng giao dịch.
- Lịch cũ được đọc bằng truy vấn chỉ lấy cột, không lấy entity: hoạt động ghim giữ id cũ trong phương án mới, entity cũ còn trong phiên sẽ làm lần ghi báo trùng id.

## Test
- `ActivityExtrasMatcherTest` đạt.
- `ItinerarySelectionExtrasIT` đã viết, chưa chạy: cần Docker, chạy trên máy ảo.

## Khác phiếu
- Sửa thêm `ItineraryActivityRepository` (truy vấn ở trên).
