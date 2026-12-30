# 31/12/2026 — TASK-205: lên lịch qua chat với La Cà

Căn cứ: CR-024 §4.1, TASK-205, `assistant-api.md` v0.5 §3.8 (CASC-E-057).

## Đã làm
- Cuộc hỏi chung dùng câu lệnh và schema riêng (`assistant-chat.v1`). Sửa lịch theo chuyến giữ nguyên `assistant.v3`.
- AI đọc thông tin và viết lời đáp. Code ghép, kiểm và chọn câu hỏi tiếp theo, nên mỗi lần chỉ hỏi một điều và khớp `missing`.
- Bản đang gom lưu ở `assistant_message.trip_draft` (V51), xoá cùng cuộc.
- Không gửi AI ngân sách đã gom.

## Lùi lại
- Hoàn tác PR rồi deploy. Cột V51 để lại không ảnh hưởng.
