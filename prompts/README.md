# prompts/

Prompt gửi nhà cung cấp AI (rule 07, FR-AI-04). Thư mục này là nguồn tài nguyên của Gradle: file prompt nằm ở gốc classpath lúc chạy.

- Mỗi prompt một file `<id>.v<N>.md`; front-matter: `id`, `version`, `model` (mã mô hình đã ghim), `evals`.
- Phần sau front-matter là chỉ dẫn hệ thống, gửi nguyên văn. Dữ liệu chuyến đi gửi riêng (JSON), không ghép vào prompt.
- Đổi nội dung hoặc mã mô hình ⇒ file version mới, commit `spec(prompt): …`, chạy lại eval trong front-matter.

| Prompt | Dùng ở | Đầu ra |
|---|---|---|
| `assistant-chat.v1.md` | `integrations/ai/GeminiAssistantModel`, cuộc hỏi chung (từ TASK-205) | `AssistantModel.Reply` kèm `Plan` (TASK-205 §5) |
| `assistant.v3.md` | `integrations/ai/GeminiAssistantModel` (từ BUG-015), từ TASK-205 chỉ dùng cho cuộc theo chuyến | `AssistantModel.Reply` (TASK-073 §5) |
| `assistant.v2.md` | không dùng từ BUG-015; v3 = v2 + luật riêng cho cuộc hỏi chung (chào tự nhiên, nhờ lên lịch thì tóm tắt và chỉ sang "Lên lịch với AI"), không hỏi lại điều đã biết, đủ mỗi kiểu nơi được nhắc, câu hỏi giờ tới chỉ khi được hỏi giờ đến. Quay lại v2: đổi hằng `PROMPT` | như trên |
| `assistant.v1.md` | không dùng từ TASK-178; v2 = v1 + `earliestStart` thay `departureTime` ở luật giờ ngày đầu, không tự chọn giờ đã qua, giờ đến nơi (hỏi lại, không đoán), nơi thêm mới phải xong trước giờ đóng cửa. Quay lại v1: đổi hằng `PROMPT`, v1 bỏ qua `earliestStart` | như trên |
| `plan-options.v13.md` | `integrations/ai/GeminiPlannerModel` (từ TASK-139) | `PlannerResponse` (TASK-011 §5.2, thêm `extra` ở TASK-042 §5), ID là mã ngắn |
| `plan-options.v12.md` | chỉ dùng để đo ở TASK-139, `pace_ok` 22%; v13 = v12 + `targetPlaces` ghi theo tên phương án (`option1`, `option2`, `option3`) thay mảng ba số, nhắc kỹ không dùng lại địa điểm giữa các ngày. v12 không khớp dữ liệu code đang gửi | như trên |
| `plan-options.v11.md` | không dùng từ TASK-139; v12 = v11 + số địa điểm mỗi ngày theo `targetPlaces` cho từng phương án, dùng lại tối đa một nửa thay cho "khác nhau ít nhất 3 địa điểm". Quay lại v11: đổi hằng `PROMPT`, v11 bỏ qua `targetPlaces` | như trên |
| `plan-options.v10.md` | chỉ dùng để đo ở TASK-117; v11 = v10 + nói rõ `previousOptions` là danh sách cần tránh, không viết lại mã đã dùng (v10 làm AI chép lại địa điểm cũ ở lần gọi thứ hai) | như trên |
| `plan-options.v9.md` | không dùng từ TASK-117; v10 = v9 + địa điểm, điểm đến mang mã ngắn `p12`, `d1` thay UUID. Quay lại v9 phải hoàn tác cả code, v9 không hiểu mã ngắn | như trên |
| `plan-options.v8.md` | không dùng từ BUG-009; v9 = v8 + quy tắc 17 đòi đúng 3 địa điểm dự phòng mỗi ngày (v8 "tối đa 3", AI chỉ trả 0–1) | như trên |
| `plan-options.v7.md` | không dùng từ TASK-042; v8 = v7 + quy tắc 17 (địa điểm dự phòng `extra` của mỗi ngày) | như trên |
| `plan-options.v6.md` | không dùng từ TASK-041; v7 = v6 + `previousOptions` và quy tắc 16 (lần gọi thêm tránh lặp bộ địa điểm) | như trên |
| `plan-options.v5.md` | không dùng từ TASK-039; v6 = v5 + quy tắc 8 nêu mốc buổi (chiều từ 12:00, tối từ 17:00) | như trên |
| `plan-options.v3.md` | không dùng; v5 = v3 + hoạt động giữ lại khi tạo lại (`retained`) | như trên |

`v1`, `v2`, `v4` là vết thử, không dùng (TASK-018 §11).
