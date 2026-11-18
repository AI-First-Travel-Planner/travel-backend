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

## Bản nháp cập nhật 2026-11-18 — chưa FRS PASS
- Nguồn căn cứ: PRD-GD1 AC-F24.7 và BRD BRULE-ATP-46 quy định giá ăn rank 1 theo ngày (dùng cho 3 bữa) và giá phòng rank 1 theo từng điểm đến; WORKFLOW ưu tiên PRD giai đoạn hơn PRD hệ thống/TASK khi nội dung lệch.
- `CostCalculator.Input` nhận danh sách giá ăn rank 1 theo từng ngày và danh sách `LodgingStay` (giá phòng rank 1 + số đêm destination do upstream cung cấp). Calculator cộng từng ngày/từng stay, không tự chia ngày dư; tổng số đêm đầu vào phải bằng `calendarDays - 1` theo BRULE-ATP-46.
- Test được bổ sung cho giá ăn khác nhau theo ngày, partial/unknown giá ăn, giá/số đêm khác nhau theo destination, partial/unknown giá phòng, và tính nhất quán tổng số đêm.
- Còn chờ quyết định: OQ-BE-07 chưa được đóng trong PRD backend dù quy tắc cấp cao đã rõ; cần đồng bộ hồ sơ trước FRS PASS. Chưa xác định semantics khi không có DiningOption rank 1 trong ngày; input hiện biểu diễn giá của lựa chọn rank 1 (có thể thiếu giá), không ánh xạ ngày vắng lựa chọn. OQ-BE-08 về nguồn phí gửi xe vẫn giữ nguyên.
- Kiểm thử targeted Gradle: `CostCalculatorTest` 13/13 PASS, `PlanRankerTest` 4/4 PASS (`./gradlew test --tests com.aitravelplanner.costing.domain.CostCalculatorTest --tests com.aitravelplanner.planner.domain.PlanRankerTest --no-daemon`).
- Full suite `./gradlew test --no-daemon`: 238 tests, 125 failed. Các lỗi khởi tạo Spring context đều bắt nguồn từ Testcontainers không tìm được Docker environment (`Could not find a valid Docker environment`, xem `build/test-results/test/TEST-com.aitravelplanner.TravelBackendApplicationTests.xml:57-84`); chưa có căn cứ coi full suite/CI PASS. JaCoCo coverage và reviewer chưa được xác nhận.
- Trạng thái: **DRAFT IMPLEMENTATION — FRS NOT YET APPROVED**. Commit này chỉ ghi nhận bản nháp, không xác nhận hoàn thành task.
