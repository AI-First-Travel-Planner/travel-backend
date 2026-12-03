# 2026-12-03 · TASK-019 · Báo phương án không phù hợp

- Spec: FRS TASK-019 (travel-spec `18d5176`, ghim ở commit `chore(specs)` đầu nhánh). Contract `itinerary-api.md` v0.4 §2.5 (CASC-E-011).
- Nhánh: `backend/feat/task-019-option-report`, cắt từ `main` `c3eda0b`.
- Ghi nhận: Bình chốt 03/12/2026 — tách tạo lại lịch trình sang TASK-023 (phụ thuộc API ghim/sửa tay hoạt động F-GD1-28, 29); giữ bản chụp phương án (bỏ FK `option_id → plan_option`); tạm áp CQ-IT-01 (1.000 ký tự) và CQ-TR-05 (xoá chuyến đi xoá báo cáo); đã có báo cáo ⇒ `200` kèm báo cáo cũ, báo lần đầu khi phương án đã bị bỏ ⇒ `410`. Không treo luật nào.
- Việc đã làm:
  - `V11__plan_option_report.sql`: bảng `plan_option_report`, FK `account` và `trip` `ON DELETE CASCADE`, `job_id`/`option_id` không FK, `option_snapshot jsonb`, `reason varchar(1000)`, `UNIQUE (account_id, option_id)`, index `created_at`, `trip_id`.
  - `OptionReportService`: thứ tự kiểm lý do → báo cáo có sẵn → job và quyền → trạng thái job, phương án còn hay không → ghi. Ghi bằng `INSERT … ON CONFLICT DO NOTHING` rồi đọc lại, không bắt lỗi unique (lỗi unique làm hỏng giao dịch đang giữ `Idempotency-Key`).
  - `PlanJobController` thêm `POST …/options/{optionId}/report` qua `IdempotentExecution.runEntity` (`201`/`200` theo kết quả). `PlanOptionService.toPlanOption` mở cho bản chụp dùng chung.
  - `ErrorCode`: `PLANNER_REPORT_INVALID`, `PLANNER_REPORT_REASON_TOO_LONG`; `ApiPaths.PLANNER_PLAN_JOB_OPTION_REPORT`.
- Rà giao dịch:
  - Chết giữa chừng: một giao dịch cho báo cáo và khoá idempotency; chết trước commit ⇒ không còn gì, gửi lại cùng key chạy như lần đầu.
  - Hai request chồng nhau: khác key ⇒ unique ở CSDL + `ON CONFLICT`, request sau chờ request trước commit rồi đọc lại dòng đã có ⇒ `200`; cùng key ⇒ lớp idempotency trả `409 COMMON_IDEMPOTENCY_IN_PROGRESS` hoặc phát lại.
  - Báo cùng lúc với chọn phương án: không khoá dòng chuyến đi; báo cáo hoặc ghi được với bản chụp đầy đủ, hoặc thấy phương án đã bỏ ⇒ `410`. Báo cáo không đổi trạng thái nào mà chọn phương án dựa vào.
  - Ghi lỗi: ngoại lệ trong giao dịch ⇒ rollback cả báo cáo lẫn khoá idempotency.
- Lệch phiếu: thêm index `ix_plan_option_report_trip (trip_id)` cho xoá chuyến đi dò theo FK (phiếu §5b chỉ nêu index `created_at`).
- Thứ tự TDD: `test(TASK-019)` đỏ trước (21 test lỗi vì chưa có bảng, endpoint), rồi `feat(TASK-019)`.
- Bằng chứng: `ReportPlanOptionIT` 12, `DeleteAccountIT`, `DeleteTripIT` xanh; `./gradlew build` xanh: 69 suite, 526 test, 0 lỗi, 0 bỏ qua.
- Còn lại: dòng `report` trong `registry.md` đổi sang `impl` ở PR travel-spec sau khi PR đồng bộ registry merge (tránh xung đột dòng kề nhau).
