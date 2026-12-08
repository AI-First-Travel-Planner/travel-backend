# 08/12/2026 — TASK-029: giữ địa điểm bị gỡ khi nạp lại (OQ-BE-12)

Ghi nhận: Bình chốt OQ-BE-12 (08/12/2026, travel-spec PR #44) — giữ bản ghi và `id` khi địa điểm còn được lịch trình đã lưu hoặc phương án chờ chọn tham chiếu; ẩn khỏi tìm kiếm và tập ứng viên mới. Phiếu `TASK-029`.

## Đã làm
- `V12__place_retired.sql`: cột `place.retired_at` (NULL = đang dùng).
- `PlaceLoadService.load`: địa điểm vắng trong tệp mà còn được tham chiếu ⇒ ẩn (giữ thời điểm ẩn cũ nếu đã ẩn); không ⇒ xoá. Không còn từ chối lượt nạp vì lý do này (thay FR-T020-5). Địa điểm quay lại tệp ⇒ `retired_at = NULL`. Giờ mở cửa chỉ thay của địa điểm có trong tệp. `LoadResult.retired`, lệnh in `ẩn N`.
- `PlaceUsagePort`: lịch trình thêm gợi ý chưa xếp, `lodging_options`, `dining_options`; bản chụp phương án thêm `lodgingOptions`, `days[].diningOptions`.
- `PlaceSource.placesIncludingRetiredOf` (mặc định = `placesOf`); `DbPlaceSource.placesOf` bỏ địa điểm đã ẩn. `PlaceService.placesById` (đọc lịch trình) lấy cả đã ẩn; `activePlacesById` cho tập hợp lệ của sửa tay (`ItineraryEditService`).

## Test đổi theo spec
- `PlaceLoadIT.placeInSavedItinerary_rejected_nothingChanged`, `placeInPendingOption_rejected_nothingChanged` (TASK-020, kỳ vọng từ chối) thay bằng TC-01, TC-02 của TASK-029 (kỳ vọng ẩn) — FR-T020-5 bị thay theo quyết định OQ-BE-12, không phải sửa cho xanh.

## Kiểm 3 câu giao dịch
- Chết giữa chừng: một giao dịch, lỗi ⇒ rollback (`writeFailsAtLastStep_oldDataIntact` vẫn xanh).
- Hai lượt `load` cùng điểm đến: khoá tư vấn như cũ (`concurrentLoads_resultIsOneFileNotMixed` xanh).
- Job lập lịch chạy cùng lúc `load`: giữ như TASK-020 — chỉ chạy `load` khi không có người dùng.
