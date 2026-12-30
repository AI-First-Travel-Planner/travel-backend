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
- Toàn bộ test trên máy ảo Linux tại `98bdee4`: 2.225 test, 2.224 đạt, 1 đỏ, 0 bỏ qua. Test đỏ là `ListPlanOptionsIT.limitOffset_pagesByRank_outOfRange422`, đỏ y hệt trên `main` b84ed7e: chuyến thử bắt đầu Chủ nhật thì dữ liệu giả không đủ nơi mở cửa thứ Hai.
- `ItineraryBackupIT` 10/10, `ItinerarySelectionExtrasIT` 4/4 đạt trên máy ảo.
- TC-08: kiểm `ItineraryPlaceUsage` trực tiếp, không nạp lại cả bộ dữ liệu.
- Sửa một test cũ: `ItineraryQueryIT.get_returnsSameItineraryAsSelected_allFields` từ 10 thành 11 field. Bình đồng ý ngày 31/12/2026.

## Khác phiếu
- Thêm `ItineraryBackupService`; sửa `ItineraryPinService` và `PlaceService` (đọc nơi theo id kể cả đã ẩn).
- Phiếu §6.2 chỉ từ chối đổi sang khi nơi dự phòng không còn đọc được. Code từ chối thêm trường hợp nơi dự phòng nằm ngoài các điểm đến của lịch và của chuyến, bằng mã riêng `ITINERARY_BACKUP_OUTSIDE_TRIP`: đổi sang nơi đó thì cả lịch không mở được nữa, vì nơi chính chỉ đọc theo các điểm đến này. Chỉ xảy ra khi đã đổi điểm đến của chuyến. Bình đồng ý mã và câu báo ngày 31/12/2026, đã ghi vào phiếu và contract.

## Sửa sau khi review PR 193

- Nơi dự phòng ngoài các điểm đến: tìm điểm đến có nơi đó bằng một câu rồi mới đọc điểm đến đó, thay vì đọc mọi điểm đến. Đọc cho chuyến chia sẻ thì bỏ qua bước này. Sửa thêm `PlaceSource`, `DbPlaceSource`, `PlaceStore`, ngoài §12 ban đầu.
- Hoàn tác xoá nhận cả nơi dự phòng thuộc điểm đến chỉ còn trong lịch. Trước đó bị `422`.
- Thêm ca thử: tạo lại lịch không gửi ghi chú, ngân sách, dự phòng cho AI (TASK-189 TC-08); chặng của ngày khác giữ nguyên khi đổi sang; đọc nơi theo id.
- Bộ test đầy đủ trên máy ảo tại `c2e391b`: 2.229 test, 2.228 đạt, 1 đỏ (`ListPlanOptionsIT` nêu ở trên).
