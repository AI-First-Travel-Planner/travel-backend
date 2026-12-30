# 31/12/2026 — TASK-203: công tắc Tin nhắn

Căn cứ: TASK-203 (CR-026), `notification-api.md` v0.2 §2.6, §3.4.

## Đã làm
- `GET`, `PATCH /notification/settings` có `messages`, mặc định `false`. Chỉ gửi `messages` thì hai công tắc cũ giữ nguyên, và ngược lại.
- Tắt `messages` thì xoá riêng đẩy tin nhắn đang chờ; hộp thông báo giữ nguyên.
- Migration `V55`.

## Cần người quyết
- `NotificationIT.settings` (TASK-068) đang chờ `PATCH {"messages": true}` trả `422`, vì lúc đó `messages` là field lạ. Contract v0.2 cho phép field này nên ca đó sẽ đỏ. Chưa sửa giá trị mong đợi cũ, chờ xác nhận.

## Số migration
- Dùng `V55`, `V56` vì `V54` đã có trên `main` và Flyway của dự án không nhận số nhỏ hơn số đã chạy.
