# 29/12/2026 — TASK-162: khung ngày 07:00–22:00

Căn cứ: TASK-162 (CR-016), specs ghim `a1af3fa`. PR travel-spec 219 đã merge 29/12/2026. Q1–Q5 đã chốt ở §11 của phiếu; App ACK CASC-E-043. Rà phiếu: PASS.

## Đã làm
Tất cả sau cờ `PLANNER_DAY_SPREAD`, dùng chung với TASK-161, mặc định tắt. Tắt cờ thì giữ nguyên luật cũ.
- Khung ngày 07:00–22:00. Giờ đi chỉ cắt chuyến trong ngày; chuyến từ 2 ngày thì ngày 1 trải trọn. Giờ về vẫn cắt ngày cuối.
- Ngày 1 là hôm nay thì bắt đầu từ giờ tạo, làm tròn lên 30 phút. Tạo sau 21:00 thì ngày 1 không có hoạt động có giờ.
- Giờ tham quan vẫn là 08:00–21:00: bộ xếp giờ, bước lấp chỗ trống, bước thay nơi, trần số nơi và khung gửi AI chỉ dùng phần này.
- Chỉ bước rải giờ được để một nơi xong trong 21:00–22:00, khi nơi đó hợp buổi tối, biết còn mở và phương án không phải Thong thả. Bộ kiểm áp cùng luật này.
- Bữa ăn, tiền ăn của phương án, của lịch đã lưu và trong trợ lý La Cà tính theo khung mới. Lịch đã lưu có ngày 1 là hôm nay thì tạm tính theo giờ đi, giờ về (Q4 c), sửa ở TASK-163.
- Không đổi endpoint, field, bảng, mã lỗi. `ItineraryReorder` giữ mốc 21:00.

## Ghi nhận
- Bật cờ thì bước thay địa điểm trùng giữ mốc buổi 12:00 và 17:00: Sang đồng ý (Bình báo lại 29/12). Mã của TASK-161 giữ nguyên.

## Test
- Đủ TC-01 đến TC-21 của phiếu, thêm lượt EVAL-02 có bật cờ. Trước khi có code: 241 test liên quan, 22 ca đỏ vì thiếu hành vi mới (chạy với chữ ký hàm tạm để biên dịch được).
- Không sửa giá trị mong đợi hay đầu vào của test cũ nào; không test cũ nào đỏ.
- Toàn bộ test trên máy: 1.814 test, 0 lỗi, 0 bỏ qua (29/12/2026, 4 phút 13 giây). Sau lượt này chỉ sửa chú thích và thụt lề, đã biên dịch lại.

## Rà soát
- Sửa: ngắt dòng và thụt lề ở ba chỗ, không đổi hành vi.
- Review: APPROVE.

## Cách hiểu ở chỗ phiếu chưa nói rõ
- Ngày có chặng liên tỉnh: chặng tính từ 08:00 như bộ xếp giờ và trần số nơi, dù khung ngày mở từ 07:00.
- Bật cờ, đi hôm nay, tạo trong khoảng 20:31 đến 21:00: ngày 1 không còn giờ tham quan, nên nơi đã chọn cho ngày đó bị bỏ và không hiện ở phần gợi ý chưa xếp giờ. Phiếu chỉ hứa phần gợi ý khi tạo sau 21:00. Trần số nơi của ngày này là 0 nên thường không có nơi nào để bỏ.

## Còn lại
- Chưa bật cờ. Chỉ bật cho người dùng khi App đã hiện các mốc ăn, nghỉ **và** TASK-163 đã xong; bật sớm thì lịch đã lưu có ngày 1 là hôm nay tính cả tiền bữa đã qua. Ghi chú ở `.env.example` mới nhắc điều kiện thứ nhất; file này ngoài §12 của phiếu nên chưa sửa.
- Bật cờ trên staging rồi chạy lại EVAL-01, so với bảng ở §1 của TASK-161, báo riêng từng nhịp, kèm số phương án vượt ngân sách.
- Khi bỏ hẳn cờ, các test đang giữ luật cũ phải sửa theo phiếu.
