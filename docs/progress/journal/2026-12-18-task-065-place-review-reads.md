# 2026-12-18 · TASK-065 đọc đánh giá, điểm chung, chuyến có ghé nơi

## Quyết định

- Ghi nhận: Bình chốt 18/12/2026 (thẻ 17:01): làm liền TASK-059 → 065, nhánh xếp chồng (journal TASK-059). Nhánh này xếp trên `backend/feat/task-064-place-reviews`; `specs/` giữ ghim 77ca122.
- Danh sách trả `data` là mảng + `pagination` (`ApiResponse.page`) như bảng tin; phiếu §5 ghi `{ items }`.
- Điểm chung tính lúc đọc (`count`, tổng sao), trung bình làm tròn 1 chữ số `HALF_UP` bằng `BigDecimal`; cùng bộ lọc chặn hai chiều như danh sách (phiếu §11, suy luận từ R-12.1). `myReview` không lọc (của chính mình).
- Chuyến có ghé nơi: id chuyến lấy qua `ItineraryPlaceUsage.tripIdsWithPlace` (module `itinerary`, lịch hiện tại), rồi dùng lại truy vấn bảng tin tab `for_you` (`public`, chặn hai chiều, bài đã ẩn, người đã ẩn) ⇒ một chỗ lọc. Chuyến của mình chỉ khi `public`.
- Ngoài §12: `ItineraryActivityRepository` (truy vấn id chuyến theo nơi, cần cho `tripIdsWithPlace`).

## Việc đã làm

- `GET /community/places/{placeId}/reviews`, `…/review-summary`, `…/shared-trips` trên `PlaceReviewController`; `PlaceReviewQueryService`, `PlaceSharedTripService`, `ReviewSummaryResponse`; `PlaceReviewRepository.page`, `totals`, `find`.

## Rà giao dịch

- Chỉ đọc; không ghi.

## Bằng chứng

- Test đỏ trước: commit `test(TASK-065)`; code xanh: commit `feat(TASK-065)`.
- /code-review medium: không có điểm quan trọng.
- `./gradlew build` xanh: 1180 test, 0 lỗi; `PlaceReviewReadIT` 4/4 (TC-01 → TC-04), `PlaceSharedTripsIT` 2/2 (TC-05, TC-06).
