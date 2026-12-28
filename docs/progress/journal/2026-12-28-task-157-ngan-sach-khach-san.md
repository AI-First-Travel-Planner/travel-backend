# 28/12/2026 — TASK-157: chọn nơi ở vừa ngân sách trước

Căn cứ: TASK-157 §11 Q1, Q3, Q4 — Sang duyệt theo đề xuất, Bình báo lại 28/12/2026.

## Đã làm
- `LodgingBudget` (hàm thuần): ở mỗi điểm đến, nơi có giá và vừa ngân sách đứng trước theo thứ tự TASK-141; rồi nơi vượt, rẻ trước; rồi nơi chưa có giá. Xét theo thứ tự đi, điểm đến sau tạm dùng nơi rẻ nhất có giá.
- Kiểm "vừa" bằng chính `CostCalculator` (gồm 10% dự phòng), không viết công thức thứ hai.
- `PlanPipeline` chọn nơi ở riêng cho từng phương án, sau khi lịch của phương án đã xong. `rank`, `pace`, hoạt động không đổi.
- `StayChoices.of` giữ nguyên kết quả; bỏ `Result.withDining` vì không còn nơi nào gọi.
- Không đổi contract, bảng, mã lỗi. Không thêm lần gọi AI hay bản đồ.

## Test
- Mới: `LodgingBudgetTest` (TC-01 → 07 và 4 ca biên), `PlanPipelineLodgingTest` (TC-08, 09). TC-08 đỏ trước khi có code; `LodgingBudgetTest` không biên dịch được vì chưa có lớp.
- Không test cũ nào phải đổi expected, kể cả `PlanPipelineDiningTest.tc10_tc11_…`.
- `PlanJobTripRaceIT.jobCommitsFirst_…` đỏ một lần khi chạy nhóm planner: job xong trước khi PATCH kịp huỷ. Chạy lại 3 lần đều xanh. Test phụ thuộc thời điểm, không liên quan phiếu này.

## Tính lại trên máy (14 chuyến EVAL-01, 42 phương án, chỉ thay nơi ở, chưa chạy thật)

| Dữ liệu | Vượt ngân sách, chưa có code | Có code |
|---|---|---|
| Staging hiện nay | 14 | 14 |
| Thêm giá đợt 12 (PR 153) | 11 | 3 |

## Còn lại
- Chỉ merge sau khi EVAL-01 nhóm 2 (EV01-15 → 20) chạy xong.
- Sau khi merge và nạp giá: chạy lại EV01-08, 09, 10, 12, 13.
