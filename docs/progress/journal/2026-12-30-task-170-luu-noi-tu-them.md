# 30/12/2026 — TASK-170: lưu và đọc nơi người dùng tự thêm

Căn cứ: TASK-170 (CR-019), `place-api.md` v0.7 §3.1, §3.8, `itinerary-api.md` v0.20 §3.14; specs ghim `699e101`.

## Đã làm
- V44: bảng `itinerary_custom_place`, mất theo chuyến. Tên, địa chỉ, toạ độ chỉ nằm ở bảng này.
- Mọi `Place` có `origin`: `catalog`, `user_manual`, `user_pinned`.
- Lịch, bản đồ, tối ưu ngày, xem trước chi phí, tính lại chặng đọc được nơi tự thêm, theo `trip_id` của chính chuyến. Đọc nhiều lịch một lần chỉ thêm một truy vấn.
- `destinationId` theo ngày đang nằm; `PUT` và chọn phương án mới lưu lại điểm đến gần nhất trong cùng giao dịch.
- Không cảnh báo thiếu giờ mở cửa cho nơi tự thêm, chi phí báo chưa đủ.
- Chặng có nơi tự thêm không đọc, không ghi `route_cache`. Nơi không có toạ độ thì chặng chưa xác định.
- `Place.toString` và `ItineraryCustomPlaceEntity.toString` không in tên, địa chỉ, toạ độ.

## Test
- Viết test trước: lượt đầu 20 test, 14 đỏ khi chưa có code. Thêm test đơn vị trước khi viết code.
- `PlaceSearchIT.PLACE_KEYS` thêm `origin`, từ 19 thành 20 khoá, không bỏ khoá nào. Bình chốt 30/12/2026. Không sửa giá trị mong đợi của test cũ nào khác.
- Test liên quan: 471 test, 2 lỗi, đều do phép so trong test mới. Đã sửa: đếm truy vấn theo cả tên bảng, so chi phí bỏ qua `calculatedAt`.
- Sau lần sửa cuối, 27 test không cần Docker đạt.
- Toàn bộ test trên máy ảo Linux tại `c1ddaf0`, specs `699e101`, chia ba phần chạy song song: 1.941 test đạt, 0 lỗi, 0 bỏ qua, gồm cả hai test vừa sửa. Không chạy trên máy phát triển vì Docker ở đó sập giữa chừng.

## Khác phiếu
- Sửa thêm `CoverPhotos` (ngoài §12): JSON lưu trước phiếu này chưa có `origin` nên điền `catalog` lúc trả ra. Nhờ đó phương án cũ cũng có `origin`.
- `PUT` đưa nơi tự thêm từ "Chưa xếp giờ" vào lịch chưa được nhận, thuộc TASK-172.

## Cách hiểu ở chỗ phiếu chưa nói rõ
- Dòng "Chưa xếp giờ" chỉ có `place.id` mà không phải nơi của chuyến thì không trả ra.
- Phương án mới không có ngày nào ở điểm đến gần nhất thì dòng chuyển sang ngày đầu, bảng lưu điểm đến của ngày đó.

## Còn lại
- Chuyến chia sẻ và bản chép chưa bỏ nơi tự thêm: TASK-171 phải xong trước TASK-172. Hiện chưa có cách tạo nơi tự thêm.
