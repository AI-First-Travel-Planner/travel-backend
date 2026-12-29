# 29/12/2026 — TASK-163: bữa ăn ngày 1 theo giờ tạo lịch, trợ lý La Cà theo luật giờ đi mới

Căn cứ: TASK-163 (CR-016), specs ghim `a1af3fa`. Q1, Q2 đã chốt ở §11 của phiếu. Rà phiếu: PASS.

## Đã làm
Tất cả sau cờ `PLANNER_DAY_SPREAD`, dùng chung với TASK-161, TASK-162, mặc định tắt. Tắt cờ thì giữ nguyên luật cũ và không đọc `plan_job` để tính bữa.
- `PlanOptionService.generationStartedAt`: từ lúc chọn phương án, tìm job thành công xong gần nhất trước đó và lấy `started_at`. Đọc một truy vấn cho cả lô.
- `ItineraryService`: ngày 1 đã lưu trùng ngày tạo thì bữa và tiền ăn tính từ giờ tạo, dùng `TripFrame` như lúc tạo phương án. Chọn trước ngày 1 thì không tra. Không tìm được thì theo giờ đi, giờ về như trước.
- Đọc lịch, xem trước chi phí và trợ lý La Cà lấy bữa từ cùng một chỗ.
- La Cà: bật cờ thì giờ đi chỉ chặn chuyến trong ngày. Giờ đã qua và giờ về vẫn chặn như cũ.
- `.env.example`: sửa ghi chú của cờ (file ngoài §12 của phiếu, theo việc còn lại của TASK-162).
- Không đổi endpoint, field, bảng, mã lỗi, prompt.

## Test
- Mới: 22 lượt test ở `ItinerarySelectionIT`, `ItineraryQueryIT`, `AssistantIT`, đủ TC-01 đến TC-16. Đợt đầu có 9 ca đỏ trước khi có code; các ca còn lại giữ hành vi phải không đổi nên xanh từ đầu.
- Sau rà soát thêm 3 ca. Thử ngược: bỏ điều kiện "xong trước lúc chọn" thì hai ca tạo lại và đọc theo lô đỏ.
- Không sửa test cũ nào; không test cũ nào đỏ.
- Toàn bộ test trên máy: 1.836 test, 0 lỗi, 0 bỏ qua (29/12/2026, 3 phút 23 giây).
- TC-01, 02, 04, 05 và TC-12, 13, 15, 16 dùng chuyến 3 ngày như phiếu. Các ca ở `ItineraryQueryIT` và TC-09 dùng chuyến 2 ngày, cùng luật với chuyến từ 2 ngày.

## Sửa sau rà soát
- TC-05 theo mốc 18:30 của phiếu không phân biệt được hai lần tạo, vì cả hai đều chỉ còn bữa tối. Giữ ca này, thêm ca tạo lại lúc 21:10.
- Thêm ca đọc theo lô hai lịch có lúc chọn khác nhau, và ca quán trưa ngoài khung vẫn trả về.
- Review: APPROVE.

## Cách hiểu ở chỗ phiếu chưa nói rõ
- Job khớp mà `started_at` trống thì coi như không tìm được, không lùi về job cũ hơn.
- `ItineraryService.mealSlots` nhận cờ từ trợ lý La Cà thay vì dùng cờ của chính nó, để test TC-21 của TASK-162 giữ nguyên. Hai cờ đọc cùng một cấu hình. Bỏ tham số này khi bỏ cờ.

## Còn lại
- Prompt trợ lý (`prompts/assistant.v1.md`, quy tắc 6) vẫn bảo không xếp trước `departureTime` của ngày đầu. Máy chủ đã nhận đề xuất như vậy khi bật cờ, nhưng mô hình thật có thể vẫn tránh. §6.3 của phiếu chưa nêu chỗ này. Cần phiếu riêng, chạy lại EVAL-05, xong trước khi bật cờ.
- Chưa bật cờ. Bật khi App hiện được các quãng ăn, nghỉ và prompt đã sửa.
