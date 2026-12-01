# 2026-12-01 · TASK-016 · Chọn phương án làm lịch trình và xem lịch trình

- Spec: FRS TASK-016 + `data-model.md` §4.3 thêm `itinerary.source_option_id` ở travel-spec nhánh `backend/spec/task-016` (`87a8cef`), **chưa merge** lúc code; submodule `specs/` ghim lại sau khi PR spec merge (như TASK-012).
- Nhánh code: `backend/feat/itinerary-selection`, cắt từ `main` (`af283c2`, sau PR #26).
- Quyết định trong phiếu (§11), chờ người duyệt khi xem PR:
  - Thêm cột `itinerary.source_option_id` so với data-model — cần để "chọn lại cùng phương án" trả `200` sau khi `plan_option` đã bị xoá (contract §2.6 Idempotency).
  - Job không có / không thuộc chuyến đi ⇒ `404 PLANNER_OPTION_NOT_FOUND` (contract §2.6 không có `PLANNER_JOB_NOT_FOUND`); job `failed` ⇒ `409`.
  - Cảnh báo và chi phí tính khi đọc, không lưu; địa điểm của hoạt động không còn trong dữ liệu ⇒ `500` (chờ OQ-BE-12).
- Thêm ngoài §12: `itinerary/application/ItineraryView.java`, `itinerary/domain/LegScope.java` (sau review), `ItineraryTestSupport.java` (test).
- Việc đã làm:
  - `itinerary` (module mới): V8 bốn bảng; `ItineraryService.select` trong một giao dịch cùng `Idempotency-Key` (`IdempotentExecution.runEntity`, status theo kết quả 201/200): khoá dòng chuyến đi → đã chọn đúng phương án ⇒ `200` → `PlanOptionService.takeForSelection` kiểm job/phương án và xoá mọi phương án của job → ghi/thay lịch trình (`version` + 1, giữ id hoạt động/chặng) → `TripService.clearItineraryMismatch` (không tăng `trip.version`). `get` khoá chia sẻ dòng chuyến đi, ghép địa điểm hiện tại, `ActivityWarnings` (chồng giờ, ngoài giờ mở cửa, giờ chưa biết), chi phí theo số người/ngân sách hiện tại.
  - `trip`: `TripItineraryPort` (itinerary implement) ⇒ `hasItinerary` thật ở chi tiết, `PATCH`, danh sách (theo lô); `PATCH` đọc chuyến đi `FOR UPDATE` và bật cờ lệch theo `hasItinerary` thật.
  - `costing`: `PlanCostInputs` — pipeline và lịch trình dựng đầu vào chi phí cùng một chỗ.
  - `ErrorCode` thêm `PLANNER_OPTION_NOT_FOUND`, `ITINERARY_NOT_FOUND`; `ApiPaths.ITINERARY_*`.
- Ba câu hỏi giao dịch (TASK-016 §6) và test:
  1. Chết giữa chừng ⇒ một giao dịch, rollback cả: `ItinerarySelectionIT.writeFailure_rollsBack_optionsKept_retrySameKeySucceeds` (trigger lỗi khi chèn hoạt động ⇒ `500`, phương án còn nguyên, gửi lại cùng key ⇒ `201`).
  2. Hai request chồng nhau ⇒ khoá dòng chuyến đi: `concurrentSelectionsOfDifferentOptions_exactlyOneWins` (đúng một `201`, một `410`, một dòng `itinerary`); `PATCH` sau khi chọn bật cờ lệch (`newJobAfterItinerary_select_...`, `ItineraryQueryIT.datesChanged_...`).
  3. Ghi lỗi ⇒ như câu 1; bản ghi idempotency bị xoá (5xx) nên gửi lại được.
- Review (`/code-review high`): 1 lỗi quan trọng đã sửa — `GET` có thể đọc lẫn hai lần chọn (đọc nhiều câu không khoá) ⇒ thêm `TripService.lockForRead` (`FOR SHARE`). 3 góp ý nhỏ: so sánh chuỗi phạm vi chặng ⇒ đã đổi sang enum `LegScope`; địa điểm bị gỡ ⇒ `500` giữ theo phiếu (OQ-BE-12); `placesById` đọc cả danh mục điểm đến — chấp nhận với dữ liệu mock, xem lại khi có nguồn thật (ADR-E04).
- Ngoài phạm vi, để task sau: `kind = regenerate` khi tạo job lúc đã có lịch trình (TASK-018); sửa tay, đánh dấu cố định (FR-BE-38, 39, 41).
- Bằng chứng DoD: `./gradlew clean build` xanh trên `7e291f5` (sau sửa review) — 57 suite, 402 test, 0 lỗi, 0 bỏ qua (Testcontainers PostGIS); test riêng TASK-016: `ItinerarySelectionIT` 9, `ItineraryQueryIT` 5, `ActivityWarningsTest` 6, `PlanCostInputsTest` 2.
- `registry.md` (travel-spec, nhánh `backend/spec/task-016`, `d915306`): POST selection, GET itinerary `scaffold → mock`.
