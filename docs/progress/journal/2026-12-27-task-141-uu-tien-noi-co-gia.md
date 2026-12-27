# 2026-12-27 · TASK-141 · Ưu tiên quán và khách sạn có giá

## Quyết định
- Ghi nhận: Bình chọn "Sửa code chọn quán và khách sạn" ngày 27/12/2026. Phiếu TASK-141 (travel-spec) chờ Sang duyệt, gồm ba câu ở BRULE-ATP-28, `itinerary-api.md` §3.7, `place-api.md` §3.1.
- Thứ tự quán: mở cửa đúng bữa → có giá → chưa gợi ý ở ngày trước → khớp sở thích → trong 3 km → đánh giá → không phải chuỗi → gần → `id`. Nơi ở: có giá → khớp sở thích → đánh giá → `id`.
- Trưa, tối bỏ `cafe`, `dessert_drinks`, `bar`; chỗ cà phê lấy `cafe`, `dessert_drinks`. Quán chưa có loại nhận theo tên như TASK-080. La Cà dùng cùng cách chia.
- Lịch cũ chưa có `meal` (`DiningRows`) vẫn chia theo tên, vì bản ghi cũ không có loại quán.

## Làm
- `Place.hasPrice`; `DiningChoices.isCafePlace`, `isMainMeal`, `NEAR_METERS`; `StayChoices.ranked`; `ChangeDraft` đổi hai chỗ nhận quán cà phê.
- Không sửa expected của test cũ.

## Đo (CSDL máy, Gemini thật, tuyến đường giả lập, 3 phương án mỗi chuyến, 2 người)

| | Hà Nội 3 ngày: trước → sau | Đà Nẵng + Hội An 4 ngày: trước → sau |
|---|---|---|
| Bữa trưa, tối đang chọn có giá | 0/18 → 18/18 | 0/24 → 24/24 |
| Bữa trưa, tối sai loại quán | 7/18 → 0/18 | 5/24 → 0/24 |
| Lặp quán giữa các ngày | 0 → 0 | 0 → 3 |
| Quán cách mốc hơn 3 km | 0/18 → 1/18 | 6/24 → 3/24 |

Bản trước chạy từ nhánh TASK-117, bản sau từ `main` cộng phiếu này, nên lịch tham quan khác nhau; chênh lệch khoảng cách không chỉ do luật chọn quán.

## Test
- Toàn bộ 1540 test: 1537 xanh, 3 đỏ. Ba test đỏ là test cũ có expected khác luật mới, chưa sửa, chờ Bình chốt (TASK-141 §11 Q3): `PlanPipelineDiningTest.tc10_tc11…`, `tc12…`, `PlanOptionSnapshotFactoryTest.snapshot_hasPlanOptionFieldsInContractShape`.

## Còn lại
- Nơi ít quán có giá (Vũng Tàu, TP.HCM, Đà Lạt) sẽ lặp quán nhiều ngày: TASK-141 §11 Q2, chờ chọn.
