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