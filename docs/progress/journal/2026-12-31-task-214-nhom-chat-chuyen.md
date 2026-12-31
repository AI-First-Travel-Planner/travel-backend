# 31/12/2026 · TASK-214 · Nhóm chat của chuyến

Hợp đồng: `chat-api.md` v0.3 §1.5, §2.12. Migration V58. Chung nhánh với TASK-212, 213 vì cần thành viên chuyến.

## Cách làm
- `TripGroupService` nghe `TripMemberEvents` trong cùng giao dịch: người thứ hai vào thì có nhóm, ai ra thì mất cuộc. Thứ tự khoá: chuyến → cuộc.
- Mỗi người có mốc `joined_seq`; `ChatLens` gom hai quy tắc của người đọc: tin trước mốc coi như không có, tin của người đã chặn nhau bị che.
- Nơi tự thêm của chuyến lưu ở `chat_message.custom_place_id`, vì `place_id` chỉ trỏ tới nơi trong danh mục.
- Xoá chuyến: nhóm và tin mất theo khoá ngoại. Ảnh trong tin không còn ai giữ nên bộ dọn ảnh tự xoá, không cần bước riêng.

## Điều cần biết
- Người vừa vào đúng lúc một tin đang gửi có thể không được báo riêng tin đó, nhưng vẫn thấy khi mở nhóm.
- Tìm cuộc trò chuyện: nhóm khớp theo tên điểm đến, xếp sau cuộc hai người.

## Test
- Mới: `TripGroupChatIT` (10). Test nhắn riêng, WebSocket, thông báo cũ không đổi kỳ vọng; `RealtimeSocketTest` chỉ thêm tham số `hiddenByBlock = false` khi dựng tin.
