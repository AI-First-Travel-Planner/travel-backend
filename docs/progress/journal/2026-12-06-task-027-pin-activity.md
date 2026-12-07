# 2026-12-06 · TASK-027 · Đánh dấu hoạt động cố định (CH-025 3/3)

- Spec: FRS TASK-027 (travel-spec `7a6b99a`, PR travel-spec #41), đã ghim ở TASK-025. Contract `itinerary-api.md` v0.4 §2.9, §4.1 — không đổi.
- Nhánh: `backend/feat/task-027-pin-activity`, dựng trên `backend/feat/task-025-manual-edit` (`f4b9446`) để chạy song song với TASK-026; sau khi #42 merge đã rebase lên `main` `0d38729`.
- Việc đã làm:
  - `PATCH /api/app/v1/itinerary/trips/{tripId}/itinerary/activities/{activityId}`: `ItineraryController` → `ItineraryPinService`, một giao dịch: `lockForPlanning` → `ITINERARY_NOT_FOUND` → hoạt động không thuộc lịch trình (kể cả không phải UUID) ⇒ `ITINERARY_ACTIVITY_NOT_FOUND` → lệch `version` ⇒ `409` + `details.currentVersion` → đặt `isPinned`, `version` + 1.
  - `PinRequest`: đọc kiểu JSON gốc, giá trị thiếu hoặc sai kiểu (`"1"`, `1.0`, `"true"`, `1`, số vượt `int`) ⇒ `422 COMMON_VALIDATION_FAILED`, không tự ép kiểu.
  - Response dựng bằng `ItineraryService.view` như `GET …/itinerary`.
- Giả định theo phiếu: A-T027-1 `Content-Type: application/json`; A-T027-2 kiểm `activityId` trước `version`.
- Test `ItineraryPinIT` (TC-1 → TC-8). Hai assertion so nguyên `data` của PATCH với `GET` (TC-1, TC-8) lệch `costEstimate.calculatedAt` vì chi phí tính lại mỗi lần đọc. Phiếu chỉ đòi `GET` phản ánh `version` và cờ ghim. Ghi nhận: Bình chốt 06/12/2026 ("ok") sửa hai assertion thành so `data` bỏ `costEstimate.calculatedAt`, không đổi giá trị kỳ vọng nào của phiếu (TC-1, TC-8 giữ nguyên). Nới hard rule #3 thuộc `00-authority` §A, chỉ Sang chốt được ⇒ nêu ở mục "Cần anh/chị nhìn" của PR để Sang xác nhận khi duyệt. Sửa thẳng trong commit `test(` vì nhánh chưa push.
- Thứ tự: `test(TASK-027)` (đỏ: `404` vì chưa có PATCH) → `feat(TASK-027)`.
- Rà giao dịch: chết giữa chừng ⇒ một giao dịch, rollback; chồng request ⇒ khoá dòng chuyến đi + `version` (TC-4 lần hai cùng `version` ⇒ `409`); ghi lỗi ⇒ `422`/`404`/`409` không ghi gì (TC-4, 5, 6 kiểm lịch trình không đổi).
- Bằng chứng: `./gradlew build` xanh sau rebase: 73 suite, 612 test, 0 lỗi, 0 bỏ qua.
