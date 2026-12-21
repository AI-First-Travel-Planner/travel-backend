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

## Sửa sau review PR spec #109
- Ghi nhận: Bình chốt 21/12/2026: đổi quán ăn, khách sạn để TASK sau; vẫn lưu cuộc trò chuyện trên máy chủ; chưa có dự báo thời tiết, La Cà nói rõ là không có.
- Phiếu tách thành TASK-073 → 077. Code và commit giữ nhãn TASK-073.
- Thao tác đưa quán ăn, chỗ ở vào lịch ⇒ `not_supported`, chặn ở `ChangeDraft` chứ không chỉ ở prompt: tiền ăn đã tính theo `diningOptions`, xếp thêm thành hoạt động là cộng hai lần.
- Đề xuất có `expiresAt`, `isExpired`; App đọc lại trước khi áp dụng vì `PUT …/activities` không kiểm giờ đã qua.
- Hoàn tác một lần xoá: gửi hoạt động cũ không kèm `id` (ID cũ ⇒ `422`); có test cả trường hợp thiết bị khác đã sửa (`409`).
- Trần 60 lần gọi AI mỗi ngày mỗi người (`ASSISTANT_DAILY_CALL_LIMIT`), không hoàn.
- Chỉ gửi Gemini những ngày được nêu trong câu; che email và số điện thoại.
- Test hàng đợi đầy đỏ trên CI vì lấp hàng đợi trước khi thread nhận việc ⇒ chờ thread nhận hết việc.
- Đổi kỳ vọng test cũ theo quyết định trên: thêm chỗ ở từ `no_valid_schedule` thành `not_supported`; ca đổi nơi dùng điểm tham quan thay quán ăn; câu mock "Đổi quán ăn ngày 1" thành "Đổi điểm đầu ngày 1".
- Thử Gemini thật (CSDL chép riêng, đã xoá): câu đổi quán, đổi khách sạn 4/4 lần `not_supported`; "Ngày 2 bắt đầu muộn hơn" 8/8 lần ra đề xuất sau khi sửa prompt chỉ lùi hoạt động đầu (trước đó lùi cả ngày nên có lúc quá giờ về).

## Sửa sau review lần 2 của PR spec #109
- `PUT …/activities` nhận `validUntil`, kiểm sau khi giữ khoá lịch trình ⇒ `409 ITINERARY_PROPOSAL_EXPIRED`. Đọc đề xuất lúc còn hạn rồi lưu lúc hết hạn không còn lọt. Sửa tay không gửi field này.
- Không gửi cả lịch cho Gemini khi không rõ ngày: `RelevantDays` nhận ngày theo số, khoảng, ngày tháng, "ngày mai", tên nơi, câu trước đó. Vẫn không rõ ⇒ `day_unclear`, hoàn lượt.
- Lịch dày: lùi một hoạt động làm chồng hoạt động sau thì `ChangeDraft` lùi tiếp hoạt động sau, giữ khoảng trống cũ tối đa 30 phút, gặp hoạt động cố định thì từ chối. Trước đó để mô hình tự tính, Gemini thật sai 4/4 lần. Vì vậy ca chồng giờ trong `ChangeDraftTest` đổi sang dời sớm lên.
- Gemini thật nói lịch đang trống khi ngày không được gửi ⇒ hỏi về lịch mà không rõ ngày thì hỏi lại, không gọi AI.


## Đổi phạm vi sang "B rút gọn"
- Ghi nhận: Bình chốt 21/12/2026: cuộc trò chuyện chỉ giữ tạm trong phiên; trong chuyến đổi được quán, khách sạn và xem trước chi phí; Trang chủ hỏi nơi đi và thời tiết. Bỏ TASK-076, 077; thêm TASK-078, 079.
- Còn 3 endpoint. Cuộc trò chuyện hết phiên sau 2 giờ không có câu mới và bị xoá hẳn. Sửa thẳng `V37__assistant.sql` vì chưa vào `main`.
- Đổi quán, chỗ ở đi cùng `PUT …/activities` (`diningPlaceIds`, `lodgingOptions`), không thêm endpoint hay migration; hoàn tác là gửi lại danh sách cũ.
- Tiền xem trước dùng chung phép tính với lịch trình (`ItineraryService.previewCost`). Nơi bị đổi chưa có giá thì không nêu chênh lệch. Nhờ rẻ hơn mà không chắc rẻ hơn thì không đề xuất.
- Kỳ vọng test đổi theo quyết định: "Đổi quán ăn ngày 1" từ `not_supported` thành có đề xuất.
- Thời tiết: chưa nối. Nguồn đề xuất là Open-Meteo (ADR-E13, chờ Sang duyệt).
- Gemini thật (CSDL chép riêng, đã xoá), chuyến Đà Nẵng + Hội An 4 ngày: lần đầu câu đổi khách sạn hay bị trả `UNSUPPORTED` vì prompt còn dòng cũ; sửa prompt xong thì đổi quán, đổi khách sạn, đổi cả hai trong một câu đều 4/4 lần ra đề xuất. Không rõ ngày hoặc điểm đến ⇒ hỏi lại ngay, không gọi AI.
- Dữ liệu giá còn thiếu (24/117 quán, 13/54 chỗ ở có giá), nên nhờ "rẻ hơn" thường nhận câu chưa tìm được nơi hợp hơn.
