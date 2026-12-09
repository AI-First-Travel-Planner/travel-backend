# 2026-12-10 · TASK-038 · Cờ chi phí chưa gồm chặng liên tỉnh

## Quyết định

- Ghi nhận: Bình chốt CQ-IT-04 ngày 09/12/2026 → giữ tiền chặng liên tỉnh `unknown`. `CostEstimate` thêm `excludesIntercityTransport`; cờ bật thì `isIncomplete = true`. Áp cho cả phương án lẫn lịch trình, tính lúc đọc, không migration. Không đổi `totalVnd`, `overBudgetVnd`, `isOverBudget`, `notIncluded`; không dùng `notIncluded: ["transport"]`, không thêm enum. Đi theo phiếu TASK-038, không treo luật nào ở bước này.
- Ghi nhận: Bình chốt ngày 10/12/2026 chọn đường "(a) Sửa test, luôn trả field" → thêm `excludesIntercityTransport` vào danh sách field kỳ vọng của `ItineraryQueryIT` (test cũ đếm đúng các field của `costEstimate`), không đổi giá trị nào khác. Luật bị treo: hard rule #3 theo `00-authority` §A (Type B do người quyết nói ra). Sang xác nhận ở PR.

## Việc đã làm

- `CostEstimate`:
  - Thêm field `excludesIntercityTransport`. Cờ bật mà `isIncomplete = false` thì bị từ chối.
  - Thêm constructor cũ 11 tham số, cờ mặc định `false`, để `CostCalculator` và `PlanRanker` không phải đổi.
  - Thêm `excludingIntercityTransport()`.
- `PlanOptionService.toPlanOption`: tính cờ từ chặng `intercity` có `cost.amountVnd = null` trong bản chụp và chèn field ngay sau `isIncomplete`. Bản chụp đã lưu không bị ghi lại.
- `ItineraryService`: tính cờ từ `itinerary_leg` có scope `intercity` và `cost_vnd = null`. `ItineraryResponse.Cost` thêm field.
- `PlanOptionSnapshotFactory`: thêm hằng `INTERCITY_SCOPE`. Bản chụp không có cờ.

## Ghi chú test

- Test mới:
  - `CostEstimateTest`: TC-01, TC-02.
  - `ListPlanOptionsIT`: TC-04, và TC-03 cùng TC-05 trong một ca, dùng bản chụp đã lưu chèn thêm chặng liên tỉnh.
  - `ItineraryQueryIT`: TC-06, TC-07.
- `ItineraryQueryIT` TC-08: chỉ thêm tên field vào danh sách kỳ vọng, theo chốt của Bình.
- Toàn bộ 814 test xanh.
