# 28/12/2026 — TASK-158: chỉ gửi AI điểm tham quan

Ghi nhận: Bình chọn "Làm cả hai" ngày 28/12/2026 (viết phiếu và code trên máy, không merge). Q1, Q2: Bình chốt 28/12/2026 20:05, "Giữ 60 nơi và thứ tự gửi như hiện nay".

## Đã làm
- `AiCandidates` (hàm thuần): mỗi điểm đến gửi tối đa 60 điểm tham quan, hoặc 12 nơi mỗi ngày ở đó nếu lớn hơn. Nơi có thời lượng do đội dự án nhập được chọn trước, rồi mới xét sở thích và điểm sao.
- `PlanPipeline` chỉ gửi AI các nơi này, cộng địa điểm của hoạt động giữ lại. Quán ăn, nơi ở, lấp chỗ trống, thay địa điểm trùng vẫn dùng đủ dữ liệu.
- Không đổi prompt, schema, contract, bảng.

## Vì sao không chọn theo điểm sao trước
Lăng Bác, Văn Miếu, Dinh Độc Lập, Nhà thờ Đức Bà chưa có điểm sao trong dữ liệu. Chọn theo sao thì Hà Nội chỉ giữ 2/28 nơi nhập tay cho chuyến thích văn hoá, ẩm thực.

## Số đo trên máy (AI giả, bản đồ giả, CSDL tạm)

| Chuyến | Ký tự gửi AI trước phiếu này | Sau, dữ liệu staging | Sau, cả bộ |
|---|---|---|---|
| Hà Nội 3 ngày | 35.494 | 17.518 | 32.441 |
| 5 điểm đến, 10 ngày | 195.488 | 83.619 | 178.888 |

Kết quả AI cũ không phát lại: phần code sau AI không dùng danh sách gửi, nên phát lại sẽ ra y như cũ.

## Thử AI thật (28/12, đúng 6 lần gọi, CSDL tạm có cả bộ, tuyến giả)

| Chuyến | Số phương án | Thời gian AI |
|---|---|---|
| Hà Nội 3 ngày | 2, rồi 3 | 2,7 và 2,4 giây |
| 5 điểm đến 10 ngày | 3, 3 | 7,4 và 4,4 giây |
| TP.HCM 3 ngày | 3 | 2,5 giây |
| Vũng Tàu 2 ngày | 3 | 2,1 giây |

Không mã lạ, không địa điểm bị loại, không vượt ngân sách, không gọi lại. Hà Nội lần 1 thiếu nhịp dày.

Thấy một cặp trùng trong bộ dữ liệu ở máy: "Tượng Chúa Kitô Vua" và "Tượng đài Chúa Kitô" ở Vũng Tàu, cách nhau 4 m. Nên bỏ một nơi trước khi nạp.

## Test
- `clean build`: 1691 test, 0 lỗi.
- Đổi một kỳ vọng cũ: `PlanPipelineTest.requestSentToAi_containsOnlyCandidatesOfTripDestinations_andDayDestinations`, 20 → 12. Bình đã chốt số này ngày 27/12/2026 ("Sửa thành 12").
