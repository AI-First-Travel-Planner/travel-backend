# 2026-12-18 · TASK-063 danh sách đã lưu

## Quyết định

- Ghi nhận: Bình chốt 18/12/2026 (thẻ 17:01): làm liền TASK-059 → 065, nhánh xếp chồng (journal TASK-059). Nhánh này xếp trên `backend/feat/task-062-saved-shared-trips`; `specs/` giữ ghim 77ca122.
- Response theo quy ước dự án: `data` là mảng `SavedItem` + `pagination` (`ApiResponse.page`), như bảng tin TASK-056; phiếu §5 ghi `{ items }`.
- `kind` thiếu hoặc khác `place`, `shared_trip` ⇒ `422 COMMON_VALIDATION_FAILED`, `fieldErrors[0].field = kind`. `limit`, `offset` kiểm như bảng tin.
- `place`: đọc mọi dòng đã lưu của người gọi, lọc nơi còn trong nguồn địa điểm đang dùng (`PlaceService.activePlaces`, qua service module `place`), rồi phân trang trong bộ nhớ — `total` đếm sau lọc. Số nơi một người lưu nhỏ, chấp nhận.
- `shared_trip`: lọc quyền xem trong SQL (`SharedTripAccess.visibleSql`), `total` theo SQL. Bài không dựng được lịch (OQ-BE-12) bị `assembleList` bỏ sau khi đếm ⇒ trang có thể ít hơn `total`, như bảng tin TASK-056; /code-review nêu lại, giữ nhất quán, PR nêu để Sang xem.
- Ngoài §12: `PlaceService` (thêm `activePlaces` theo lô), `SavedItemResponse`.

## Việc đã làm

- `GET /community/me/saved`: `SavedListController`, `SavedListService`; `SavedPlaceRepository.allOf`, `SavedTripRepository.pageVisible` (một truy vấn kèm `count(*) OVER ()`).

## Rà giao dịch

- Chỉ đọc; không ghi.

## Bằng chứng

- Test đỏ trước: commit `test(TASK-063)`; code xanh sau: commit `feat(TASK-063)`.
- /code-review medium: 1 điểm (`total` lệch khi có bài không dựng được lịch), giữ như TASK-056, nêu trong PR.
- `./gradlew build` xanh: 1165 test, 0 lỗi; `SavedListIT` 3/3 (TC-01 → TC-03, TC-01 thêm ca bị chặn, TC-02 thêm phân trang).
