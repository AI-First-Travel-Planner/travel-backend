# 2026-12-18 · TASK-049 ẩn người đăng và báo cáo

## Quyết định

- Ghi nhận: Bình bảo "làm" sau khi TASK-048 merge (#86, spec #85) → làm TASK-049 (chain CH-046-community 4/20). Ghim `specs/` d640a08.
- `ReportTarget` là điểm mở theo loại đối tượng; v0.1 chỉ có `AccountReportTarget`. `post`, `comment` chưa có resolver ⇒ `404 COMMUNITY_REPORT_TARGET_NOT_FOUND` tới TASK-054, TASK-057.
- Người bị báo xoá tài khoản ⇒ báo cáo giữ lại cho quản trị, `target_account_id` về `NULL` (theo phiếu §5b `ON DELETE SET NULL`).
- Báo cáo ghi cùng giao dịch với việc chốt bản ghi idempotency (`IdempotentExecution.runEntity`, như BUG-003), để gửi lại cùng key sau khi chết giữa chừng vẫn nhận `201` cũ (/code-review).
- Tự ẩn mình: contract không có mã lỗi, nên không ghi gì và trả `isHidden = false` (bài của mình luôn hiện với mình). Chọn khi sửa /code-review, nêu trong PR để Sang xác nhận.
- Bỏ ẩn không kiểm người kia (chỉ xoá dữ liệu của người gọi).

## Việc đã làm

- V22 `community_hidden_author`, `community_report` (`UNIQUE` người báo + đối tượng, `CHECK` enum, index hàng chờ).
- `PUT`, `DELETE /community/hidden-authors/{accountId}`; `POST /community/reports` (`201` mới, `200` đã báo).
- `CommunityAccess.hiddenAuthors` cho bảng tin (TASK-055).

## Rà giao dịch

- Chết giữa chừng: báo cáo và bản ghi idempotency commit cùng lúc; test chết sau commit gửi lại cùng key ⇒ `201` cùng `reportId`.
- Chồng request: 4 request báo cùng đối tượng song song ⇒ một dòng, đúng một `201` (`ON CONFLICT DO NOTHING` rồi đọc lại).
- Ghi lỗi: người bị báo hoặc bị ẩn xoá tài khoản giữa chừng ⇒ khoá ngoại ⇒ `404`, không `500`.

## Bằng chứng

- Test đỏ trước: 72b6b29, ab6e6cc; code xanh: cd8c65a, 7c21014.
- `./gradlew build` xanh: 1059 test, 0 lỗi (commit 7c21014). Test cộng đồng 61/61.
- /code-review: 2 điểm quan trọng (idempotency khác giao dịch; xoá tài khoản giữa chừng trả 500) và 1 điểm nhỏ (tự ẩn mình) đã sửa, có test cho idempotency và tự ẩn.
