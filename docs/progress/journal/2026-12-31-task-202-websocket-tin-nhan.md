# 31/12/2026 — TASK-202: vé và WebSocket cho nhắn riêng

Căn cứ: TASK-202 (CR-026), ADR-E14, `realtime-api.md` v0.1 (PR travel-spec 286, merge ngày 31/12/2026).

## Đã làm
- `POST /realtime/tickets`: vé 30 giây, đổi một lần, 20 vé mỗi phút mỗi tài khoản.
- `GET /realtime/socket`: đổi vé và kiểm phiên trước `101`; lỗi trả `401`, `403`, `429` kèm `Retry-After`, `503` khi không kiểm được phiên.
- Nhắn riêng phát sự kiện nội bộ trong giao dịch, chỉ khi có đổi thật. Khung WebSocket xếp hàng sau commit, dựng riêng cho từng người ngay trước khi gửi.
- Mỗi kết nối một hàng 64 khung. Đầy, dựng lỗi hoặc quá 16 KiB thì gửi `resync`; không gửi được thì đóng `1011`.
- Kiểm lại phiên trước mỗi khung và mỗi `ping`. Token hết hạn (khoảng 1 giờ) thì đóng `4401`, App xin vé mới.

## Quyết định nhỏ
- Không dùng `@EnableWebSocket`: nó tạo một `TaskScheduler` rỗng, làm Boot không tạo bộ lịch chung của các job nền. Đường dẫn gắn bằng một handler mapping riêng.
- Chỗ kết nối được giữ 10 giây lúc bắt tay để nhiều lần bắt tay cùng lúc không vượt năm thiết bị.
- `markRead` khoá dòng cuộc trước khi ghi mốc đọc, để đọc và gửi cùng lúc có thứ tự (TASK-204 cần).

## Khác phiếu
- Sửa thêm `ChatAccess` (hỏi quyền mà không ném lỗi). `ChatFixtures` của test thành public để test ở gói khác dùng lại.
- `RealtimeSocketIT` dùng CSDL thật với đường dây giả; bắt tay và WebSocket thật nằm ở `RealtimeSocketTest`, không cần CSDL.

## Trước khi bật trên staging
- `APP_BASE_URL` trên Railway phải là địa chỉ `https` đúng của backend, vì URL trả cho App lấy từ đây.
- Kiểm log của Railway và proxy không ghi query của đường dẫn socket (vé nằm ở query).

## Sau review
- Đăng xuất đóng kết nối và bỏ vé của đúng lần đăng nhập đó (so `auth_time`), kể cả khi App đã làm mới token sau lúc nối.
- Gửi khung dùng 64 luồng, nhường luồng sau mỗi khung; kiểm phiên và dựng khung tối đa 4 việc cùng lúc. Máy mạng yếu không làm máy khác chờ.
