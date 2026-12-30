# 29/12/2026 — TASK-178: câu lệnh trợ lý La Cà theo luật giờ đi mới (v2 đạt ngưỡng)

Căn cứ: TASK-178, specs ghim `0c9d4e3`. Q1 đến Q4 đã chốt ở §11 của phiếu.

## Đã làm
- Bộ đo bằng Gemini thật: `./gradlew evalAssistant`, 11 tình huống ở `evals/fixtures/assistant/live-cases.json`. Nhãn `live-assistant` bị loại khỏi `./gradlew test`, nên test và CI không gọi AI.
- EVAL-05 tất định thêm 3 ca giờ đi (TC-05, 06, 07). Ba ca xanh ngay từ đầu, như §10 của phiếu đã ghi.
- Câu lệnh `assistant.v2.md` và trường `earliestStart` lấy từ cùng kết quả `ReplyRunner.bounds` mà máy chủ kiểm. `.env.example` sửa điều kiện bật cờ.
- Đo câu lệnh v1 bằng Gemini thật: nhóm N đạt 15/15, nhóm T trượt 5/10, nên theo §10 làm tiếp v2. Bảng số ở `evals/README.md`. Đã gọi 59 trên trần 120.
- `ReplyRunner.placeInput` mở cho cùng package, để bộ đo gửi địa điểm đúng như lúc chạy thật. Không đổi hành vi.

## Test
- Test không cần Docker của trợ lý và adapter AI: 115 test, 0 lỗi. TC-04 đỏ trước khi có code.
- Bộ đo với AI giả: trả lời đúng thì cả 11 tình huống đạt; trả lời theo luật cũ hoặc tự đoán giờ đến thì cả 11 trượt.
- Thiếu `GEMINI_API_KEY` thì lệnh đo dừng, chưa gọi AI lần nào.
- `AssistantIT` 42 test, 0 lỗi, gồm TC-01, 02, 03.
- Toàn bộ test trên code `ad7d486`: 1872 test, 0 lỗi.
- Sau khi ghép `main` (`cc1c870`), trên commit `1cd6cae`: 1.941 test, 0 lỗi, 0 bỏ qua, chạy ngày 30/12 ở một máy Linux khác (JDK 21, Docker). Không chạy bằng CI vì đã hết phút.

## Cách hiểu ở chỗ phiếu chưa nói rõ
- Đầu ra AI không đọc được tính là trượt; chỉ lỗi mạng mới chạy lại một lần.
- Sai khoá, hết tiền (`http 4xx` khác 408, 429) thì dừng cả lượt để không gọi tiếp vô ích.
- "Không nêu giờ hay số giờ đi đường" (LC-10) chấm bằng mẫu chữ trên câu trả lời, nên báo cáo in câu bị trượt để đọc lại bằng mắt.

## Lỗi giờ đóng cửa (Q5, Bình chốt 29/12/2026)
- Đo v1 thấy AI xếp nơi cần 120 phút vào 15:30–17:30 trong khi nơi đó đóng cửa 17:00. v2 thêm một câu dặn ở quy tắc 6, để ở commit riêng nên bỏ ra được mà không ảnh hưởng phần còn lại.

## Sửa sau rà soát
- Review lần 1: REQUEST CHANGES, không vi phạm hard rule.
- Câu dặn giờ đóng cửa chỉ còn áp cho `ADD`. Bản đầu áp cho mọi thao tác nên AI có thể rút ngắn hoạt động đang có khi chỉ được nhờ dời giờ.
- Bộ đo chấm lại đúng các câu về giờ đến: nhận câu hỏi lại không có dấu hỏi; bắt "120 phút", "vài tiếng", "13 giờ 30". In cả câu đạt của LC-08, LC-10 và ghi chú khi thời lượng bị đổi. Có ca kiểm cho từng câu.
- Bộ đo sửa sau khi đo v1. 5 câu LC-10 của v1 vẫn trượt theo cách chấm mới, vì không câu nào hỏi lại giờ tới.

## Đo v2 và lùi giờ cho kịp giờ đóng cửa (Q6, Bình chốt 29/12/2026)
- Lượt 1 chưa đạt: LC-05 3/5, LC-09 1/5, LC-10 3/5. AI vẫn không so với giờ đóng cửa dù đã dặn.
- `ChangeDraft.endByClosing`: nơi `ADD` bắt đầu trong giờ mở cửa mà xong sau giờ đóng thì kéo sớm lên, giữ thời lượng, rồi kiểm như cũ (§6.4). Test đỏ trước, không đổi test cũ.
- Quy tắc 13 bắt buộc hỏi "Bạn dự kiến mấy giờ tới?".
- Review lần 2: APPROVE. Góp ý nhỏ để lại: LC-10 vẫn chấm bằng mẫu chữ nên phải đọc cả câu đạt; chưa có ca cho nơi có hai khoảng mở cửa trong ngày; người dùng đã nói giờ đến rồi hỏi lại thì La Cà vẫn nói chưa tính được.
- Lượt 2 đạt mọi ngưỡng, bảng số ở `evals/README.md`. Cả đợt đã gọi 169 trên trần 180.

## Còn lại
- Sang đồng ý Q5, Q6, gồm giới hạn mất khoảng di chuyển, 30/12/2026 (Bình báo lại).
- Đã ghim specs `ef93441` (Q5, Q6 đã vào `main`).
- Chưa bật cờ `PLANNER_DAY_SPREAD`.
