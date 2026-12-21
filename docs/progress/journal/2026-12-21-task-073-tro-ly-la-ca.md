# 2026-12-21 · TASK-073 · Trợ lý La Cà

## Quyết định
- Ghi nhận: Bình chốt 21/12/2026: làm phần sửa lịch bằng một câu, hỏi chung và lưu cuộc trò chuyện (CR-011). Gửi ảnh để hỏi và ghi nhớ sở thích chưa làm.
- La Cà không tự sửa lịch. Đề xuất mang nguyên `days` cho `PUT …/itinerary/activities`; App gọi khi người dùng bấm Đồng ý.
- AI chỉ trả thao tác (đổi giờ, dời ngày, đổi nơi, thêm, bỏ). `ChangeDraft` áp lên lịch hiện tại, sai một thao tác ⇒ bỏ cả đề xuất, không sửa hộ.
- Tra địa điểm bằng SQL và từ khoá (`PlaceRetrieval`), không vector: dữ liệu vài trăm nơi.
- 30 lượt mỗi ngày mỗi người (`ASSISTANT_DAILY_LIMIT`); trả lời hỏng hoặc không làm được ⇒ hoàn lượt trong cùng giao dịch ghi kết quả.

## Làm
- Module `assistant`, bảng `V37__assistant.sql`, 7 endpoint, thread pool riêng.
- Tách `GeminiClient` khỏi `GeminiPlannerModel` để dùng chung; hành vi của planner giữ nguyên.
- Trang chính sách quyền riêng tư: thêm loại dữ liệu trò chuyện và phần gửi Gemini.

## Kết quả
- Thử Gemini thật trên máy (CSDL chép riêng, đã xoá): mỗi câu 1–2 giây, khoảng 5.000 token vào.
- Lỗi chỉ lộ khi gọi thật, đã sửa và có test:
  - `maxItems: 30` ở mảng `changes` làm Gemini trả `400` "too many states" ⇒ bỏ trần, trần token đã chặn độ dài.
  - Mô hình chép tên địa điểm thay mã ngắn, nên mọi gợi ý bị bỏ ⇒ đổi tên trường thành `placeId`, `activityId`, thêm mô tả, và nhận tên khi khớp đúng một nơi đã gửi.
- Review trước PR ra 8 lỗi, đã sửa và có test: điểm đến ở câu trước che mất điểm đến của câu này; "Sài Gòn", "HCM" không nhận ra; "an toàn" bị hiểu là "ăn", "chưa" là "chùa"; giờ `9:00` bị coi là thiếu; câu nối tiếp không biết nơi đã gợi ý, thay đổi đã đề xuất; giá thiếu đơn vị; đề xuất trước giờ đi, sau giờ về; hàng đợi đầy thì ghi thất bại cần kết nối CSDL thứ hai ngay trong `afterCommit`.
- Lần thử thật cuối: 27 lượt gọi Gemini, không lượt nào lỗi. `gradlew test` toàn bộ 1343 test xanh.
- Chưa đo: chất lượng trả lời trên bộ câu hỏi lớn; trần token mỗi ngày khi nhiều người dùng.
