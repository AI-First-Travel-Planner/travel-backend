# 31/12/2026 — TASK-206: cuộc La Cà của từng chuyến

Căn cứ: CR-024 §4.2, TASK-206, `assistant-api.md` v0.6 (CASC-E-058).

## Đã làm
- Mỗi chuyến đã có lịch trình có một cuộc giữ tới khi xoá chuyến (`is_kept`, V54). Cuộc hỏi chung vẫn xoá sau 2 giờ.
- Hai endpoint đọc: danh sách theo chuyến, lịch sử tin theo trang.
- Lời chào sinh lúc đọc, không lưu, nên chuyến chọn từ trước cũng có.
- AI chỉ đọc tin sau lần im lặng quá 2 giờ gần nhất, để câu nói cộc lốc không bị hiểu theo tin tuần trước.
- Trang chính sách quyền riêng tư đổi phần lưu tin La Cà, lên v2.

## Thứ tự merge
- V54 phải lên sau V51 (TASK-205), V52 và V53 (TASK-202 → 204). Lên trước thì lần deploy có số nhỏ hơn sẽ bị Flyway từ chối khởi động.

## Lùi lại
- Hoàn tác PR rồi deploy. Bản cũ sẽ dọn các cuộc im quá 2 giờ, tức mất tin đã giữ.
