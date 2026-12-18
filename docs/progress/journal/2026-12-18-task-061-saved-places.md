# 2026-12-18 · TASK-061 lưu địa điểm

## Quyết định

- Ghi nhận: Bình chốt 18/12/2026 (thẻ 17:01): làm liền TASK-059 → 065, nhánh xếp chồng (journal TASK-059). Nhánh này xếp trên `backend/feat/task-060-copy-shared-trip`; `specs/` giữ ghim 77ca122.
- Giữ khoá ngoại `place_id → place(id) ON DELETE CASCADE` như phiếu §5b. Chạy mock, bảng `place` trống (địa điểm đọc từ bộ mock) ⇒ lưu nơi chưa nạp bị khoá ngoại chặn ⇒ trả `404 COMMUNITY_PLACE_NOT_FOUND` (bắt riêng SQLState 23503), không `500`; test tự nạp dòng `place` cho nơi dùng (cùng cách TASK-064 §11 nêu). Staging chạy `INTEGRATION_PLACES=real` nên không vướng.
- `PlaceService.activePlace(UUID)`: tìm qua nguồn địa điểm của mọi điểm đến, bỏ nơi đã ẩn.
- Bỏ lưu: xoá được dòng ⇒ `200`; chưa lưu ⇒ `200` nếu nơi đang dùng, `404` nếu nơi không có. Nơi đã ẩn nhưng đã lưu vẫn bỏ lưu được.
- `note` có ký tự NUL ⇒ `422` (Postgres không lưu được), như bình luận TASK-057. `placeId` sai dạng ⇒ `404`.
- /code-review nêu: nạp lại dữ liệu địa điểm xoá cứng nơi không còn trong tệp và không bị lịch trình, phương án dùng ⇒ dòng đã lưu và ghi chú mất theo `ON DELETE CASCADE`. Giữ theo phiếu §5b (xoá theo); PR nêu để Sang xem có cần thêm `PlaceUsagePort` cho nơi đã lưu (đổi thành ẩn thay vì xoá).

## Việc đã làm

- `V29__community_saved_place.sql`: PK `(account_id, place_id)`, chỉ mục `(account_id, saved_at DESC)`.
- `PUT`, `DELETE /community/me/saved/places/{placeId}`: `SavedPlaceController`, `SavedPlaceService`, `SavedPlaceRepository` (`INSERT … ON CONFLICT DO UPDATE SET note … RETURNING`), `SavedItemResponse` (§3.9, `sharedTrip` điền ở TASK-062).
- Mã lỗi `COMMUNITY_PLACE_NOT_FOUND` (404).

## Rà giao dịch

- Chết giữa chừng: một câu ghi.
- Chồng request: hai `PUT` cùng lúc ⇒ `ON CONFLICT DO UPDATE`, một dòng, ghi chú của lần sau; `DELETE` không có dòng không lỗi.
- Ghi lỗi: khoá ngoại `place` ⇒ `404`; lỗi khác ném lại.

## Bằng chứng

- Test đỏ trước: 0d73ee7; code xanh sau: commit `feat(TASK-061)`.
- /code-review medium: 1 điểm (xoá theo khi nạp lại dữ liệu), giữ theo phiếu, nêu trong PR.
- `./gradlew build` xanh: 1156 test, 0 lỗi; `SavedPlaceIT` 5/5 (TC-01 → TC-04, nơi chưa nạp vào bảng `place`).
