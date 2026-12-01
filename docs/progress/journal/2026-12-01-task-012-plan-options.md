# 2026-12-01 · TASK-012 · Danh sách phương án chờ chọn và nối ngược module trip

- Spec: FRS đầy đủ TASK-012 + `itinerary-api.md` v0.3 (CASC-E-010) ở travel-spec PR #28 (`backend/spec/task-012`, `4bc0e73`), **chưa merge** lúc bắt đầu code. Bình yêu cầu code ngay ("rồi bây giờ code thôi", 01/12/2026); submodule `specs/` ghim lại sau khi PR #28 merge.
- Nhánh code: `backend/feat/plan-options`, cắt từ `main` (`79e50d5`).
- Quyết định Bình chốt 01/12/2026: ngày liên tỉnh có chặng `intercity` với phương tiện `unknown` (`transportMode = null`) — CASC-E-010 cần App ACK trước khi merge PR #28.
- Thêm ngoài §12: không.
- Việc đã làm:
  - `trip`: `TripPlanningPort` + `PlanningSummary` (domain); `TripService.update` gọi `cancelActive` trong giao dịch sửa khi đổi `startDate`/`endDate`/`destinationIds` (kể cả thứ tự)/`budgetVnd`/`travelerCount` — giá trị trùng thì không huỷ; `planningOf`/`planningOfAll` (một truy vấn cho cả trang); `TripController` gắn `planning` vào `GET`, `PATCH`, danh sách (`POST` tạo mới luôn `null`).
  - `planner`: `TripPlanningAdapter` (job mới nhất `queued`/`running` hoặc `succeeded` còn phương án; huỷ ⇒ `cancelled` + `trip_changed` + `finished_at`, xoá phương án); `PlanOptionService` + `GET /planner/plan-jobs/{jobId}/options` (`limit` 1–3, `offset` 0–2, `422` ngoài khoảng); `cancelled` ⇒ `410`, `succeeded` không còn phương án ⇒ `410`, còn lại chưa `succeeded` ⇒ `409`.
  - `PlanOptionSnapshotFactory`: ngày liên tỉnh có một chặng `intercity`, `transportMode = null`, thời lượng/khoảng cách/chi phí `unknown`, `routeStatus = unavailable`.
  - `ErrorCode` thêm `PLANNER_JOB_NOT_COMPLETED` (409), `PLANNER_OPTIONS_DISCARDED` (410); `ApiPaths.PLANNER_PLAN_JOB_OPTIONS`. Không migration.
- Bằng chứng DoD: `./gradlew clean build` xanh trên `dacac0e` — 50 suite, 374 test, 0 lỗi, 0 bỏ qua (Docker 29.9.3, Testcontainers PostGIS); test riêng TASK-012: `ListPlanOptionsIT` 5, `TripPlanningIT` 7, `PlanOptionSnapshotFactoryTest` 2 (thêm 1).
- `registry.md` (travel-spec, cùng nhánh PR #28): `GET …/options` `scaffold → mock`. Chưa review.
