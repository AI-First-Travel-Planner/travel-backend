# 2026-12-18 · TASK-051 danh sách người theo dõi, đang theo dõi

## Quyết định

- Ghi nhận: Bình bảo "làm đi" sau khi TASK-050 merge (#88, spec #87) → làm TASK-051 (chain CH-046-community 6/20). Ghim `specs/` 6beae0c.
- Chặn **hai chiều** giữa người gọi và chủ hồ sơ ⇒ `404 COMMUNITY_PROFILE_NOT_FOUND` (contract §2, R-12.1). Phiếu FR-T051-2 chỉ ghi "chặn người gọi"; người gọi đã chặn chủ hồ sơ cũng trả `404`, vì contract chỉ cho ngoại lệ hồ sơ rút gọn ở §2.1 (/code-review).
- `pagination.total` tính cùng câu lệnh với trang (`count(*) OVER ()`) để không lệch khi có người theo dõi, chặn chen giữa; trang rỗng (offset quá cuối) đếm riêng.
- Chưa thêm index `(follower_id, created_at DESC)` cho `following`: phiếu không có migration, dữ liệu đồ án nhỏ; thêm khi có số đo chậm.

## Việc đã làm

- `GET /community/profiles/{accountId}/followers`, `…/following` → `ProfileSummary` mới theo dõi trước + `pagination`, bỏ người chặn hai chiều với người xem, `isFollowing` theo người xem.
- Hồ sơ `private` của người khác ⇒ `403 COMMUNITY_PROFILE_PRIVATE`.

## Rà giao dịch

- Chỉ đọc, một giao dịch; trang và tổng cùng một câu lệnh.

## Bằng chứng

- Test đỏ trước: 548c0b4, a40d6f2; code xanh: 7b31e67, 0848c71.
- `./gradlew build` xanh: 1074 test, 0 lỗi (commit 0848c71).
- /code-review: 1 điểm quan trọng (người gọi đã chặn chủ hồ sơ vẫn xem được danh sách) và 4 điểm nhỏ (tổng lệch trang, index, thiếu test biên, thứ tự import); đã sửa trừ index (ghi ở trên).
