# 2026-12-01 · TASK-010 · Ước tính chi phí và xếp hạng phương án theo ngân sách

- Spec: `travel-spec` main `205b221` — phiếu khung TASK-010 (13/11, chưa có FRS đầy đủ) · PRD backend FR-BE-30 → 32 và `itinerary-api.md` §3.8 theo bản PRD-GD1 v2.2 ở travel-spec PR #25 (`cascade/backend/casc-e-009-itinerary-api-v0-2`, chưa merge): lưu trú theo số đêm từng điểm đến, ăn uống cộng theo từng ngày.
- Nhánh code: `backend/feat/plan-costing-ranking`, cắt từ `main` (`9ef56bc`) — không phụ thuộc code TASK-009 nên không xếp chồng.
- Ghi nhận (00-authority §E), Bình chốt 01/12/2026: viết lại trên nhánh mới từ `main`, dùng lại phần logic đã đúng của nhánh `backend/feat/cost-calculator-ranker` (chưa merge); làm cùng lượt với TASK-009 (treo hard rule #4 theo §C), journal riêng — xem `2026-12-01-task-009-plan-scheduling.md`.
- ⏳ quyết-định-tạm OQ-BE-08 (chủ quyết: Sang): phương án dùng xe máy hoặc ô tô cá nhân ⇒ nhóm `parking` `status = unknown`, `amountVnd = null`, nằm trong `notIncluded` — chưa có nguồn giá gửi xe. Đường còn lại: có nguồn giá (từ dữ liệu địa điểm) thì cộng như khoản thường.
- Hard rule #1: phiếu TASK-010 mới là phiếu khung. AC dùng để code (EARS, giữ nguyên giá trị PRD và contract):
  - WHEN tính lưu trú THE SYSTEM SHALL lấy Σ theo điểm đến (giá phòng lựa chọn 1 × số đêm × ⌈người ÷ 2⌉), số đêm = số ngày chia cho điểm đến, điểm đến cuối trừ 1; chuyến 1 ngày ⇒ `not_applicable`.
  - WHEN tính ăn uống THE SYSTEM SHALL lấy Σ theo ngày (giá lựa chọn 1 của ngày × người × 3 bữa); vé = giá × người; nội thành = tổng chặng theo xe; dự phòng = 10% tổng đã biết làm tròn lên bội 1.000 (5.671.500 ⇒ 568.000).
  - WHEN một khoản thiếu giá THE SYSTEM SHALL không thay bằng 0: nhóm `partial` (còn phần đã biết) hoặc `unknown` (`amountVnd = null`), nhóm vào `notIncluded`, `isIncomplete = true`.
  - WHEN `travelerCount = null` THE SYSTEM SHALL tính với 1 người, `isTravelerCountAssumed = true`.
  - WHEN `totalVnd > budgetVnd` THE SYSTEM SHALL đặt `isOverBudget = true`, `overBudgetVnd = totalVnd − budgetVnd`; còn lại `0`.
  - WHEN xếp hạng ≤3 phương án THE SYSTEM SHALL xếp không vượt trước vượt; không vượt ⇒ tổng cao trước; vượt ⇒ vượt ít trước; bằng nhau ⇒ ít `notIncluded` trước, rồi thứ tự sinh.
- Khác nhánh cũ: `parking` khi dùng xe cá nhân là `unknown` (nhánh cũ ra `known` 0 khi không có giá gửi xe); kiểu enum có `value()` snake_case giống `Place`; `calculatedAt` nhận vào như tham số thay cho `Clock`.
- Ngoài phạm vi: chi phí chặng liên tỉnh (CQ-IT-04) — chưa cộng vào `transport`.
- Bằng chứng DoD: `./gradlew clean build` xanh — 33 suite, 246 test, 0 lỗi (Docker + Testcontainers PostGIS); test riêng TASK-010: `CostCalculatorTest` 15, `PlanRankerTest` 8.
- Chưa có: review, `registry.md` không đổi (task không có endpoint).
