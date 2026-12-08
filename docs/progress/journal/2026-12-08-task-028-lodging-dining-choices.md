# 08/12/2026 — TASK-028 gợi ý lưu trú và ăn uống

- Spec: travel-spec nhánh `backend/spec/task-028-lodging-dining` (fc6caf6), theo OQ-BE-10 (travel-spec #44).
- Ghi nhận: Bình chốt 08/12/2026 "1(a) + 2(a), với một điều kiện: ưu tiên quán mới trong nhóm quán phù hợp với chuyến đi" → khoá dự phòng `place.id`; ăn uống ngày sau ưu tiên quán phù hợp chưa gợi ý, thiếu thì quán phù hợp đã gợi ý, rồi quán còn lại; "quán phù hợp" = khớp ≥1 sở thích, không quán nào khớp ⇒ mọi quán phù hợp. Không treo luật nào (spec viết trước code).

## Làm
- `StayChoices` (planner/domain, hàm thuần): lưu trú top 3 theo điểm đến, ăn uống top 3 theo ngày; thứ tự khớp sở thích → đánh giá (thiếu xếp sau) → `place.id`.
- `PlanPipeline`: tính lựa chọn một lần mỗi job, gắn vào mọi `GeneratedOption`; chi phí dùng giá hạng 1 (`PlanCostInputs.lodgingPrice` chỉ nhận `per_room_night`, `diningPrice` chỉ nhận `per_person`; sai đơn vị/chưa biết ⇒ `null`).
- `PlanOptionSnapshotFactory`: ghi `lodgingOptions`, `days[].diningOptions` theo §3.7; `distance` luôn `unknown` (CQ-IT-05).
- `ItineraryService.view`: chi phí lúc đọc lấy hạng 1 đã lưu, tra địa điểm hiện tại; thiếu địa điểm ⇒ giá `null` + log `warn`, không `500`.
- EVAL-04 thêm vào `evals/README.md`.

## Test đổi kỳ vọng theo spec mới (Type B theo TASK-028, Bình chốt)
- `PlanOptionSnapshotFactoryTest.snapshot_hasPlanOptionFieldsInContractShape`: `lodgingOptions` không còn rỗng; nhóm `lodging` từ `unknown` → `known` 600.000 (mock …0e0207 có giá).
- `PlanPipelineTest.costWithoutLodgingDiningAndLegPrices_isIncomplete_notZero`: `notIncluded` không còn `LODGING`, vẫn có `DINING`.

## Kết quả
- `./gradlew build`: 634 test, 0 lỗi.
- Dữ liệu Hà Nội chưa có giá, đánh giá, thẻ cho lưu trú/ăn uống ⇒ trên staging thứ tự theo `place.id`, chi phí lưu trú/ăn uống vẫn `unknown`.
