# 29/12/2026 — TASK-178: câu lệnh trợ lý La Cà theo luật giờ đi mới (chờ đo v2)

Căn cứ: TASK-178, specs ghim `0c9d4e3`. Q1 đến Q4 đã chốt ở §11 của phiếu.

## Đã làm
- Bộ đo bằng Gemini thật: `./gradlew evalAssistant`, 11 tình huống ở `evals/fixtures/assistant/live-cases.json`. Nhãn `live-assistant` bị loại khỏi `./gradlew test`, nên test và CI không gọi AI.
- EVAL-05 tất định thêm 3 ca giờ đi (TC-05, 06, 07). Ba ca xanh ngay từ đầu, như §10 của phiếu đã ghi.
- Câu lệnh `assistant.v2.md` và trường `earliestStart` lấy từ cùng kết quả `ReplyRunner.bounds` mà máy chủ kiểm. `.env.example` sửa điều kiện bật cờ.
- Đo câu lệnh v1 bằng Gemini thật: nhóm N đạt 15/15, nhóm T trượt 5/10, nên theo §10 làm tiếp v2. Bảng số ở `evals/README.md`. Đã gọi 59 trên trần 120.
- `ReplyRunner.placeInput` mở cho cùng package, để bộ đo gửi địa điểm đúng như lúc chạy thật. Không đổi hành vi.

## Test
- Test không cần Docker của trợ lý và adapter AI: 114 test, 0 lỗi. TC-04 đỏ trước khi có code.
- Bộ đo với AI giả: trả lời đúng thì cả 11 tình huống đạt; trả lời theo luật cũ hoặc tự đoán giờ đến thì cả 11 trượt.
- Thiếu `GEMINI_API_KEY` thì lệnh đo dừng, chưa gọi AI lần nào.
- Chưa chạy TC-01, 02, 03 (`AssistantIT`, cần Docker) và toàn bộ test.

## Cách hiểu ở chỗ phiếu chưa nói rõ
- Đầu ra AI không đọc được tính là trượt; chỉ lỗi mạng mới chạy lại một lần.
- Sai khoá, hết tiền (`http 4xx` khác 408, 429) thì dừng cả lượt để không gọi tiếp vô ích.
- "Không nêu giờ hay số giờ đi đường" (LC-10) chấm bằng mẫu chữ trên câu trả lời, nên báo cáo in câu bị trượt để đọc lại bằng mắt.

## Lỗi giờ đóng cửa (Q5, chờ Bình xác nhận)
- Đo v1 thấy AI xếp nơi cần 120 phút vào 15:30–17:30 trong khi nơi đó đóng cửa 17:00. v2 thêm một câu dặn ở quy tắc 6, để ở commit riêng nên bỏ ra được mà không ảnh hưởng phần còn lại.

## Còn lại
- Bình xác nhận Q5. Đo câu lệnh v2 bằng Gemini thật (55 lần gọi, còn 61 trong trần).
- Chạy `AssistantIT` và toàn bộ test. Ghim lại specs khi Q5 vào `main`.
- Chưa bật cờ `PLANNER_DAY_SPREAD`.
