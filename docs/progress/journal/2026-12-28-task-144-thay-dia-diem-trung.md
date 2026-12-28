# 28/12/2026 — TASK-144: code thay địa điểm trùng giữa các phương án

**Trạng thái:** PR travel-backend 150, gồm TASK-139. `clean build` sau lần sửa cuối: 1669 test, xanh hết. Q1 → Q4 của phiếu: Sang duyệt, Bình báo lại 28/12/2026. Còn chờ Sang: mục A4, 4 test sửa lúc 16:14, luật dừng thay khi nguồn tuyến hỏng. Các số test ở mục dưới là số lúc làm bước đó.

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

Khớp từng số với bản thử. v13 đạt bốn ngưỡng này, nhưng `right_place` còn 67/71 (94,4%), kém v11 5,6 điểm nên vẫn trượt mức 5 điểm; đạt sau khi làm Q3 (a), xem dưới.

## Lượt hỏi tuyến xe
Đo bằng tuyến giả (đường chim bay × 1,35, 30 km/h, hệ số đô thị 1,5), 60 lượt v13, lưu đệm trống:

| Một lần tạo lịch | Trước | Sau |
|---|---|---|
| Trung bình | 19 | 29 |
| Trung vị | 19 | 24 |
| Nhiều nhất | 44 | 114 |

Với tuyến giả này bốn ngưỡng không đổi. Trần Vietmap 450 lượt mỗi ngày đủ cho khoảng 15 lần tạo lịch khi lưu đệm trống, trước đây khoảng 23. Lưu đệm dùng chung giữa các chuyến nên thực tế thấp hơn, chưa đo trên staging.

## 23 test cũ cần duyệt (danh sách lúc xin duyệt)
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

## Đã sửa 8 test (nhóm C, D)
Ghi nhận: Bình chốt 28/12/2026 14:55, chọn "Sửa 8 test, 15 test chờ Sang" trên thẻ "Sửa 23 test cũ trái luật thay địa điểm mới thế nào?" ("Sửa 7 test địa điểm lặp và 1 test buổi. 15 test về lần gọi AI thứ hai chờ Sang trả lời Q3, vì có thể đổi tiếp."). Treo hard rule #3 cho đúng 8 test này (00-authority §A).

Đầu ra AI của cả 8 test không đổi. Sáu test nhóm C giữ nguyên kỳ vọng cũ, chạy thêm với danh mục không còn nơi nào khác, vì khi hết nơi thay thì vẫn bỏ hoặc giữ nơi lặp như trước. Đổi tên các test này vì tên cũ nói "bỏ".

| Test (tên mới nếu đổi) | Kỳ vọng cũ | Kỳ vọng mới | Lý do |
|---|---|---|---|
| `repeatOnLaterDay_noExtra_dropped` → `…_replacedFromCatalog_droppedWhenNoneLeft` | Ngày 2: 05 12:00 | 06 08:00–10:00, 05 12:00–13:00; hết nơi: như cũ | 06 là nơi duy nhất chưa dùng |
| `repeatIsOnlyActivityOfDay_noExtra_keptSoOptionSurvives` → `…_replacedFromCatalog_keptWhenNoneLeft` | Ngày 2: 01 | 06 08:00–10:00; hết nơi: như cũ | Như trên |
| `droppingWouldEqualAnotherOption_keptSoBothOptionsSurvive` → `…_replacedFromCatalog_keptWhenNoneLeft_bothOptionsSurvive` | Một phương án có ngày 2: 02, 04 | 06 08:00–10:00, 04 12:00–13:30, phương án kia vẫn 04; hết nơi: như cũ | Hai phương án khác nhau nên vẫn đủ hai |
| `samePlaceTwiceInOneDay_onlyFirstKept` → `…_secondReplacedFromCatalog_droppedWhenNoneLeft` | Ngày 1: 01, 02 | 01, 02, 06 12:00–14:00; hết nơi: như cũ | 06 thay vào đúng buổi chiều |
| `retainedActivityUntouched_repeatDropped` → `…_repeatReplacedFromCatalog_droppedWhenNoneLeft` | Ngày 2: 05 giữ lại, mọi hoạt động đều ghim | 02 08:00–09:00 không ghim, 05 15:00–16:00 ghim; hết nơi: như cũ | Hoạt động giữ lại không đổi giờ, không mất ghim |
| `noReplacementFitsRealRoute_repeatDropped_otherActivityKept` → `extraDoesNotFitRealRoute_catalogUsed_repeatDroppedWhenNoneFits_otherActivityKept` | Ngày 2: 06 12:00 | 02 12:00–13:00, 06 13:10–15:10; hết nơi: như cũ | 04 không vừa tuyến thật nên lấy 02 |
| `extraMakesOptionsTooSimilar_notUsedAsReplacement` | Ngày 2: 04 | 11 08:00–09:00, 12 12:00–13:00 | 05 vẫn bị loại; 11 thay nơi lặp; hai phương án còn chung 3 trên 4 nơi nên 04 thay bằng 12 |
| `PlanPipelineEvalTest.evalSlots_…` | Buổi tra theo (ngày, địa điểm) chung cho mọi phương án | Tra theo (phương án, ngày, địa điểm); thêm: nhịp hai phương án, và chỉ 05 ở ngày 2 phương án 2 là do code thay | Phương án 1 xếp 05 buổi chiều, không ràng buộc phương án 2 |

Phá thử rồi khôi phục: không lấy danh mục khi bỏ nơi lặp ⇒ 7 trong 8 test đỏ; bỏ `swapDuplicates` ⇒ `extraMakesOptionsTooSimilar` đỏ; bỏ cả hai ⇒ cả 8 đỏ. Đổi mốc buổi chiều 12:00 thành 10:00 ⇒ `evalSlots` đỏ.

`clean build` sau khi sửa: 1663 test, 1648 xanh, 15 đỏ, đúng 15 test nhóm A (9) và B (6). Không test nào bị tắt.

## Bỏ lần gọi AI thứ hai vì thiếu nhịp (Q3 (a))
Q1 → Q4: Sang duyệt theo đề xuất, Bình báo lại 28/12/2026 ("theo đề xuất", rồi "Sang trả lời").

`PlanPipeline.againIfNoOption` thay `moreDiverse`: có ít nhất một phương án thì không gọi thêm. Vẫn gọi lại một lần khi lỗi mạng, 5xx, sai schema, hoặc lần đầu không xếp được phương án nào. Trường hợp cuối Q3 không nhắc tới nên giữ như cũ (TASK-144 A4); `GenerationRunLogTest.tc04_noValidOption`, Bình duyệt trước đó, cũng đòi hai lần gọi.

Chấm lại 60 lượt v13 đã lưu, không gọi AI: **đạt mọi điều kiện merge đã đo**, bảng ở `evals/README.md`. Lần gọi hai 0/60 lượt.

### Đã sửa 15 test nhóm A, B
Cách sửa: test nói về lần gọi hai nay bắt đầu bằng lịch rỗng (chỉ id lạ); test nói về trùng nhau nay đòi một lần gọi và kiểm code đã thay nơi trùng.

| Test (tên mới nếu đổi) | Cũ | Mới |
|---|---|---|
| `tc5_…` → `tc5_sameSets_oneCall_duplicatesReplacedByCode` | Trùng nhau: 2 lần gọi, lấy lần hai | 1 lần gọi, đúng ba bộ địa điểm sau khi thay. Phần kiểm lần gọi hai chuyển sang test mới `task144_noOptionFirst_…` |
| `tc6b` | Trùng nhau, quá 20 giây: 1 lần gọi, giữ lần đầu | Lịch rỗng, quá 20 giây: 1 lần gọi, `NO_OPTION` |
| `tc6c` | Trùng nhau, đúng 20 giây: 2 lần gọi | Lịch rỗng, đúng 20 giây: kỳ vọng giữ nguyên |
| `tc7_secondCallFails_…`, `tc7_secondCallMalformed_…` | Giữ lần đầu, kết quả ghi vào dòng lần đầu | Như cũ, lần đầu rỗng nên trả `NO_OPTION` |
| `tc8_…` → `tc8_sameSets_moreDiverseOutputNotAskedFor_…` | 2 lần gọi, giữ lần đầu vì đủ 3 phương án | 1 lần gọi, 3 phương án |
| `secondNotBetter_keepsFirst` → `secondAlsoNoOption_keepsFirst` | Lần hai không tốt hơn: giữ lần đầu | Lần hai cũng rỗng: giữ lần đầu |
| `tc9_firstFails_…` | Không gọi lần ba khi trùng nhau | Thêm: cũng không gọi lần ba khi rỗng |
| `tc10_routeCalls_…` | Số lượt hỏi tuyến bằng chạy riêng lần hai | Kỳ vọng giữ nguyên, lần đầu rỗng |
| `jobStoppedBeforeSecondCall_…` | Dừng trước lần gọi hai | Kỳ vọng giữ nguyên, lần đầu rỗng |
| `ac3_retainedPlacesNotCounted_…` | 7 nơi: 1 lần gọi; 8 nơi: 2 lần | 7 nơi: không thay nơi chung; 8 nơi: có thay; đều 1 lần gọi |
| `task139_tc07_…` | Nằm trọn trong nhau: gọi lần hai | 1 lần gọi, ba nhịp, có nơi được thay |
| `task139_tc09_…` | Nhiều nhịp hơn thì lấy lần hai; bằng thì giữ lần đầu | Cả hai trường hợp 1 lần gọi, giữ lần đầu |
| `evalDiversity_…` | 2 lần gọi, không cặp nào dùng lại quá nửa | 1 lần gọi, điều kiện sau giữ nguyên. Thêm hai nơi gần mỗi nơi AI chọn, vì dữ liệu mẫu không có nơi thay đủ gần |
| `evalPaceReuse_…` | 2 lần gọi, ba nhịp, không cặp nào quá nửa | 1 lần gọi, các điều kiện còn lại giữ nguyên |

Phá thử rồi khôi phục: không gọi lại khi rỗng ⇒ 7 test đã sửa hoặc mới đỏ; gọi lại khi thiếu nhịp ⇒ `task139_tc09` đỏ.

`clean build` trước khi sửa 4 test ở mục dưới: 1664 test, 1660 xanh, 4 đỏ. Sau khi sửa: 1664 test, xanh hết.

### Đã sửa 4 test cũ khác bị ảnh hưởng (hard rule #3)
Bình chốt 28/12/2026 16:14, chọn "Sửa, push và mở PR" trên thẻ, trong đó có câu "Sửa 4 test theo luật mới."

| Test (tên cũ) | Cũ | Mới |
|---|---|---|
| `PlanPipelineDiversityTest.tc8b_firstHasOneOption_secondHasThree_returnsSecond` | Lần đầu 1 phương án: gọi thêm, lấy lần hai | 1 lần gọi, trả 1 phương án |
| `PlanPipelineDiversityTest.task139_tc06_fewerPacesThanDataAllows_secondCallUsed` | Chỉ đủ nhịp thưa: gọi thêm, ra ba nhịp | 1 lần gọi, trả 1 phương án nhịp thưa |
| `PlanPipelineDuplicateTest.tc12_missingPaceOrMalformedFirst_secondCall` | Thiếu nhịp và sai schema đều 2 lần gọi | Thiếu nhịp 1 lần; sai schema 2 lần; thêm lịch rỗng 2 lần |
| `PlanPipelineGapTest.extraNotSentAsPreviousOption` | Hai phương án: gọi thêm, không gửi `extra` | Lần đầu không ra phương án (ngày 2 trống): gọi thêm, bộ gửi đi vẫn không có `extra` |

## Sửa sau khi soát code, 28/12/2026
Agent `reviewer` soát PR 150. Bình chốt 17:03, chọn "Sửa cả 5 rồi push" trên thẻ. Ba mục thuộc nhánh này:

| Lỗi | Sửa |
|---|---|
| Hỏi tuyến cả cho nơi sẽ bị loại vì làm ngày dài thêm quá 1 km | `DuplicateSwapper` xét quãng đường chim bay trước, rồi mới hỏi tuyến |
| Nguồn tuyến lỗi hoặc hết hạn mức giữa bước thay mà vẫn thay, làm chặng đang có giờ thật thành chưa xác định | Bỏ lần thay đang thử và dừng thay (`JobRoutes.isSourceDown`). Luật mới ở TASK-144 FR-T144-4, chờ Sang duyệt |
| Nơi được thay vào có thể đang nằm trong gợi ý chưa xếp giờ của chính phương án đó | Loại các nơi này khỏi danh sách thay |

- Test mới: `tc14_…`, `tc15_…` (`DuplicateSwapperTest`), `tc16_…` (`PlanPipelineDuplicateTest`); đỏ trước khi sửa. Không đổi test cũ nào.
- Số lượt hỏi tuyến xe mỗi lần tạo lịch, 60 lượt v13 đã lưu, tuyến giả như trước, lưu đệm trống: trung bình 29,2 → 25,1; nhiều nhất 114 → 81.
- Chấm lại 60 lượt v13, không gọi AI: mọi chỉ số lịch cuối cùng y như trước khi sửa (54/58, 5/160, 4/175, 0/651), vẫn đạt điều kiện merge.
- Đánh đổi: hết hạn mức Vietmap trong ngày thì lịch tạo sau đó có thể còn địa điểm trùng, nếu lịch đó phải hỏi tuyến mới.

Chưa làm, để sau: `task139_tc10_…` không còn kiểm lần gọi hai (đã có `tc7_…` kiểm); chuyến dài xếp lại danh mục nhiều lần.

## Còn lại
- Merge cùng TASK-138, 139.
- Chưa gọi Gemini thêm (115/130 lần).
