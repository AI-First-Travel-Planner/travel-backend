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

## Thử 3 chuyến sau khi nạp (21:00, lượt `20261228-2059-lan1`)
EV01-02, EV01-12, EV01-19 trên staging ở `09d4e49`: đạt AC-BE-45.4 3/3, tạo trong 8,9–11,3 giây, thiếu tuyến 0/72.

| Cùng 3 chuyến | Trước khi nạp | Sau khi nạp |
|---|---|---|
| Phương án vượt ngân sách | 6/9 | 1/9 (vượt khoảng 43.000 đồng) |
| Điểm tham quan khớp sở thích | 63% | 95% |
| Phương án trùng quá nửa số điểm tham quan | 0/9 | 3/9 (TP.HCM) |
| Ngày hết lịch trước 15:00 | 17/42 | 21/42 |

Số sau khi nạp gồm cả TASK-157 và TASK-158, không tách riêng được phần do dữ liệu. Ba chuyến là ít, chưa thay cho lần đo đủ 20 chuyến.

Điểm chưa tốt:
- Hội An gợi ý nhiều tour thuyền thúng gần giống nhau; có nơi con nằm trong nơi lớn. Đã ẩn 54 nơi lúc 22:08 cùng ngày, xem mục dưới.
- Quán do đội nhập không còn được chọn, nhiều quán chay, phần lớn giá bữa trưa và tối là giá ước tính.
- TP.HCM có ngày toàn trung tâm thương mại.

## Ẩn nơi trùng (22:08)
Bình chạy script `an-noi-trung-staging.ps1` và xác nhận ẩn 54 nơi: 41 nơi trùng hoặc gần giống nhau, 13 vườn dâu ở Đà Lạt. Còn hiện 4.511 nơi. Không xoá dòng nào, chạy lại với `-HoanTac` là hiện lại. Ba chuyến thử lúc 21:00 chạy trước lần ẩn này.
