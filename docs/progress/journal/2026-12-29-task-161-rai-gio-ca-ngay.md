# 29/12/2026 — TASK-161: rải lịch trình ra cả ngày

Căn cứ: TASK-161 (CR-016), specs ghim `278797a`. PR travel-spec 207 và 219 đã merge 29/12/2026. Bình chốt Q1–Q4 theo đề xuất, Sang xác nhận Q1 và Q4 (ghi ở §11 của phiếu). Rà phiếu: PASS.

## Đã làm
- `DayAnchors` (hàm thuần): các quãng phải chừa của một ngày gồm ăn sáng, trả phòng, ăn trưa, cà phê, nhận phòng, ăn tối. Bữa bị hoạt động giữ lại chiếm chỗ thì dời theo §6.1.
- `DaySpreader` (hàm thuần): xếp lại giờ trong ngày theo lưới 15 phút. Thử giữ thứ tự trước, thiếu chỗ thì bỏ dần cà phê, nhận và trả phòng, bữa sáng; vẫn không được mới đổi thứ tự. Hết cách thì giữ giờ cũ, không bỏ nơi nào.
- `PlanPipeline`: rải giờ sau bước thay địa điểm trùng. Ngày đã rải mà phương án không qua bộ kiểm thì giữ giờ cũ của ngày đó. Bước giảm chi phí không lấn bữa ăn đã chừa, không đặt nơi thay trước mốc buổi.
- Cờ `PLANNER_DAY_SPREAD`, mặc định tắt. TASK-162 dùng chung cờ này. Chỉ bật khi App hiện được các mốc ăn, nghỉ.
- Không đổi endpoint, field, bảng, mã lỗi; không thêm lần gọi AI. Nhật ký chạy thêm một dòng đếm số ngày, chỉ khi bật cờ.

## Test
- Mới: 44 ca ở `DayAnchorsTest`, `DaySpreaderTest`, `PlanPipelineSpreadTest`. Đợt đầu 38 ca, 32 ca đỏ trước khi có code. Đợt sau rà soát thêm 6 ca, 5 ca đỏ trước khi sửa.
- Không sửa giá trị mong đợi của test cũ nào.
- Thử ngược: bỏ điều kiện bữa ăn thì TC-19 đỏ; bỏ điều kiện mốc buổi thì cả hai ca TC-20 đỏ.
- Toàn bộ test trên máy: 1.776 test, 0 lỗi, 0 bỏ qua (29/12/2026, 7 phút 36 giây).

## Tính lại bằng code thật trên máy
Lịch 20 chuyến EVAL-01 đã lưu, đưa vào pipeline như đầu ra AI, đường đi ước lượng, không gọi Gemini hay Vietmap. 56 phương án, 176 ngày.

| | Cờ tắt | Cờ bật |
|---|---|---|
| Nơi cuối xong từ 15:00 trở về trước | 110 | 7 |
| Nơi cuối xong từ 17:00 trở về trước | 138 | 64 |
| Giờ xong ở giữa | 14:22 | 17:30 |
| Hai nơi liền nhau cách từ 2 giờ | 86 | 142 |
| Số nơi | 475 | 475 |
| Lượt hỏi tuyến | 382 | 396 |

- Khớp số ghi ở A2 của phiếu (110 còn 7).
- Tính lại sau khi sửa theo rà soát vẫn ra đúng các số trong bảng.
- Bật cờ: 160 ngày được rải, 1 ngày đổi thứ tự, 12 ngày giữ giờ cũ, 8 ngày thiếu giờ trưa, 7 ngày thiếu giờ tối.
- Số ngày có hai nơi cách nhau từ 2 giờ tăng, đúng như §1 của phiếu dự báo: giữa hai nơi là bữa ăn và quãng nghỉ App chưa hiện.

## Sửa sau rà soát
- Bữa trưa đứng sau quãng trả phòng, giữa hai nơi xa nhau, bị coi là không có chỗ, nên bước giảm chi phí có thể lấn vào. Nay kiểm bằng tổng thời gian trống giữa hai nơi, khớp với cách xếp.
- Chỗ cho bữa ăn giữa hai hoạt động giữ lại tính bằng tuyến thật, không bằng ước lượng.
- Ngày có hoạt động giữ lại: khi thử thứ tự khác không còn bỏ sót cách xen kẽ kế tiếp.
- Bật cờ thì bước thay địa điểm trùng cũng không đặt nơi thay trước mốc buổi (AC-T161-9). §6.4 của phiếu chỉ nêu bước giảm chi phí.
- Ngày chỉ có hoạt động giữ lại cũng được đếm khi thiếu bữa.
- Review: APPROVE.

## Cách hiểu ở chỗ phiếu chưa nói rõ
- Ngày cuối mà cũng là ngày đi liên tỉnh thì không chừa giờ trả phòng.
- Quán ăn, kể cả quán nhậu, tính là bữa ăn; chỉ quán cà phê không tính.
- Nguồn tuyến lỗi thì dùng 15 phút giữa hai nơi, kể cả ngày đổi thứ tự.
- Lúc xếp, thời gian chờ trước một mốc không tính là thời gian đi, giống bản tính thử của phiếu. Cách này chặt hơn cần thiết ở vài ngày có hai nơi rất xa nhau.

## Còn lại
- Hai hoạt động ghim chồng giờ và xong cùng một phút: bữa ngay sau đó có thể bị coi là không có chỗ, nên bước giảm chi phí không bảo vệ. Rất hiếm, để phiếu sau.
- Sau khi merge: chưa bật cờ. Khi App hiện được các mốc thì bật trên staging, chạy EVAL-01 rồi so với bảng ở §1 của phiếu. Nếu TASK-162 merge gần đó thì đo một lần.
