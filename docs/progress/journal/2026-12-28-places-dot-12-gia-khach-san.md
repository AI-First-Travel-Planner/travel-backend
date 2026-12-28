# 28/12/2026 — Dữ liệu địa điểm đợt 12: giá khách sạn

Căn cứ: TASK-157 §11 Q2. Bình duyệt 12 giá và việc sửa giá G8 Luxury ngày 28/12/2026.

## Đã làm
- Thêm giá cho 12 nơi ở: 6 nơi có sẵn, 6 nơi mới. Tổng địa điểm 515 → 521.
- Sửa giá G8 Luxury (Đà Nẵng) từ 286.596 (Expedia) thành 1.250.000, theo https://g8luxury.com/dat-phong/.
- Mọi giá lấy từ trang của khách sạn, xem ngày 28/12/2026. Loại phòng, thuế phí từng nơi ở `data/places/sources/dot-12-gia-khach-san-2026-12-28.json`.

## Giới hạn của các giá này
- Phần lớn là "giá từ", giá thật theo ngày có thể cao hơn. Lantern Hotel ghi khoảng 900.000–2.000.000, lấy mức thấp.
- Chỉ Ngọc Nguyên Anh và Ocean Star ghi rõ đã gồm VAT. Các trang còn lại không ghi thuế phí.
- Ocean Star 600.000 chỉ áp dụng Chủ nhật đến thứ 6, từ 01/01 đến 27/5. Thứ 7 là 900.000. Cần xem lại giá trước 28/5.
- Kim Ngân ghi "Phòng Đơn", không ghi số người.
- Vũng Tàu chưa có nơi nào từ 450.000 trở xuống trên trang của khách sạn.

## Còn lại
- Chỉ merge và nạp staging sau khi EVAL-01 nhóm 2 (EV01-15 → 20) chạy xong, để hai nhóm đo trên cùng một bộ dữ liệu.
