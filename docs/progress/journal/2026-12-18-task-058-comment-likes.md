# 2026-12-18 · TASK-058 thích bình luận

## Quyết định

- Ghi nhận: Bình chốt 18/12/2026: phiếu TASK đã có trong spec thì làm luôn → làm TASK-058 (chain CH-046-community 13/20) sau khi TASK-057 merge (#95, spec #94). Ghim `specs/` 9c4e915 (main sau khi #94 merge; commit ghim đứng sau `feat` vì #94 merge giữa chừng, nội dung phiếu không đổi).
- Thích, bỏ thích: kiểm quyền xem bài trước (`404 COMMUNITY_POST_NOT_FOUND`), rồi bình luận phải thuộc bài và tác giả không chặn hai chiều với người gọi (`404 COMMUNITY_COMMENT_NOT_FOUND`), đúng FR-T058-1. Không lọc bình luận người gọi đã báo cáo (phiếu không nêu).
- `commentId` sai dạng UUID ⇒ `404 COMMUNITY_COMMENT_NOT_FOUND`; `postId` sai dạng ⇒ `404 COMMUNITY_POST_NOT_FOUND` (như TASK-057).
- `likeCount` trả về sau thao tác đếm mọi lượt thích của bình luận.
- Ngoài §12: DTO `CommentLikeResponse`.

## Việc đã làm

- `V26__community_comment_like.sql`: PK `(comment_id, account_id)`, khoá ngoại `ON DELETE CASCADE` về `community_comment`, `account`; chỉ mục theo `account_id`.
- `PUT`, `DELETE /community/posts/{postId}/comments/{commentId}/like` trong `PostCommentController`, `PostCommentService.setLiked`.
- `GET /comments` điền `likeCount`, `isLiked` theo lô (một truy vấn `count`, `bool_or` cho mọi gốc và câu trả lời của trang).

## Rà giao dịch

- Chết giữa chừng: mỗi thao tác một câu ghi trong một giao dịch.
- Chồng request: hai `PUT` cùng lúc ⇒ `ON CONFLICT DO NOTHING`, vẫn một dòng; `DELETE` không có dòng thì không lỗi.
- Ghi lỗi: bình luận hoặc tài khoản bị xoá giữa lúc kiểm và lúc ghi ⇒ vi phạm khoá ngoại (SQLState 23503) ⇒ `404 COMMUNITY_COMMENT_NOT_FOUND`.

## Bằng chứng

- Test đỏ trước: 61ec18b; code xanh: c068e5b.
- /code-review medium: không có điểm quan trọng.
- `./gradlew build` xanh: 1136 test, 0 lỗi. `CommentLikeIT` 5/5 (TC-01 → TC-04, tác giả chặn hai chiều); `PostCommentIT` 15/15.
