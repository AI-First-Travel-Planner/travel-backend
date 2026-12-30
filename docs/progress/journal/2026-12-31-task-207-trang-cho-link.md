# 31/12/2026 — TASK-207: trang chờ của link chia sẻ chuyến

Căn cứ: travel-backend issue #188 (Sang duyệt 30/12/2026), TASK-207, `community-api.md` v0.4 (CASC-E-059). Bình chọn làm 31/12/2026.

## Đã làm
- `GET /s/{linkToken}` là trang HTML công khai, có "Mở app" và "Tải ứng dụng". Trang không đọc CSDL, nên mọi token ra cùng một trang.
- "Mở app" dùng đúng dạng `intent://s/{token}#Intent;…` mà App đã nhận (TASK-195). Token sai dạng không được đưa vào HTML.
- Thêm biến `ANDROID_PACKAGE`, `APP_DOWNLOAD_URL`. Giá trị sai dạng thì ứng dụng không khởi động, tránh gửi người dùng tới địa chỉ hỏng.
- Không có migration.

## Cần đặt trên Railway
- `WEB_BASE_URL=https://${{RAILWAY_PUBLIC_DOMAIN}}`. Thiếu biến này thì `linkUrl` vẫn trỏ `localhost`.
- `APP_DOWNLOAD_URL` là link mời của Firebase App Distribution. Chưa đặt thì trang ẩn nút "Tải ứng dụng".

## Còn mở
- Tên miền prod cho link: chờ Sang.
- Log ứng dụng không có token, nhưng nhật ký HTTP của Railway có thể ghi đường dẫn. Xem TASK-207 §11.

## Lùi lại
- Hoàn tác PR rồi deploy. Link đã gửi lại trả `401` như trước, không mất dữ liệu.
