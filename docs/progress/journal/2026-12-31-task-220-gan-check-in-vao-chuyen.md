# 2026-12-31 · TASK-220 · Gắn bài check-in vào chuyến

- Việc đã làm: `community-api.md` v0.6: `tripId` khi đăng, `PUT`, `DELETE …/posts/{postId}/trip`, `suggestedTripId`, Kỷ niệm của chuyến; V61.
- Quyết định nhỏ: Kỷ niệm đọc thẳng từ bài đang gắn, không có bảng riêng. Khoản chi giữ `check_in_id`, có `edited_by_hand` để sửa bài không ghi đè khoản đã sửa tay (CQ-E07).
- Giao dịch: khoá chuyến theo id → bài → ảnh, cùng thứ tự với xoá chuyến; chết giữa chừng thì rollback cả bài và khoản chi; gắn song song chỉ một khoản.
- Vướng: tải ảnh thẳng vào Kỷ niệm, tiêu đề ảnh làm phiếu sau.
