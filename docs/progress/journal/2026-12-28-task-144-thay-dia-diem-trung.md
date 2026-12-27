# 28/12/2026 — TASK-144: code thay địa điểm trùng giữa các phương án

**Trạng thái:** code xong ở nhánh `backend/feat/task-139-prompt-v12`, chưa push. `clean build`: 1663 test, 1640 xanh, **23 test cũ đỏ, chờ duyệt đổi** (hard rule #3). Bình chọn hướng này 28/12/2026; Sang chưa duyệt (travel-spec PR 181, TASK-144 §11 Q1 → Q4).

## Đã làm
- `DuplicateSwapper` (mới): sau khi gắn nhịp, thay địa điểm lặp trong một phương án, rồi địa điểm chung của cặp dùng lại quá nửa. `GapFiller.replace`: thay một hoạt động tại chỗ, không dời hoạt động khác, giữ giờ ăn.
- `PlanPipeline`: không gọi AI lần hai vì trùng, chỉ khi thiếu nhịp. Việc thay luôn dùng danh mục, kể cả khi `PLANNER_CATALOG_FILL` tắt. Log thêm `swappedPlaces`.
- EVAL-06 ghi thêm `interest_match`, `days_end_by_15`, chỉ theo dõi.
- 24 test mới, 20 đỏ trước khi có code. Hai test trong số đó sau đó phải sửa ví dụ vì tôi tính sai giờ, không phải do code.

## Chấm lại đầu ra AI đã lưu (không gọi AI)
| Bù danh mục tắt | Ngưỡng | v11 | v12 | v13 |
|---|---|---|---|---|
| Đủ ba nhịp | ≥ 90% | 101/116 (87,1%) | 45/49 (91,8%) | 55/58 (94,8%) |
| Cặp dùng lại quá nửa | ≤ 25% | 25/306 (8,2%) | 7/136 (5,1%) | 5/162 (3,1%) |
| Phương án có địa điểm lặp | ≤ 5% | 9/341 (2,6%) | 3/146 (2,1%) | 4/176 (2,3%) |
| Ngày vượt trần | 0 | 0 | 0 | 0 |
| `interest_match` | theo dõi | 71,5% | 64,9% | 65,9% |
| `days_end_by_15` | theo dõi | 54,7% | 73,0% | 72,4% |
| Lượt gọi AI lần hai | ghi | 35/120 | 21/50 | 11/60 |

Khớp từng số với bản thử. v13 đạt bốn ngưỡng này, nhưng `right_place` còn 67/71 (94,4%), kém v11 5,6 điểm nên vẫn trượt mức 5 điểm: chờ Q3.

## Lượt hỏi tuyến xe
Đo bằng tuyến giả (đường chim bay × 1,35, 30 km/h, hệ số đô thị 1,5), 60 lượt v13, lưu đệm trống:

| Một lần tạo lịch | Trước | Sau |
|---|---|---|
| Trung bình | 19 | 29 |
| Trung vị | 19 | 24 |
| Nhiều nhất | 44 | 114 |

Với tuyến giả này bốn ngưỡng không đổi. Trần Vietmap 450 lượt mỗi ngày đủ cho khoảng 15 lần tạo lịch khi lưu đệm trống, trước đây khoảng 23. Lưu đệm dùng chung giữa các chuyến nên thực tế thấp hơn, chưa đo trên staging.

## 23 test cũ cần duyệt
**Nhóm A, 9 test: giữ điều đang kiểm, đổi đầu ra AI đầu tiên từ "trùng nhau" sang "thiếu nhịp"** vì trùng nhau không còn gây gọi lần hai. `PlanPipelineDiversityTest`: `tc5`, `tc6b`, `tc6c`, `tc7_secondCallFails`, `tc7_secondCallMalformed`, `tc8`, `secondNotBetter`, `tc10_routeCalls`, `jobStoppedBeforeSecondCall`.

**Nhóm B, 6 test: đổi kỳ vọng từ 2 lần gọi AI sang 1, hoặc từ "giữ nguyên lần đầu" sang "đã thay nơi trùng".** `PlanPipelineDiversityTest`: `tc9_firstFails` (vẫn 2 lần gọi), `ac3_retainedPlacesNotCounted`, `task139_tc07`, `task139_tc09`. `PlanPipelineEvalTest`: `evalDiversity`, `evalPaceReuse`.

**Nhóm C, 7 test: nơi lặp trước đây bị bỏ hoặc giữ, nay được thay từ danh mục.** `PlanPipelineRepeatTest`:

| Test | Kỳ vọng cũ, ngày 2 (hoặc ngày ghi rõ) | Kết quả mới |
|---|---|---|
| `repeatOnLaterDay_noExtra_dropped` | 05 | 06, 05 |
| `repeatIsOnlyActivityOfDay_noExtra_…` | 01 (giữ nơi lặp) | 06 |
| `samePlaceTwiceInOneDay_onlyFirstKept` | ngày 1: 01, 02 | ngày 1: 01, 02, 06 |
| `retainedActivityUntouched_repeatDropped` | 05 giữ lại | 02, 05 giữ lại |
| `noReplacementFitsRealRoute_repeatDropped_…` | 06 | 02, 06 |
| `extraMakesOptionsTooSimilar_…` | 04 | 11, 12 |
| `droppingWouldEqualAnotherOption_…` | một phương án giữ 02, 04 | nơi lặp 02 đã được thay |

**Nhóm D, 1 test: `evalSlots`.** Test ghi nhớ buổi theo cặp (ngày, địa điểm) chung cho mọi phương án. Phương án 2 nay được thay 05 vào buổi sáng ngày 2, còn AI chỉ xếp 05 buổi chiều ở phương án 1. AC-BE-23.8 không bị vi phạm. Đổi khoá thành (phương án, ngày, địa điểm).

## Còn lại
- Bình duyệt 23 test. Sang trả lời Q1 → Q4. App ACK CASC-E-038. Merge cùng TASK-138, 139.
- Chưa gọi Gemini thêm (115/130 lần).
