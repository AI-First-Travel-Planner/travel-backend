# 31/12/2026 — TASK-191: nơi dự phòng và đổi sang nơi dự phòng

Căn cứ: TASK-191 (CR-022), `itinerary-api.md` v0.21 §2.6, 2.8, 2.9, 2.13, 3.4 (PR travel-spec 271, merge ngày 31/12/2026). Sang xác nhận câu 1 và câu 2 của CR-022, Bình báo lại ngày 31/12/2026. Specs ghim ở 0cc4586.

## Đã làm
- `backupPlaceId` ở `PATCH`, ở `PUT` khi `id = null`; `backup.place` ở response; giữ dự phòng khi chọn phương án mới.
- `POST …/activities/{id}/backup-swap`: hai nơi đổi chỗ trong một lần ghi, chặng của ngày tính lại sau khi commit.
- `PUT` đổi nơi thành đúng nơi dự phòng thì bỏ dự phòng.
- Nơi đang làm dự phòng tính là đang được dùng khi nạp dữ liệu địa điểm.
- Migration `V50`. Postman: thêm một request.

## Test
- Ca mới trong `ActivityEditsTest`, `FlywayMigrationVersionsTest` đạt.
- `ItineraryBackupIT` và ca mới trong `ItinerarySelectionExtrasIT` đã viết, chưa chạy: cần Docker, chạy trên máy ảo.
- TC-08: kiểm `ItineraryPlaceUsage` trực tiếp, không nạp lại cả bộ dữ liệu.
- Sửa một test cũ: `ItineraryQueryIT.get_returnsSameItineraryAsSelected_allFields` từ 10 thành 11 field. Bình đồng ý ngày 31/12/2026.

## Khác phiếu
- Thêm `ItineraryBackupService`; sửa `ItineraryPinService` và `PlaceService` (đọc nơi theo id kể cả đã ẩn).
- Phiếu §6.2 chỉ từ chối đổi sang khi nơi dự phòng không còn đọc được. Code từ chối thêm trường hợp nơi dự phòng nằm ngoài các điểm đến của lịch và của chuyến, bằng mã riêng `ITINERARY_BACKUP_OUTSIDE_TRIP`: đổi sang nơi đó thì cả lịch không mở được nữa, vì nơi chính chỉ đọc theo các điểm đến này. Chỉ xảy ra khi đã đổi điểm đến của chuyến. Bình đồng ý mã và câu báo ngày 31/12/2026, đã ghi vào phiếu và contract.
