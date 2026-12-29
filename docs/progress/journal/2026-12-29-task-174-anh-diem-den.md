# 29/12/2026 — TASK-174: ảnh điểm đến trong danh mục

Căn cứ: TASK-174 (travel-backend issue 119), `trip-api.md` v0.5 (CASC-E-046), ADR-E11 mục 11.

## Đã làm
- `GET /trip/destinations` trả thêm `photos` (tối đa 4 ảnh ngang) và `coverPhoto` (bản 320×320 của ảnh đầu), kèm tác giả, giấy phép, trang gốc.
- V41: bảng `destination_photo`. URL ký không lưu, sinh lại mỗi lần trả.
- Lệnh nạp ảnh điểm đến. Phần kiểm dữ liệu, tải và xoá ở kho dùng chung với ảnh địa điểm (TASK-115).
- `data/destinations/photos.json`: 21 ảnh Wikimedia Commons cho 6 điểm đến. Bình duyệt cả 21 ảnh lúc 23:13 ngày 29/12/2026.
- Bình nạp lên staging lúc 23:28: 21/21 ảnh (`docs/progress/DEPLOYS.md`).

## Test
- Mới: `DestinationPhotoFileTest`, `DestinationPhotoLoadIT`, `DestinationPhotoCommandIT`, viết trước code. Không sửa test cũ nào.
- Toàn bộ test trên máy ở commit 750d3ed: 1.851 test, 0 lỗi (29/12/2026). Sau lần sửa cuối chạy lại các test ảnh điểm đến và ảnh địa điểm: 42 test, 0 lỗi. Trước khi mở PR chạy lại toàn bộ ở commit 8bc019b: 1.854 test, 0 lỗi.

## Sửa sau rà soát
- Ảnh sai cỡ vừa tải chỉ được xoá ở kho sau khi đã duyệt hết tệp. Nếu một ảnh phía sau tải lỗi thì ảnh sai cỡ nằm lại ở kho. Nay xoá ngay khi phát hiện; thêm một ca vào `DestinationPhotoLoadIT`, đỏ trước khi sửa.
- Kho lỗi lúc xoá ảnh sai cỡ thì trước đây chỉ ghi log. Nay lệnh in mã ảnh cần xoá tay; có ca đỏ trước khi sửa.
- Thêm hai ca khoá hành vi có sẵn: ảnh dùng ở hai điểm đến bỏ ở một nơi thì vẫn còn ở kho; ghi CSDL lỗi thì ảnh cũ còn nguyên.

## Còn lại
- Sang đã đồng ý ADR-E11 mục 11, Q1, Q2 (Bình báo lại 29/12/2026).
- V41 phải merge trước V42 (TASK-176): Flyway không chạy file số nhỏ hơn khi số lớn hơn đã áp.
- Specs ghim `1d85845` (PR travel-spec 227 đã merge 29/12/2026). Còn trả lời ở issue 119 và chờ App ACK CASC-E-046.
- Review: APPROVE tại commit 0720a43. Các góp ý đã sửa sau đó như mục trên.
- Chưa gọi `GET /trip/destinations` ở staging bằng tài khoản, chưa chạy Postman, chưa xem ảnh trên App.
