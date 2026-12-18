# 2026-12-18 · TASK-062 lưu chuyến được chia sẻ

## Quyết định

- Ghi nhận: Bình chốt 18/12/2026 (thẻ 17:01): làm liền TASK-059 → 065, nhánh xếp chồng (journal TASK-059). Nhánh này xếp trên `backend/feat/task-061-saved-places`; `specs/` giữ ghim 77ca122.
- Lưu: xem được (`404`) rồi chuyến của mình (`422 COMMUNITY_SAVE_OWN_TRIP`); lưu lặp lại giữ `savedAt` cũ. Response `SavedItem` (`kind = shared_trip`, `note = null`, `place = null`, `sharedTrip` là `SharedTripSummary` đọc lại sau khi lưu, có `saveCount`, `isSaved` mới).
- Bỏ lưu kiểm quyền như lưu (contract §2.10); mất quyền ⇒ `404`, dòng giữ (§6). Bỏ lưu chuyến của mình (xem được, chưa lưu) ⇒ `200`.
- `sharedTripId` sai dạng ⇒ `404`.

## Việc đã làm

- `V30__community_saved_trip.sql`: PK `(account_id, shared_trip_id)`, chỉ mục `(account_id, saved_at DESC)` và `(shared_trip_id)` (đếm theo bài).
- `PUT`, `DELETE /community/me/saved/shared-trips/{sharedTripId}`: `SavedTripController`, `SavedTripService`, `SavedTripRepository`. Mã lỗi `COMMUNITY_SAVE_OWN_TRIP` (422).
- `SharedTripMapper` nhận `saveCount`, `isSaved`; `SharedTripQueryService` đếm theo lô.

## Rà giao dịch

- Chết giữa chừng: một câu ghi.
- Chồng request: hai `PUT` ⇒ `ON CONFLICT DO NOTHING`, một dòng.
- Ghi lỗi: bỏ chia sẻ giữa lúc kiểm và lúc ghi ⇒ SQLState 23503 ⇒ `404`.

## Bằng chứng

- Test đỏ trước: fac2eca; code xanh sau: commit `feat(TASK-062)`.
- /code-review medium: không có điểm quan trọng.
- `./gradlew build` xanh: 1162 test, 0 lỗi; `SavedTripIT` 6/6 (TC-01 → TC-06).
