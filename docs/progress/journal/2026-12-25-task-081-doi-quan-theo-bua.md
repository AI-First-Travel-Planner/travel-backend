# 2026-12-25 · TASK-081 · Đổi quán theo bữa: sửa tay và La Cà

## Quyết định
- Theo phiếu TASK-081 (travel-spec, contract itinerary-api v0.13 §2.8, assistant-api v0.2). Bỏ hẳn `diningPlaceIds` ở `PUT …/activities` (422 `COMMON_VALIDATION_FAILED` tại `days[i].diningPlaceIds`).
- Cách hiểu đã chọn ở chỗ phiếu chưa nói rõ:
  - Sửa tay nhận mọi quán ăn uống (`dining`) đúng điểm đến của ngày ở bất kỳ bữa nào; chỉ La Cà chặn quán cà phê vào bữa trưa/tối và quán ăn vào chỗ cà phê (phân biệt bằng món/tên như TASK-080).
  - Sửa tay không kiểm giờ mở cửa theo bữa (§6: vẫn lưu); La Cà gặp quán đóng cửa trong khung bữa ⇒ `no_alternative`.
  - La Cà không bỏ quán ăn trưa/tối (chỉ bỏ quán cà phê); muốn bỏ bữa thì sửa tay.
  - Bữa của một thao tác La Cà lấy theo thứ tự: bữa người dùng nêu trong câu (một bữa) → bữa AI trả → bữa duy nhất của ngày (`MealSlots`) → `meal_unclear`.
  - Đổi hoạt động thành quán ăn: quán cà phê ⇒ chỗ cà phê; quán ăn ⇒ bữa có khung (11–14, 17–21) trùng giờ hoạt động nhiều hơn; không trùng ⇒ hỏi bữa.
  - Trước khi gọi AI: câu nhờ đổi quán, không nêu bữa, không gọi tên quán đang chọn, và ngày đang hỏi có cả trưa lẫn tối ⇒ `meal_unclear`, hoàn lượt, không gọi AI.
  - Bữa không có trong `MealSlots` của ngày (ví dụ về trước 17:00 mà đổi quán tối) không bị từ chối; tiền tính theo `MealSlots` như TASK-080.
  - Dữ liệu gửi AI: mỗi ngày `lunch`, `dinner`, `cafes` (có mã `q…` riêng để AI nêu quán cà phê bị thay, bị bỏ); prompt `assistant.v1` sửa tại chỗ.

## Làm
- `ActivitiesUpdateRequest.Day.meals`; `ItineraryChoiceWriter.withMeals`: bữa không gửi giữ nguyên; hai danh sách rỗng xoá bữa; giới hạn trưa/tối 1+1, cà phê 2+1; trùng quán trong ngày, sai loại, sai điểm đến ⇒ `ITINERARY_PLACE_NOT_ALLOWED`.
- `ChangeDraft`: `SET_DINING` theo bữa, `REMOVE_DINING` cho cà phê; quán mới thành đang chọn, quán cũ thành dự phòng; hai thao tác cùng bữa ⇒ bỏ cả đề xuất.
- `RelevantDays.meals`: nhận "trưa", "ăn/bữa/quán tối", "tối nay", "cà phê/cafe"; không lấy "tối" trần (trùng "tôi" khi bỏ dấu).
- Đề xuất đã lưu còn `diningPlaceIds` ⇒ `isExpired = true`.

## Test cũ đổi kỳ vọng
- Ghi nhận: Bình chốt 25/12/2026 ("đồng ý"): cho sửa expected của test cũ chỉ khi phiếu TASK-081 hoặc contract itinerary-api v0.13 / assistant-api v0.2 quy định hành vi mới; đổi vì lý do khác thì dừng hỏi. Treo hard rule #3 cho đúng phạm vi này (`00-authority` §A).
- Danh sách từng test cũ → mới: trong PR backend.
