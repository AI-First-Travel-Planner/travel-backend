# 2026-12-18 · TASK-057 bình luận

## Quyết định

- Ghi nhận: Bình chốt 18/12/2026: phiếu TASK đã có trong spec thì làm luôn → làm TASK-057 (chain CH-046-community 12/20) sau khi TASK-056 merge (#94, spec #93). Ghim `specs/` 277273a.
- Ghi nhận: Bình chốt 18/12/2026: `SharedTripViewIT.mockData_threeSharedTrips` đổi `commentCount` của bài mẫu `…c0001` từ `0` thành `3` (Type B, `00-authority` §A treo hard rule #3). Test viết ở TASK-054 lúc chưa có bình luận; `community-api.md` §5 và TASK-057 §1 ghi `…c0001` có 2 bình luận gốc, 1 câu trả lời. PR nêu để Sang xác nhận.
- `postId` sai dạng UUID ⇒ `404 COMMUNITY_POST_NOT_FOUND` (như TASK-054, 055). `replyToCommentId` sai dạng ⇒ `422 COMMON_VALIDATION_FAILED`; không có, thuộc bài khác, hoặc người gọi không thấy (chặn hai chiều, đã báo cáo) ⇒ `422 COMMUNITY_COMMENT_PARENT_INVALID`.
- `content` cắt khoảng trắng, đếm theo ký tự (code point) 1–300; có ký tự NUL ⇒ `422` (Postgres không lưu được).
- Xoá: kiểm quyền xem bài trước (`404 COMMUNITY_POST_NOT_FOUND`), rồi bình luận phải thuộc bài và người gọi là tác giả hoặc chủ bài, khác ⇒ `404 COMMUNITY_COMMENT_NOT_FOUND`.
- `commentCount` đếm mọi bình luận của bài (gốc + trả lời), không lọc theo người xem (TASK-057 §6: bình luận của người mất quyền vẫn tính số đếm).
- Bình luận mẫu `…0000000f0001`–`0003` thêm bằng `ON CONFLICT DO NOTHING` mỗi lần seed, như chia sẻ mẫu: xoá trong dev rồi khởi động lại thì có lại.
- Ngoài §12: `SharedTripQueryService` (lấy số bình luận theo lô cho `SharedTripMapper`), `SharedTripViewIT` (theo chốt trên).

## Việc đã làm

- `V25__community_comment.sql`: khoá ngoại `ON DELETE CASCADE` về `community_shared_trip`, `account`, `community_comment` (câu trả lời theo gốc); chỉ mục `(shared_trip_id, parent_comment_id, created_at, id)`, theo `parent_comment_id`, theo `author_id`.
- `GET`, `POST /community/posts/{postId}/comments`, `DELETE …/{commentId}`: `PostCommentController`, `PostCommentService`, `PostCommentRepository`, `CommentRequest`, `CommentResponse`. Đọc: một truy vấn gốc (kèm tổng) + một truy vấn trả lời theo lô (`row_number() ≤ 50`).
- `CommentReportTarget` (`targetType = comment`). Mã lỗi `COMMUNITY_COMMENT_NOT_FOUND`, `COMMUNITY_COMMENT_PARENT_INVALID`.
- `SharedTripMapper` nhận `commentCount`; `CommunityMockSeeder` thêm bình luận mẫu §5.

## Rà giao dịch

- Chết giữa chừng: `POST` ghi một dòng cùng bản ghi `Idempotency-Key` trong một giao dịch; `DELETE` một câu lệnh, câu trả lời xoá theo khoá ngoại.
- Chồng request: cùng key ⇒ trả lại kết quả cũ; khác key ⇒ hai bình luận (đúng nghĩa). Xoá hai lần ⇒ lần sau `404`.
- Ghi lỗi: bài bỏ chia sẻ hoặc gốc bị xoá giữa lúc kiểm và lúc ghi ⇒ vi phạm khoá ngoại (SQLState 23503) ⇒ `404 COMMUNITY_POST_NOT_FOUND` / `422 COMMUNITY_COMMENT_PARENT_INVALID`; lỗi dữ liệu khác không bị đổi nghĩa.

## Bằng chứng

- Test đỏ trước: 87db411; code xanh: 6094927.
- /code-review medium: 2 điểm quan trọng, đều sửa: trả lời được bình luận mình không thấy; ký tự NUL bị báo `404`. Test d02f866 (đỏ) rồi sửa dcde9ad.
- `./gradlew build` xanh: 1131 test, 0 lỗi. `PostCommentIT` 15/15 (TC-01 → TC-08, dữ liệu mẫu, phân trang, chặn, 2 ca review).
