# 29/12/2026 — TASK-178: câu lệnh trợ lý La Cà theo luật giờ đi mới (đang làm)

Căn cứ: TASK-178, specs ghim `0c9d4e3`. Q1 đến Q4 đã chốt ở §11 của phiếu.

## Đã làm
- Bộ đo bằng Gemini thật: `./gradlew evalAssistant`, 11 tình huống ở `evals/fixtures/assistant/live-cases.json`. Nhãn `live-assistant` bị loại khỏi `./gradlew test`, nên test và CI không gọi AI.
- EVAL-05 tất định thêm 3 ca giờ đi (TC-05, 06, 07). Ba ca xanh ngay từ đầu, như §10 của phiếu đã ghi.
- `ReplyRunner.placeInput` mở cho cùng package, để bộ đo gửi địa điểm đúng như lúc chạy thật. Không đổi hành vi.

## Test
- `AssistantEvalTest` 23 test, `AssistantModelLiveEval` 5 test với AI giả: 0 lỗi. Trả lời đúng thì cả 11 tình huống đạt; trả lời theo luật cũ hoặc tự đoán giờ đến thì cả 11 trượt.
- Thiếu `GEMINI_API_KEY` thì lệnh đo dừng, chưa gọi AI lần nào.
- Chưa chạy toàn bộ test.

## Cách hiểu ở chỗ phiếu chưa nói rõ
- Đầu ra AI không đọc được tính là trượt; chỉ lỗi mạng mới chạy lại một lần.
- Sai khoá, hết tiền (`http 4xx` khác 408, 429) thì dừng cả lượt để không gọi tiếp vô ích.
- "Không nêu giờ hay số giờ đi đường" (LC-10) chấm bằng mẫu chữ trên câu trả lời, nên báo cáo in câu bị trượt để đọc lại bằng mắt.

## Còn lại
- Đo câu lệnh v1 bằng Gemini thật (55 lần gọi, chờ Bình đồng ý). Theo §10, v1 đạt cả nhóm N và T thì dừng, Bình quyết có cần v2 không.
- Sau đó: `assistant.v2.md`, `earliestStart`, TC-01 đến TC-04, đo v2, toàn bộ test, review.
- Chưa bật cờ `PLANNER_DAY_SPREAD`.
