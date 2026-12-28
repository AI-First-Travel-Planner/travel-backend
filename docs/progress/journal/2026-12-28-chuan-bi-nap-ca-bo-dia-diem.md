# 28/12/2026 — Chuẩn bị nạp cả bộ địa điểm trên máy lên staging

**Trạng thái:** đã nạp staging lúc 20:58 ngày 28/12/2026, số khớp lần thử trên CSDL tạm (xem `docs/progress/DEPLOYS.md`).

## Quyết định
Bình, 28/12/2026 19:14: "không cần tôi được toàn quyền quyết định", rồi chọn "Nạp cả bộ" trên thẻ. Thẻ ghi: "Bạn chấp nhận rủi ro Google Maps và giá ước tính, và bỏ quy ước cũ của dự án." Chỉ nạp sau khi đo xong EVAL-01 nhóm 2 (EV01-15 → 20). Tệp dữ liệu quét để ngoài git.

## Cách nạp
Một giao dịch SQL, khớp theo `source_ref`: chỉ thêm nơi mới và điền ô trống. Không dùng lệnh `load`, vì lệnh đó xoá hoặc ẩn nơi vắng trong `data/places`. Quay lại bằng cách ẩn nơi đã thêm, không xoá.

## Thử trên CSDL tạm (521 nơi như sau PR 153)
- Thêm 4.044 nơi, điền 53 nơi cũ, bỏ 20 nơi trùng. Đang hiện 4.565, có giá 4.075. Số này là sau khi loại 8 nơi trùng chắc chắn khỏi gói nạp.
- 104 hoạt động lịch và 5 nơi đã lưu không đổi. 25 giá nơi ở nhập tay giữ nguyên.
- Nạp lần hai bị chặn. Quay lại: các nơi đang hiện và giờ mở cửa khớp trước khi nạp.
- CSDL tạm thêm khoảng 2 MB.

## Ảnh hưởng tới tạo lịch (AI giả, bản đồ giả)

| Chuyến | Ký tự gửi AI, trước | Sau, gửi mọi loại | Sau, chỉ gửi điểm tham quan |
|---|---|---|---|
| Hà Nội 3 ngày | 35.494 | 745.909 | 93.440 |
| 5 điểm đến, 10 ngày | 195.488 | 2.463.802 | 368.653 |

Xếp lịch và đọc CSDL dưới 1 giây. Số lượt bản đồ gần như không đổi: 28 → 29; 86 → 94.

## Điều kiện trước khi nạp
- Code chỉ gửi AI điểm tham quan phải lên staging trước.
- Sau khi nạp, không chạy `load` trên staging nữa cho tới khi lệnh đó biết giữ nơi ngoài `data/places`.
