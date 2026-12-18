# 2026-12-18 · TASK-059 thích bài

## Quyết định

- Ghi nhận: Bình chốt 18/12/2026 (thẻ quyết định 17:01): làm liền 7 phiếu còn lại TASK-059 → 065, không chờ merge; mỗi phiếu một nhánh xếp chồng lên nhánh phiếu trước, một PR riêng; hỏi push một lần khi xong cả 7. Treo hard rule #4 theo `00-authority` §C: mỗi phiếu giữ commit và journal riêng.
- Ghim `specs/` 77ca122 (main sau travel-spec #95).
- `postId` sai dạng UUID ⇒ `404 COMMUNITY_POST_NOT_FOUND` (như TASK-057, 058).
- Bỏ thích kiểm quyền xem như thích (FR-T059-2 "cùng kiểm"). Hệ quả: người đã mất quyền xem (chặn, link đổi token) không bỏ thích được, lượt thích vẫn tính; khớp §6 phiếu ("lượt thích của người mất quyền vẫn tính"). /code-review nêu điểm này; giữ theo phiếu, PR nêu để Sang xác nhận.
- `Profile.likeCount` = số dòng `community_post_like` trên chuyến `level = 'public'` của chủ hồ sơ, đếm khi đọc; không lọc người thích bị chặn. Hồ sơ `private` của người khác vẫn `null` như TASK-050.

## Việc đã làm

- `V27__community_post_like.sql`: PK `(shared_trip_id, account_id)`, chỉ mục `account_id`, khoá ngoại `ON DELETE CASCADE` về chia sẻ và tài khoản.
- `PUT`, `DELETE /community/posts/{postId}/like`: `PostLikeController`, `PostLikeService`, `PostLikeRepository`.
- `SharedTripMapper` nhận `likeCount`, `isLiked`; `SharedTripQueryService` đếm theo lô (xem một bài, trang người đăng, bảng tin).
- `CommunityProfileService.withCounts` điền tổng lượt thích.

## Rà giao dịch

- Chết giữa chừng: một câu ghi trong một giao dịch.
- Chồng request: hai `PUT` cùng lúc ⇒ `ON CONFLICT DO NOTHING`; `DELETE` không có dòng không lỗi.
- Ghi lỗi: bỏ chia sẻ giữa lúc kiểm và lúc ghi ⇒ SQLState 23503 ⇒ `404 COMMUNITY_POST_NOT_FOUND`; lỗi dữ liệu khác ném lại.

## Bằng chứng

- Test đỏ trước: a22dd0a (+ 58195dc sửa đường dẫn JSON bảng tin trong test, không đổi giá trị mong đợi); code xanh sau ở commit `feat(TASK-059)`.
- /code-review medium: 1 điểm (bỏ thích sau khi mất quyền xem trả 404), giữ theo FR-T059-2, nêu trong PR.
- `./gradlew build` xanh: 1141 test, 0 lỗi; `PostLikeIT` 5/5 (TC-01 → TC-05; TC-02 thêm ca chặn, id sai dạng).
