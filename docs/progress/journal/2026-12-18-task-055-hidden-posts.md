# 2026-12-18 · TASK-055 ẩn bài

## Quyết định

- Ghi nhận: Bình bảo làm tiếp chain sau khi TASK-054 merge (#92, spec #91) → làm TASK-055 (chain CH-046-community 10/20). Ghim `specs/` c7da373.
- Quyền ẩn dùng chung quyền xem (`SharedTripRepository.findVisible`, tức `SharedTripAccess.visibleSql`): bài `link` chưa mở, bài của người chặn hai chiều, id không có ⇒ `404 COMMUNITY_POST_NOT_FOUND`.
- `postId` sai dạng UUID ⇒ `404` như `GET /shared-trips/{id}` (TASK-054), không trả `400`. `DELETE` với id sai dạng trả `{ isHidden: false }`, không ghi gì.
- Chủ bài tự ẩn bài của mình: phiếu không cấm, chủ luôn xem được bài ⇒ vẫn ghi dòng. Khác ẩn người đăng (TASK-049, tự ẩn mình không ghi). Bảng tin (TASK-056) quyết có lọc bài của chính mình hay không.
- `CommunityAccess.hiddenPosts(viewer)` cho TASK-056, TASK-065. Sửa chú thích `hiddenAuthors`: bảng tin ở TASK-056, không phải 055.

## Việc đã làm

- `V24__community_hidden_post.sql`: PK `(account_id, shared_trip_id)`, FK `ON DELETE CASCADE` về `account` và `community_shared_trip`, chỉ mục theo `shared_trip_id`.
- `PUT`, `DELETE /community/hidden-posts/{postId}`: `HiddenPostController`, `HiddenPostService`, `HiddenPostRepository`. Mã lỗi `COMMUNITY_POST_NOT_FOUND`.

## Rà giao dịch

- Chết giữa chừng: mỗi thao tác một câu ghi trong một giao dịch.
- Chồng request: hai `PUT` cùng lúc ⇒ `ON CONFLICT DO NOTHING`, vẫn một dòng; `DELETE` không có dòng thì không lỗi.
- Ghi lỗi: chuyến bị bỏ chia sẻ hoặc tài khoản bị xoá giữa lúc kiểm và lúc ghi ⇒ vi phạm khoá ngoại ⇒ `404 COMMUNITY_POST_NOT_FOUND`.

## Bằng chứng

- Test đỏ trước: 23e53ff; code xanh: 4929e2c.
- `./gradlew build` xanh: 1106 test, 0 lỗi. `HiddenPostIT` 5/5 (TC-01 → TC-04, thêm ca chặn hai chiều).
- /code-review: không có điểm quan trọng.
