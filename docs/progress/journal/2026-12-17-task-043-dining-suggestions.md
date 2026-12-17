# 2026-12-17 · TASK-043 gợi ý ăn uống theo phương án

## Quyết định

- Ghi nhận: Bình chốt "code task 043 đi" (17/12/2026) khi PR spec travel-spec #79 chưa merge → code theo phiếu ở nhánh PR #79 (commit 93bfaa4), treo hard rule #1 (spec chưa ở main) theo `00-authority` §A. Phiếu chưa chạy `/task-review`.
- Q1–Q6 theo §11 phiếu, Bình chốt 17/12/2026; Q1, Q6 chờ Sang xác nhận ở PR spec.

## Việc đã làm

- `DiningChoices` (hàm thuần): 2 quán ăn rồi 1 quán cà phê; trong nhóm: quán phù hợp chưa gợi ý → khớp sở thích → đánh giá → không phải chuỗi → gần địa điểm trong ngày → `id`; quán biết chắc không mở 60 phút liền trong 11:00–14:00 hay 17:00–21:00 xếp cuối. Nhận cà phê, quán chuỗi theo tên (bỏ dấu, viết thường).
- `StayChoices`: phần ăn uống gọi `DiningChoices` (chưa có lịch ⇒ không xét giờ, khoảng cách); thêm `Result.withDining`.
- `PlanPipeline`: ăn uống tính lại cho từng phương án hợp lệ sau khi lấp khoảng trống; chi phí ăn uống theo quán ăn đầu tiên (`DiningChoices.costChoice`), không có quán ăn ⇒ thiếu.
- `PlanOptionSnapshotFactory`: `isUsedForCost` ở quán ăn đầu tiên. `ItineraryService`: lịch trình đã chọn tính tiền ăn theo lựa chọn mang `isUsedForCost = true` (bản lưu cũ có cờ ở hạng 1 nên không đổi).
- EVAL-04: hàm chuyển dữ liệu nạp đủ toạ độ, giờ mở cửa; thêm 2 case trên 6 điểm đến.
- Sau commit `test(TASK-043)`: sửa dữ liệu dựng của `PlanPipelineDiningTest` (quán thiếu giờ mở cửa, thời lượng dùng đối tượng `unknown` như dữ liệu thật thay vì `null`). Không đổi giá trị mong đợi.

## Rà giao dịch

- Không thêm ghi CSDL, không thêm job nền: hàm thuần chạy trong pipeline; đọc lịch trình chỉ đổi cách chọn quán tính tiền.

## Bằng chứng

- `./gradlew test`: 998 test, 0 lỗi, 0 bỏ qua. Không test cũ nào đỏ.
- Chưa đo lại bảng §1 trên EVAL-01: đo ở lượt EVAL-01 kế tiếp sau deploy.
- Còn lại theo phiếu: ghi chú `isUsedForCost` ở `itinerary-api.md` §3.7, PRD-GD1 AC-F23.4 (PR spec riêng); ghim `specs/` sau khi PR #79 merge.

## Số đo sau deploy (EVAL-01 `20261217-1808-lan1`, so với `20261213-1810-lan1`)

Đo trên đầu ra thật, ngày có hoạt động của mọi phương án; quy tắc nhận cà phê, quán chuỗi, giờ ăn như §6 phiếu.

| Chỉ số | Trước | Sau | Mô phỏng ở phiếu |
|---|---|---|---|
| Hạng 1 là quán cà phê | 95/185 (51%) | 0/180 | 0 |
| Ngày có từ 2 quán cà phê | 59/185 (32%) | 0/180 | 0 |
| Lượt gợi ý quán đóng cửa giờ ăn | 6 | 0 | 0 |
| Khoảng cách hạng 1, trung vị | 1,61 km | 0,42 km | 0,46 km |
| Hạng 1 xa hơn 3 km | 32/185 | 4/180 | 8/185 |
| Lượt gợi ý quán chuỗi | 51/555 | 0/540 | 0 |
| `isUsedForCost` không ở hạng 1 | 0 | 0 | — |
| Ngày lịch có gợi ý khác nhau giữa các phương án | 0/62 | 45/62 | — |

Script đo: `_ghi-chu/staging/do-an-uong-tiep.cjs` (máy Bình, không trong repo).
