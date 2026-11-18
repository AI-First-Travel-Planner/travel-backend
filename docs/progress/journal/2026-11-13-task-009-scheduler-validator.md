# TASK-009 · Bộ xếp giờ và bộ kiểm hợp lệ tất định

**Ngày bắt đầu:** 2026-11-16  
**Trạng thái:** IN PROGRESS

**Spec:** TASK-009 FRS đang hoàn thiện, chưa có bằng chứng `/task-review PASS`.

**Nhánh code:** `backend/feat/plan-scheduler-validator`, dự kiến cắt từ `main`.

## 1. Phạm vi

Triển khai bộ xếp giờ và bộ kiểm tra hợp lệ bằng Java thuần trong `planner/domain`.

Không gọi AI, Places API, database hoặc routing API. Không tạo migration.

TASK-009 thuộc chain `CH-008-plan-generation` (2/5). Dữ liệu Place từ TASK-008 sẽ được chuyển đổi sang kiểu đầu vào của TASK-009 tại TASK-011.

## 2. Giải pháp kỹ thuật đề xuất

- Thiếu thời gian di chuyển: sử dụng buffer lập lịch đề xuất 30 phút, giữ trạng thái chặng `unknown`.
- Ngày liên tỉnh: nhận `isIntercityTravelDay` từ đầu vào, không tự suy đoán.
- `startTime = endTime`: coi là không hợp lệ.
- Thiếu thời lượng tham quan: không xếp giờ, đưa vào `unscheduledSuggestions` với lý do `visit_duration_unknown`.
- Thiếu giờ mở cửa: cho phép xếp kèm cảnh báo `opening_hours_unknown`.
- Mã vi phạm chưa có trong contract: giữ ở tầng domain, không tự bổ sung vào API.

**Trạng thái quyết định:** Đề xuất kỹ thuật, đang chờ review; chưa phải quy tắc đã được phê duyệt.

## 3. Các file triển khai

- `SchedulablePlace.java` — dữ liệu địa điểm đầu vào.
- `DaySelection.java` — lựa chọn địa điểm theo ngày.
- `ScheduledPlan.java` — kết quả xếp lịch.
- `PlanScheduler.java` — thuật toán xếp giờ.
- `PlanValidator.java` — kiểm tra ràng buộc.
- `PlanSchedulerTest.java` — kiểm thử bộ xếp giờ.
- `PlanValidatorTest.java` — kiểm thử bộ kiểm.

## 4. Kiểm thử

- Java compilation: cần xác minh trên branch hiện tại.
- Gradle test: chưa có kết quả xác minh.
- Gradle build: chưa có kết quả xác minh.
- Line coverage ≥85%: chưa đo.
- CI: chưa chạy PR.

## 5. Vấn đề còn lại

- Hoàn thiện phân bổ ngày cho chuyến nhiều điểm đến.
- Kiểm tra hỗ trợ giờ mở cửa qua đêm.
- Hoàn thiện validation ngày đầu/ngày cuối.
- Đồng bộ các mã vi phạm với API contract.
- Hoàn thiện FRS và review checklist A–N.

## 6. Review và hoàn thành

**Reviewer:** Chưa có kết quả.

**Verdict:** Chưa được duyệt.

**PR:** Chưa ghi nhận.

**Next steps:** Hoàn thiện FRS, kiểm thử implementation, xử lý các vấn đề còn thiếu và tạo PR theo workflow của nhóm.

## Bản nháp cập nhật 2026-11-18 — chưa FRS PASS
- Căn cứ: PRD-GD1 AC-F14.9 cho phép ngày có khung giờ còn lại dưới 2 giờ do giờ đi/giờ về được miễn hoạt động có giờ; PRD backend AC-BE-24.4 và TASK-009 FR-T009-4 chưa ghi ngoại lệ này. Đã áp dụng nguồn PRD giai đoạn theo thứ tự ưu tiên SpecFlow, không sửa hồ sơ spec.
- `PlanValidator.validate` nhận thời gian đi/về để tính cửa sổ đầu/cuối trong khung 08:00–21:00. Ngày trống chỉ được miễn khi cửa sổ tính ra từ biên đi/về là >=0 và <120 phút. Không đổi OQ-BE-03, OQ-BE-06, CQ-IT-02 hay quy tắc giờ qua đêm.
- Unit tests TASK-009: `PlanSchedulerTest` 8/8 PASS; `PlanValidatorTest` 14/14 PASS. Bao gồm dưới 2 giờ do departure và return, đúng 2 giờ không được miễn, ngày trống bình thường invalid, sai số ngày và thiếu destination.
- Full suite `./gradlew test --no-daemon`: 243 tests, 125 failed do Testcontainers không tìm được Docker environment (xem `build/test-results/test/TEST-com.aitravelplanner.TravelBackendApplicationTests.xml`, nguyên nhân `Could not find a valid Docker environment`). Không sửa production code để né lỗi môi trường.
- Coverage JaCoCo chưa đo; reviewer chưa review; FRS chưa PASS. Commit này chỉ ghi nhận bản nháp, không xác nhận hoàn thành task.
- Trạng thái: **DRAFT IMPLEMENTATION — FRS NOT YET APPROVED**.
