# 31/12/2026 — TASK-204: thông báo và đẩy FCM cho tin nhắn riêng

Căn cứ: TASK-204 (CR-026), `notification-api.md` v0.2 §1.3, §3.2, §3.6, §3.7.

## Đã làm
- Tin mới ghi hộp và hàng chờ đẩy ngay trong giao dịch gửi tin. Rollback thì không còn gì.
- Gộp theo người nhận và cuộc trong 5 phút, mỗi nhóm đẩy tối đa một lần. Đọc tới tin cuối thì nhóm kết thúc và đẩy đang chờ bị bỏ.
- Tắt cuộc hoặc tắt công tắc thì bỏ đẩy đang chờ, hộp giữ nguyên. Bộ gửi kiểm lại mốc đọc, tắt cuộc và chặn ngay trước khi gửi.
- Tin nhắn có trần 200 dòng hộp và 60 lần đẩy mỗi giờ riêng, không tranh với loại khác.
- FCM chỉ nhận câu "Bạn có tin nhắn mới", loại và id thông báo.
- Migration `V56`.

## Quyết định nhỏ
- Thứ tự khoá: dòng cuộc trước, người nhận sau. Gửi nhiều người thì khoá hết cuộc rồi mới khoá người nhận theo id. Đọc trong cuộc không lấy khoá người nhận.
- Vì ghi hộp cùng giao dịch với tin (contract §1.3), lỗi khi ghi hộp làm lượt gửi lỗi theo và App gửi lại được.
- `target.conversationId` chỉ có ở đích tin nhắn. Response của loại cũ không đổi.

## Test
- Test không cần Docker chạy trên máy Bình. `ChatNotificationIT` cần Docker: mới biên dịch, chưa chạy trên máy này.

## Trước khi bật trên staging
- Đẩy thật cần `INTEGRATION_PUSH=fcm`. Đang là `mock` thì chỉ có hộp thông báo và WebSocket.

## Sau review
- Lượt gửi giữ tài khoản người nhận trước khi khoá cuộc, để không khoá chết khi họ xoá tài khoản cùng lúc.
