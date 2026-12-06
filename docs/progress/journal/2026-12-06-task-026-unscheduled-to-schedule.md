# 2026-12-06 · TASK-026 · Đưa gợi ý chưa xếp giờ vào lịch (CH-025 2/3)

- Spec: FRS TASK-026 (travel-spec `7a6b99a`, PR travel-spec #41), đã ghim ở nhánh TASK-025. Contract `itinerary-api.md` v0.4 §2.8, §3.5 — không đổi.
- Nhánh: `backend/feat/task-026-unscheduled-to-schedule`, cắt từ `backend/feat/task-025-manual-edit` (`f4b9446`, PR #42 chưa merge). Bình đồng ý 06/12/2026 làm song song với TASK-027 (giao người làm khác, dựng trên cùng nhánh TASK-025); khi #42 merge thì rebase lên `main` trước khi mở PR.
- Việc đã làm:
  - `ItineraryEditService`: tập địa điểm được phép = dữ liệu điểm đến hiện tại của chuyến đi ∪ `place.id` của "gợi ý chưa xếp giờ". Lưu thành công ⇒ bỏ khỏi `unscheduledSuggestions` mọi phần tử có địa điểm vừa đưa vào lịch, giữ thứ tự phần còn lại; cùng giao dịch với lần lưu.
  - `ActivityEdits.Plan` thêm `introducedPlaceIds` (địa điểm của hoạt động mới và hoạt động đổi địa điểm).
  - `ItineraryEntity.replaceUnscheduledSuggestions`.
  - `ItineraryTestSupport.insertOption` nhận thêm danh sách gợi ý; `suggestion(...)` dựng một gợi ý.
- Thứ tự: `test(TASK-026)` `285bb18` (đỏ: chưa biên dịch được vì chưa có `introducedPlaceIds`) → `feat(TASK-026)`.
- Review (`/code-review` medium), xử lý:
  - Gợi ý có địa điểm không đọc được qua điểm đến của ngày hay của chuyến đi (vd đã gỡ khỏi dữ liệu, OQ-BE-12) trước đây được nhận rồi dựng response lỗi `500`. Giờ chỉ nhận gợi ý đọc được; còn lại ⇒ `422 ITINERARY_PLACE_NOT_ALLOWED`. Thêm IT `suggestionPlaceUnreadable_placeNotAllowed` (sau commit `test(`, nằm trong `feat(`).
  - `unscheduled_suggestions` không phải mảng ⇒ báo lỗi dữ liệu thay vì ghi đè thành `[]`.
- Rà giao dịch: lỗi `409`/`422` ⇒ danh sách gợi ý không đổi (TC-5); ghi lịch trình và gợi ý chung một giao dịch dưới khoá chuyến đi.
- Bằng chứng: `./gradlew build` xanh: 73 suite, 603 test, 0 lỗi, 0 bỏ qua.
