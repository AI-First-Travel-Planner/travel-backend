# 29/12/2026 — TASK-160: tối đa một phương án vượt ngân sách

Căn cứ: TASK-160, Bình chốt hướng và Q1 (a) 29/12/2026. PR travel-spec 202 đã merge 29/12/2026 (`aeefd29`). Sang đồng ý năm luật, Bình báo lại 29/12/2026. PR travel-backend 157 (TASK-159) đã merge 29/12/2026, nhánh này đã đưa lên main sau đó.

## Đã làm
- `BudgetLimit` (hàm thuần): hạn chi của "Khám phá nhiều" là 120% ngân sách, hai nhịp kia 100%.
- `DiningChoices`: thêm hai cách xét giá quán trưa, tối: vừa mức trần trước, và rẻ nhất trước. Mặc định vẫn như TASK-159. Quán chưa có giá luôn sau quán có giá.
- `TicketReducer` (hàm thuần): thay điểm có vé đắt nhất trước bằng điểm có giá không quá một nửa. Dùng lại cách thay tại chỗ của `DuplicateSwapper`, nên `DuplicateSwapper.java` đổi vài hàm từ `private` sang dùng trong package, không đổi cách chạy.
- `PlanPipeline`: phương án quá hạn chi thì đổi quán, rồi thay từng điểm có vé; dừng ngay khi vừa. Bản mới chỉ được giữ khi tổng giảm mà không thêm bữa thiếu giá. Hết cách thì vẫn trả phương án.
- Nhật ký chạy thêm `budgetSwappedPlaces`, `mealPriceOrder`. Không đổi field, bảng, mã lỗi; không thêm lần gọi AI.

## Test
- Mới: 3 ca `BudgetLimitTest`, 7 ca `TicketReducerTest`, 3 ca `DiningChoicesTest`, 7 ca `PlanPipelineBudgetTest`. 16 ca đỏ trước khi có code.
- Build đủ: 1.724 test, 0 lỗi, 0 bỏ qua.
- Một test cũ phải sửa: `PlanPipelineDiningTest.task159_tc10_tc11_lowBudget_prefersMealWithinCap`: đòi lịch ở ngân sách 900.000 giống lịch ở 9.000.000. Nay điểm …01 (vé 120.000) được thay bằng …05 (vé 40.000) vì vượt ngân sách. Bình cho sửa 29/12/2026 (chọn "Sửa test, cập nhật #202, rồi mở PR"): chỉ đổi phần kiểm địa điểm; phần kiểm quán, hạng, nhịp giữ nguyên.

## Tính lại bằng code thật trên máy
Lịch 20 chuyến EVAL-01 đã lưu, đưa vào pipeline như đầu ra AI, giờ đi đường ước lượng, không gọi Gemini hay Vietmap. Pipeline dựng 58 phương án; 2 chuyến chỉ ra 2 nhịp, cả trước và sau.

| Ngân sách so với chuyến gốc | Vượt, có TASK-159 | Vượt, có TASK-160 | Quá hạn chi | Chuyến có từ 2 phương án vượt | Điểm thay | Lượt hỏi tuyến |
|---|---|---|---|---|---|---|
| Đúng ngân sách gốc | 2 | 0 | 0 | 1 → 0 | 0 | 388 → 388 |
| 75% | 5 | 2 | 0 | 2 → 0 | 2 | 388 → 446 |
| 50% | 18 | 7 | 2 | 5 → 0 | 13 | 388 → 505 |
| 35% | 44 | 16 | 7 | 15 → 4 | 57 | 388 → 695 |

- Không cặp phương án nào dùng chung quá nửa địa điểm, trước và sau. Hoạt động khớp sở thích không giảm: 258 trong 512 trước; 258, 259, 262, 273 sau.
- Lượt hỏi tuyến tăng nhiều hơn số ước tính trong phiếu: 58, 117, 307 lượt cho 20 chuyến, vì nhiều điểm bị thử rồi loại.

## EVAL-01 trước khi merge TASK-159
Đủ 20 chuyến trên staging ngày 29/12/2026, commit `6b07bdf`: đạt. Bảng số ở `evals/README.md`. Đây là mốc "trước" để so khi TASK-159 và TASK-160 lên staging: 8/60 phương án vượt ngân sách, 4/60 cặp dùng chung quá nửa địa điểm.

EV01-17 phải chạy lại: lượt đầu Vietmap trả `ERROR_UNKNOWN` ở yêu cầu đầu tiên, `JobRoutes` bỏ mọi chặng sau đó. Cần phiếu BUG riêng, không gộp vào phiếu này.

## Còn lại
- Sau khi merge: tạo lại EV01-08 và chuyến Vũng Tàu 3 triệu.
