# 2026-12-18 · TASK-064 viết, xoá đánh giá địa điểm

## Quyết định

- Ghi nhận: Bình chốt 18/12/2026 (thẻ 17:01): làm liền TASK-059 → 065, nhánh xếp chồng (journal TASK-059). Nhánh này xếp trên `backend/feat/task-063-saved-list`; `specs/` giữ ghim 77ca122.
- `stars` nhận nguyên nút JSON: số thực (`4.5`), chuỗi (`"4"`), `null`, thiếu, ngoài 1–5 ⇒ `422`, `fieldErrors.stars` (phiếu FR-T064-2), không `400`. `content` không phải chuỗi JSON ⇒ `400` như các body khác.
- `content` cắt khoảng trắng, ≤ 1000 ký tự (code point), rỗng ⇒ `null`; có ký tự NUL ⇒ `422`.
- Tạo hay thay theo `RETURNING (xmax = 0)` trong một câu `INSERT … ON CONFLICT DO UPDATE` ⇒ hai lần gửi đồng thời: một `201`, một `200`, một dòng (TC-07).
- Mọi endpoint §2.11: nơi không có hoặc ngừng dùng ⇒ `404 COMMUNITY_PLACE_NOT_FOUND`, kiểm trước khi xoá (sửa sau /code-review). Nơi có trong nguồn địa điểm nhưng chưa nạp bảng `place` (chạy mock) ⇒ khoá ngoại ⇒ `404` như TASK-061.
- Dữ liệu mẫu §5: 3 đánh giá `…e0101` (4, 5, 3 sao) của `mock:user-a`, `mock:user-b`, tài khoản số điện thoại mock (`…a0005`), id `…0000000f0101`–`0103`. Chỉ chèn khi nơi đã có trong bảng `place` và tài khoản còn (`INSERT … SELECT … WHERE EXISTS`, đọc bảng `place`, `account` chỉ trong câu seed để khoá ngoại không làm hỏng lúc khởi động); có rồi ⇒ bỏ qua.
- Ngoài §12: không.

## Việc đã làm

- `V31__community_review.sql`: `UNIQUE (account_id, place_id)`, `CHECK (stars BETWEEN 1 AND 5)`, chỉ mục `(place_id, created_at DESC)`, khoá ngoại `ON DELETE CASCADE` về tài khoản, nơi.
- `PUT`, `DELETE /community/places/{placeId}/reviews/me`: `PlaceReviewController`, `PlaceReviewService`, `PlaceReviewRepository`, `ReviewRequest`, `ReviewResponse` (§3.10). Mã lỗi `COMMUNITY_REVIEW_NOT_FOUND`.
- `CommunityMockSeeder.seedReviews`.

## Rà giao dịch

- Chết giữa chừng: một câu ghi.
- Chồng request: `ON CONFLICT DO UPDATE` ⇒ một dòng; test đồng thời TC-07.
- Ghi lỗi: khoá ngoại `place` ⇒ `404`; lỗi khác ném lại.

## Bằng chứng

- Test đỏ trước: 97289dc; code xanh: 9dd9d45.
- /code-review medium: 1 điểm (xoá đánh giá ở nơi đã ngừng dùng trả `200`, contract §2.11 đòi `404`). Test fda582d (đỏ), sửa f9deac3.
- `./gradlew build` xanh: 1174 test, 0 lỗi; `PlaceReviewWriteIT` 9/9 (TC-01 → TC-07, dữ liệu mẫu, nơi ngừng dùng). TC-05 so `rating`, `ratingCount` qua `GET /place/destinations/{id}/places` vì `place-api.md` không có `GET /places/{id}`.

## Review cả PR #97 (18/12/2026)

- Ghi nhận: Bình chốt 18/12/2026 ("oke làm đi"): chạy /code-review high trên toàn bộ PR #97, sửa trên nhánh đó, mỗi lỗi một test tái hiện.
- Nạp lại dữ liệu địa điểm xoá vĩnh viễn đánh giá, mục đã lưu (cũng đúng với TASK-061): lệnh `load` chỉ ẩn nơi bị bỏ khi một `PlaceUsagePort` báo đang dùng, mà chưa cổng nào đọc bảng cộng đồng ⇒ `DELETE FROM place` kéo theo `ON DELETE CASCADE`. Sửa: `CommunityPlaceUsage` (module `community`) báo nơi có trong `community_review`, `community_saved_place` ⇒ nơi bị ẩn, dòng của người dùng còn. Khoá ngoại cascade giữ nguyên (§5b). Test e92a9fd (`PlaceLoadIT.placeReviewedOrSaved_retired_communityRowsKept`, đỏ), sửa 38eac91.
- `./gradlew build` xanh: 1183 test, 0 lỗi.
