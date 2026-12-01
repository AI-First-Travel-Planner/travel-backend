# 2026-12-01 · TASK-009 · Bộ xếp giờ và bộ kiểm hợp lệ tất định

- Spec: `travel-spec` main `205b221` — phiếu khung TASK-009 (13/11, chưa có FRS đầy đủ) · PRD backend FR-BE-23, FR-BE-24 và `itinerary-api.md` §3.2 → §3.6 theo bản PRD-GD1 v2.2 ở travel-spec PR #25 (`cascade/backend/casc-e-009-itinerary-api-v0-2`, chưa merge).
- Nhánh code: `backend/feat/plan-scheduling`, cắt từ `main` (`9ef56bc`).
- Ghi nhận (00-authority §E), Bình chốt 01/12/2026:
  1. "tiếp tục đi" với đề xuất: viết lại TASK-009, TASK-010 trên nhánh mới từ `main`, dùng lại phần logic đã đúng của nhánh `backend/feat/plan-scheduler-validator` (chưa merge), không cherry-pick.
  2. Làm TASK-009 và TASK-010 trong cùng một lượt (treo hard rule #4 theo §C); mỗi task một nhánh, một chuỗi commit, một file journal riêng.
  3. ⏳ quyết-định-tạm OQ-BE-06 (chủ quyết: Sang): ngày di chuyển liên tỉnh **suy ra từ chặng `intercity`** của ngày — chặng có điểm đi khác điểm tới và điểm tới là điểm đến của ngày. Không có cờ tự khai trong dữ liệu đầu vào. Đường còn lại: chỉ miễn khi chặng chiếm quá một ngưỡng thời gian (cần Sang chốt ngưỡng). Đổi sang đường đó chỉ sửa `ScheduledPlan.Day.isIntercityTravelDay()`.
- Hard rule #1: phiếu TASK-009 mới là phiếu khung. AC dùng để code (EARS, giữ nguyên giá trị PRD):
  - WHEN không có giờ đi/giờ về THE SYSTEM SHALL chỉ xếp hoạt động trong 08:00–21:00; có giờ đi ⇒ ngày 1 bắt đầu từ max(08:00, giờ đi); có giờ về ⇒ ngày cuối kết thúc ở min(21:00, giờ về).
  - WHEN ngày đi là hôm nay và không có giờ đi THE SYSTEM SHALL bắt đầu ngày 1 từ giờ tạo làm tròn lên mốc 30 phút (10:07 ⇒ 10:30); tạo sau 20:00 (20:15) ⇒ ngày 1 không có hoạt động có giờ, địa điểm của ngày 1 vào `unscheduledSuggestions` `no_time_slot` kèm `date`.
  - WHEN địa điểm thiếu thời lượng THE SYSTEM SHALL đưa vào `unscheduledSuggestions` `visit_duration_unknown`, `date = null`, không gán thời lượng mặc định.
  - WHEN xếp THE SYSTEM SHALL chỉ đặt hoạt động trong giờ mở cửa đã biết, bỏ qua ngày đóng cửa, cách hoạt động trước bằng thời gian chặng đã biết hoặc khoảng đệm (tham số, OQ-BE-03).
  - WHEN chuyến có nhiều điểm đến THE SYSTEM SHALL chia ngày theo thứ tự điểm đến, mỗi điểm đến ≥1 ngày, tổng = số ngày lịch.
  - WHEN phương án sai số ngày, chồng giờ, ngoài giờ mở cửa/ngày đóng cửa, ngoài khung giờ ngày, thiếu thời lượng, hoặc có ngày không có hoạt động có giờ (trừ ngày liên tỉnh, ngày 1 tạo sau 20:00, ngày có khung giờ dưới 2 giờ do giờ đi/giờ về) THE SYSTEM SHALL trả `isValid = false`; `opening_hours_unknown` chỉ là cảnh báo.
- Sửa so với nhánh cũ:
  - Có chia ngày cho chuyến nhiều điểm đến (`PlanScheduler.splitDays`) và bộ kiểm kiểm mỗi điểm đến ≥1 ngày, đúng thứ tự (`destination_split_invalid`).
  - `no_time_slot` chỉ dùng cho ngày 1 tạo sau 20:00, đúng `itinerary-api.md` §3.5; `visit_duration_unknown` có `date = null`. Địa điểm không xếp được vì lý do khác (đóng cửa, không còn chỗ) nằm ở `ScheduledPlan.dropped`, chỉ dùng nội bộ cho bước sửa ở TASK-011, không ra API.
  - Ngày liên tỉnh suy ra từ chặng, không tin cờ tự khai (mục 3 ở trên).
  - Kiểu enum cho lý do, loại vi phạm, cảnh báo (rule 04 enum-first); id hoạt động lấy từ `Supplier<UUID>` truyền vào (TASK-011 truyền `UuidV7::next`) thay cho UUID v3 băm.
- Thêm ngoài danh sách §12 của phiếu: `TripFrame.java` (khung chuyến đi: ngày đi, số ngày, điểm đến, giờ đi/về, giờ tạo) — dùng chung cho bộ xếp giờ và bộ kiểm để hai bên tính khung giờ ngày giống nhau.
- Loại vi phạm nội bộ ngoài hai loại của contract (`time_overlap`, `outside_opening_hours`): `day_count_mismatch`, `day_date_mismatch`, `destination_split_invalid`, `outside_day_window`, `visit_duration_unknown`, `invalid_time_range`, `empty_day`. Phương án thay thế (FR-BE-25) chỉ được dùng hai loại của contract.
- Câu hỏi còn mở: tạo hôm nay lúc 19:10 (không có giờ đi) ⇒ khung 19:30–21:00 dưới 2 giờ nhưng không do giờ đi/giờ về nên không được miễn ngày rỗng theo câu chữ AC-BE-24.4 — cần Sang xác nhận có miễn không.
- Bằng chứng DoD: `./gradlew clean build` xanh — 35 suite, 274 test, 0 lỗi (Docker + Testcontainers PostGIS); test riêng TASK-009: `PlanSchedulerTest` 20, `PlanValidatorTest` 31.
- Chưa có: review, `registry.md` không đổi (task không có endpoint).
