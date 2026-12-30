# 31/12/2026 — TASK-189: ghi chú và ngân sách riêng của hoạt động

Căn cứ: TASK-189 (CR-022), `itinerary-api.md` v0.21 §2.8, 2.9, 3.4, 3.15 ở nhánh spec của PR travel-spec 271, chưa merge. Bình cho code trước ở máy ngày 31/12/2026, chưa push; Sang chưa xác nhận câu 1 và câu 2.

## Đã làm
- `PATCH …/activities/{id}` nhận `note`, `budgetVnd` bên cạnh `isPinned`: vắng là giữ, `null` là xoá, có field sai thì không lưu field nào.
- `PUT …/activities` chỉ đọc hai field này khi `id = null` (hoàn tác xoá). Hoạt động có sẵn giữ giá trị đang lưu, kể cả khi gửi kèm giá trị sai.
- Ghi chú không nằm trong `toString` của body, lệnh, response.
- Migration `V49`, vì `V48` đã dùng cho phần nhắn riêng.
- Postman: thêm một request.

## Test
- `ActivityExtrasTest`, ca mới trong `ActivityEditsTest`, `FlywayMigrationVersionsTest` đạt.
- `ItineraryNoteBudgetIT` đã viết, chưa chạy: cần Docker, chạy trên máy ảo.
- Sửa một test cũ: `ItineraryQueryIT.get_returnsSameItineraryAsSelected_allFields` từ 8 thành 10 field. Bình đồng ý ngày 31/12/2026.

## Khác phiếu
- Thêm `ActivityFields` (đọc đúng kiểu JSON, dùng chung cho `PATCH` và `PUT`) và `ActivityExtrasTest`.
- Sửa `ItineraryPinService`, nơi đang xử lý `PATCH`.
- Bỏ thêm nửa cặp thay thế Unicode khỏi ghi chú, vì CSDL không lưu được.
