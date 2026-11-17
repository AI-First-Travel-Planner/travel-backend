# 2026-11-13 · TASK-010 · Ước tính chi phí và xếp hạng theo ngân sách

- **Chain:** CH-008-plan-generation (3/5)
- **Nguồn:** TASK-010 phiếu khung; `itinerary-api.md` v0.1 §3.2, §3.8 lấy từ bản spec đã cung cấp.
- **Trạng thái:** Implementation đề xuất, chưa xác nhận FRS PASS / PR review.
- **Phạm vi:** chỉ các class Java thuần trong `costing/domain` và `planner/domain`, test và journal; không API, database, migration, AI, Docker, build.gradle.

## Quy tắc đã thực hiện
- Lưu trú: giá top choice × (calendarDays − 1) × ceil(travelers/2).
- Ăn uống: giá top choice × travelers × 3 × calendarDays.
- Vé: từng vé/người (nhiều vé; cho phép một số đã biết, một số thiếu).
- Transport: từng chặng theo giá/xe × số xe; KHÔNG tính chặng liên tỉnh CQ-IT-04 (TASK-011 kết nối đầu vào).
- Parking: mặc định `not_applicable` khi không áp dụng; khi có dùng khoản riêng.
- Contingency: ceil(10% số đã biết / 1000) × 1000.
- Thiếu giá: `unknown` hoặc `partial`, giữ `null` phần hoàn toàn không biết, `notIncluded`, `isIncomplete`; giá 0 hợp lệ khi được xác nhận là miễn phí.
- Thiếu số người: mặc định 1 và gắn cờ assumed.
- Rank: trong ngân sách trước; cao nhất trước nếu không vượt; vượt ít trước nếu vượt; bằng tiền thì ít khoản thiếu trước, sau đó thứ tự sinh.
- Nguồn giá và calculatedAt được giữ theo contract.

## Bằng chứng hiện tại
- Java 21 `javac`: biên dịch thành công 3 class production và 2 file test với API JUnit tối giản dùng để kiểm tra cú pháp.
- 10/10 phương thức test đã chạy PASS bằng harness assertions nội bộ để tự kiểm tra; **không phải** JUnit Gradle của repository.
- JUnit 5 / Gradle trong repo gốc: **chưa chạy tại máy người dùng**.
- JaCoCo ≥85%: **chưa đo**.
- Reviewer: **chưa duyệt**.

## Lưu ý tích hợp và review
- `CostEstimate.notIncluded` là mảng mã nhóm theo contract. Tầng domain dùng `Category`, `Status` enum; serialization API và DTO sẽ được kiểm tra khi TASK-011 tích hợp.
- Không có budget: giữ budgetVnd `null`, overBudget=0, isOverBudget=false vì chưa thể kết luận vượt; cần đối chiếu quy tắc về budget nullable trong FRS đầy đủ.
- Chưa xác minh đầy đủ giao diện với code TASK-011, contract serialization; REVIEW cần kiểm tra trước merge.
- Khuyến nghị commit từng file riêng; cập nhật nhật ký sau khi kiểm thử thực tế.
