# 28/12/2026 — TASK-159: chọn quán ăn theo giá thật, ngân sách và độ tin cậy của điểm đánh giá

Căn cứ: TASK-159 §11 Q1 → Q5, Bình chốt 28/12/2026. PR travel-spec 198 đã merge 28/12/2026 (`9319f00`); trên PR không có review của Sang, chờ xác nhận Sang duyệt bốn luật. Sang đổi luật nào thì sửa lại code.

## Đã làm
- `DiningChoices`: thứ tự mới theo TASK-159 §6. Quán chay sau ở bữa trưa, tối; giá thật trước giá ước tính; quán vừa mức trần trước; quán đáng tin trước, rồi không phải chuỗi, rồi gần hơn.
- `MealBudget` (hàm thuần): mức trần mỗi suất = 40% ngân sách ÷ (số người × số ngày × 3 bữa).
- `PlanPipeline` truyền mức trần khi chọn quán. Hoạt động, `rank`, `pace` không đổi.
- Không đổi contract về field, bảng, mã lỗi. Không thêm lần gọi AI hay bản đồ.

## Test
- Mới: 10 ca ở `DiningChoicesTest`, 2 ca ở `MealBudgetTest`, 1 ca ở `PlanPipelineDiningTest`. 9 ca đỏ trước khi có code.
- Một test cũ phải sửa: `StayChoicesEvalTest.eval04_task043_nearestRestaurantClosed_notFirst`. Test lấy quán gần nhất làm quán mốc và đòi quán đó được chọn khi không xét giờ mở cửa. Ở Công viên Bến Bạch Đằng, quán gần nhất là quán chay "Mang's Mania Vegan Restaurant", nay xếp sau. Bình cho sửa 28/12/2026 (chọn "Sửa test, xong mở PR code"): bỏ quán chay khỏi danh sách quán mốc. Phần kiểm quán đóng cửa không được chọn giữ nguyên.

## Tính lại bằng code thật trên máy
Lịch của 3 chuyến thử 21:00 và 20 chuyến EVAL-01, ghép với bản sao quán trên staging. 960/960 dòng quán trưa, tối khớp số trong phiếu.

| 3 chuyến, 78 bữa trưa và tối | Trước | Sau |
|---|---|---|
| Giá thật | 13% | 94% |
| Quán chay | 19% | 1% |
| Quán có giá do đội nhập | 0% | 12% |
| Giá trung bình mỗi suất | 130.000 | 82.000 |
| Phương án vượt ngân sách | 1/9 | 0/9 |

## Còn lại
- Merge sau khi đo xong EVAL-01, để số đo không lẫn hai bản.
- Sau khi merge: tạo lại EV01-02, 12, 19 trên staging để so.
