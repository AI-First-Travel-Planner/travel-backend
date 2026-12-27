# 2026-12-27 · TASK-141 · Ưu tiên quán và khách sạn có giá

## Quyết định
- Ghi nhận: Bình chọn "Sửa code chọn quán và khách sạn" ngày 27/12/2026. Phiếu TASK-141 (travel-spec) chờ Sang duyệt, gồm ba câu ở BRULE-ATP-28, `itinerary-api.md` §3.7, `place-api.md` §3.1.
- Ghi nhận: Bình chọn "Không lặp quán giữa các ngày" ngày 27/12/2026: không lặp quán đứng trước có giá.
- Thứ tự quán: mở cửa đúng bữa → có khớp sở thích → trong 3 km → chưa gợi ý ở ngày trước → có giá → khớp nhiều sở thích hơn → đánh giá → không phải chuỗi → gần → `id`. Nơi ở: có giá → khớp sở thích → đánh giá → `id`.
- "Có khớp sở thích" đứng trước 3 km để giữ hành vi cũ; số sở thích khớp đứng sau có giá để quán khớp nhiều không lặp mỗi ngày. Đề xuất kỹ thuật, chờ Sang duyệt.
- Trưa, tối bỏ `cafe`, `dessert_drinks`, `bar`; chỗ cà phê lấy `cafe`, `dessert_drinks`. Quán chưa có loại nhận theo tên như TASK-080. La Cà dùng cùng cách chia.
- Lịch cũ chưa có `meal` (`DiningRows`) vẫn chia theo tên, vì bản ghi cũ không có loại quán.

## Làm
- `Place.hasPrice`; `DiningChoices.isCafePlace`, `isMainMeal`, `NEAR_METERS`; `StayChoices.ranked`; `ChangeDraft` đổi hai chỗ nhận quán cà phê.

## Đo (CSDL máy có thêm 593 nơi thử nghiệm có điểm sao, chưa có giá, không nằm trong `data/places`; Gemini thật, tuyến đường giả lập, 3 phương án mỗi chuyến, 2 người)

| | Hà Nội 3 ngày: trước → sau | Đà Nẵng + Hội An 4 ngày: trước → sau |
|---|---|---|
| Bữa trưa, tối đang chọn có giá | 0/18 → 18/18 | 0/24 → 19/24 |
| Bữa trưa, tối sai loại quán | 7/18 → 0/18 | 5/24 → 0/24 |
| Lặp quán giữa các ngày | 0 → 0 | 0 → 0 |
| Quán cách mốc hơn 3 km | 0/18 → 0/18 | 6/24 → 2/24 |
| Tổng (đồng) | 792.000 → 3.568.714 đến 3.828.000 | 462.000 → 4.317.860 đến 4.867.860 |

Tổng chưa gồm di chuyển, vé và bữa chưa có giá. Bản trước chạy từ nhánh TASK-117, bản sau từ `main` cộng phiếu này, nên lịch tham quan khác nhau.

## Test
- Cả bộ 1548 test xanh ở thứ tự cuối, sau khi rebase lên `main` có BUG-013.
- Ghi nhận: Bình chốt 27/12/2026 ("Sửa 3 dòng test theo luật mới"), treo hard rule #3 cho đúng ba dòng expected (TASK-141 §11 Q3): `PlanPipelineDiningTest.tc10_tc11…`, `tc12…`, `PlanOptionSnapshotFactoryTest.snapshot_hasPlanOptionFieldsInContractShape`.
- `tc12…` không còn phân biệt có hay không có địa điểm chèn thêm, nên thêm `task141_tc18…`: hai quán cùng chưa có giá; đã thử bỏ địa điểm chèn thêm khỏi phép đo thì test đỏ.

## Còn lại
- Nơi ít quán có giá còn nhiều bữa chưa có giá (TASK-141 §11 Q2): bổ sung giá là việc dữ liệu.
