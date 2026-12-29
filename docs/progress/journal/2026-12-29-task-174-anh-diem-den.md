# 29/12/2026 — TASK-174: ảnh điểm đến trong danh mục

Căn cứ: TASK-174 (travel-backend issue 119), `trip-api.md` v0.5 (CASC-E-046), ADR-E11 mục 11.

## Đã làm
- `GET /trip/destinations` trả thêm `photos` (tối đa 4 ảnh ngang) và `coverPhoto` (bản 320×320 của ảnh đầu), kèm tác giả, giấy phép, trang gốc.
- V41: bảng `destination_photo`. URL ký không lưu, sinh lại mỗi lần trả.
- Lệnh nạp ảnh điểm đến. Phần kiểm dữ liệu, tải và xoá ở kho dùng chung với ảnh địa điểm (TASK-115).
- `data/destinations/photos.json`: 21 ảnh Wikimedia Commons cho 6 điểm đến, chờ Bình duyệt từng ảnh.

## Test
- Mới: `DestinationPhotoFileTest`, `DestinationPhotoLoadIT`, `DestinationPhotoCommandIT`, viết trước code. Không sửa test cũ nào.
- Toàn bộ test trên máy: 1.851 test, 0 lỗi (29/12/2026).

## Sửa sau rà soát
- Ảnh sai cỡ vừa tải chỉ được xoá ở kho sau khi đã duyệt hết tệp. Nếu một ảnh phía sau tải lỗi thì ảnh sai cỡ nằm lại ở kho. Nay xoá ngay khi phát hiện; thêm một ca vào `DestinationPhotoLoadIT`, đỏ trước khi sửa.

## Còn lại
- Bình duyệt 21 ảnh. Sang trả lời Q1, Q2 của phiếu và ADR-E11 mục 11.
- V41 phải merge trước V42 (TASK-176): Flyway không chạy file số nhỏ hơn khi số lớn hơn đã áp.
- Sau khi PR spec merge: ghim `specs/`. Sau khi lên staging: chạy lệnh nạp ảnh, báo ở issue 119.
- Rà soát: APPROVE.
