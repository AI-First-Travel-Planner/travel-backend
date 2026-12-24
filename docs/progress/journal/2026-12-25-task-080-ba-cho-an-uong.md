# 2026-12-25 · TASK-080 · Ba chỗ ăn uống: trưa, tối, cà phê

## Quyết định
- Theo phiếu TASK-080 (travel-spec #110, ghim specs bc47c9d). Bình chốt 25/12/2026 Q1: lịch, phương án cũ tính tiền ăn theo công thức mới ngay khi deploy, không giữ cách tính "giá một quán × 3 bữa". Sang đồng ý BRULE-ATP-28, 46 mới và ACK CASC-E-034 ngày 25/12/2026.
- Cách hiểu đã chọn ở chỗ phiếu chưa nói rõ:
  - "Khoảng nghỉ trưa" để đo quán trưa = khoảng trống giữa hai hoạt động trùng 11:00–14:00 nhiều nhất (đủ 60 phút thì lấy khoảng đầu tiên), cùng cách đếm với giờ trưa của TASK-042.
  - Ngày không có bữa trưa lẫn bữa tối (ví dụ về trước 11:00) thì không tính bữa sáng, vì không có quán nào để ước tính giá.
  - Ngày có bữa mà điểm đến không có quán ăn ⇒ bữa đó thiếu giá (`partial`/`unknown`), như trước.
  - Dữ liệu cũ có quán ăn thứ ba ⇒ thành dự phòng trưa; thứ tư (nếu có) thành dự phòng tối.
  - Cà phê có dòng khi ngày còn khung giờ; chỉ xếp cuối khi biết chắc nghỉ cả ngày.
- `PUT …/activities` còn nhận `diningPlaceIds` tới TASK-081: lưu như dòng cũ (bỏ `meal`, `isSelected`), lúc đọc suy ra bữa theo thứ tự.

## Làm
- `MealSlots` (costing): bữa nào có trong ngày theo giờ đi, giờ về; dùng chung cho chọn quán và tính tiền.
- `DiningChoices`: mỗi ngày trưa 2, tối 2, cà phê 3 (đang chọn 1, 1, 2); xếp từng chỗ theo §6; thứ tự chọn trưa → tối → dự phòng; không lặp quán trong ngày.
- `CostCalculator.DayDining`: tiền ăn = số người × (trưa + tối + sáng); sáng = giá thấp hơn của hai quán; bữa thiếu giá ⇒ `partial`.
- `PlanCostInputs.dining(...)`: một hàm cho phương án, lịch trình, xem trước của La Cà.
- `DiningRows`: suy ra `meal`, `isSelected` cho dòng cũ; dùng ở `GET …/itinerary` và `GET …/options`.
- `GapFiller`: giữ 60 phút ăn tối trong 17:00–21:00 như bữa trưa.

## Test cũ đổi kỳ vọng
- Ghi nhận: Bình chốt 25/12/2026: cho sửa expected của test cũ chỉ khi số mới đúng theo công thức TASK-080 §6; đổi vì lý do khác thì dừng hỏi. Treo hard rule #3 cho đúng phạm vi này (`00-authority` §A).
- Danh sách từng test, số cũ → mới: trong PR backend.
