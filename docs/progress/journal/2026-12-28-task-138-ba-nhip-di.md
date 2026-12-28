# 2026-12-28 · TASK-138 · Chia phương án thành ba nhịp đi

- **Trạng thái:** code, test và eval xong, Bình cho mở PR ngày 28/12/2026. PR travel-backend 149. Nên phát hành cùng TASK-139 (TASK-138 §11 A2).
- **Căn cứ:** CR-015, Bình chốt hướng 27/12/2026. Sang duyệt S1–S5 và App ACK CASC-E-038 ngày 28/12/2026. Số 4 / 3 / 2 và bảng ngày ngắn khai một chỗ trong `OptionPace`.
- **Việc đã làm:**
  - `OptionPace`: trần số nơi mỗi ngày theo nhịp và theo giờ còn xếp được. `PaceSelector`: dự định nhịp, cắt nơi vượt trần, gắn nhịp theo số nơi thật. Cả hai là hàm thuần.
  - `PlanPipeline`: bỏ nơi lặp → dự định nhịp và cắt → lấp khoảng trống tới trần → kiểm → gắn nhịp → kiểm lại → chi phí, quán ăn. `rank` tính như cũ. Dòng log có nhịp dự định, nhịp thật, số nơi, số nơi bị cắt.
  - `GapFiller`: ba bước lấp không vượt trần của ngày.
  - `MockPlannerModel`: 4, 3, 2 nơi mỗi ngày, không lặp nơi trong một phương án, nơi chưa biết thời lượng chọn cuối.
  - Eval `evalPace_…`, fixture `eval-pace.json`.
- **Q3 (dữ liệu mẫu):** giữ 10 địa điểm mẫu, `defaultMock_threeRankedValidOptions_stagesInOrder` đổi sang chuyến 1 ngày. Bình chốt 28/12/2026 17:03, chọn "Sửa cả 5 rồi push" trên thẻ, trong đó có câu "giữ test mẫu 1 ngày".
- **Đo trên đầu ra AI thật đã lưu** (EVAL-06 v11, hai lượt ngày 27/12, 120 lượt chạy, 6 điểm đến, không gọi AI, không có tuyến đường thật):

| Bù từ danh mục | Đủ 3 nhịp | 2 nhịp | 1 nhịp |
|---|---|---|---|
| Bật | 114 (95%) | 6 | 0 |
| Tắt | 105 (87,5%) | 14 | 1 |

- **22 test có sẵn đỏ sau khi đổi code, đã sửa.** Ghi nhận: Bình chốt sửa cả 22 test → làm theo bảng dưới, treo hard rule #3 (`00-authority` §A) cho đúng 22 test này. Nguyên văn lựa chọn ngày 28/12/2026 02:33, cho câu "Cho sửa 22 test cũ theo luật ba nhịp đi?": "Sửa cả 22 test". Nội dung đi kèm: "18 test: thêm địa điểm mẫu, chỉ đổi kết quả mong đợi khi hết cách. 4 test: đổi theo phiếu. Ghi từng thay đổi vào nhật ký."

Chỉ đổi dữ liệu hoặc cách chọn phương án, kỳ vọng giữ nguyên (10 test):

| Test | Dữ liệu cũ → mới | Lý do |
|---|---|---|
| `PlanPipelineDiversityTest.tc8b_…` | Lần hai {01,02} {01,04} {05,06} → {01,02,04,06} {01,02,04} {05,06} | Đủ 4, 3, 2 nơi; hai phương án đầu vẫn quá giống |
| `PlanPipelineEvalTest.evalDiversity_…` | `eval-diversity.json`: lần một 3 → 4 nơi; lần hai 2, 2, 3 → 4, 3, 2 nơi | Đủ ba nhịp |
| `PlanPipelineEvalTest.evalRegenerate_aiFollowsV5_…` | `eval-regenerate.json`: thêm 4 nơi tự khai …0211 → …0214 | 8, 6, 5 nơi tính cả nơi giữ lại |
| `PlanPipelineEvalTest.evalRegenerate_duplicateAndForeignIdsRejected_…` | `eval-foreign-id.json`: phương án 1 ngày 2 thêm …0206 | Phương án 1 đủ 5 nơi cho `balanced` |
| `PlanPipelineRepeatTest.droppingWouldEqualAnotherOption_…` | Cả hai phương án thêm …0205 ở ngày 1 | Phương án 1 đủ 5 nơi; bỏ lần lặp vẫn làm hai phương án trùng nhau |
| `PlanPipelineRepeatTest.extraMakesOptionsTooSimilar_…` | Phương án 2 {02,04,05} → {01,02,04,05,06} | Đủ 5 nơi, vẫn khác phương án 1 đúng 2 nơi |
| `PlanPipelineDiningTest.tc10_tc11_…` | Khu tây thêm …0205, cùng chỗ …0201 | Phương án khu tây đủ 3 nơi, quãng đường tới quán không đổi |
| `PlanPipelineCatalogTest.placeMakingOptionsTooSimilar_…` | 1 → 2 ngày, thêm …0211, …0212 | Ngày 1 giữ nguyên; phương án 1 đủ 7 nơi cho `packed` nên được 4 nơi mỗi ngày |
| `PlanPipelineDayEndTest.midDayFillOfEveryOption…` | 1 → 2 ngày, ngày 2 có 4 và 3 nơi tự khai | Ngày 1 giữ nguyên; đủ `packed`, `balanced` |
| `PlanOptionSnapshotFactoryTest.snapshot_…` | Lấy phương án hạng 1 → lấy phương án bắt đầu bằng …0201 | Hạng đổi theo số nơi của phương án khác |

Kỳ vọng chép lại theo dữ liệu mới, ý kiểm không đổi (3 test, `PlanPipelineDiversityTest`):

| Test | Cũ → mới |
|---|---|
| `tc5_…`, `tc6_…`, `tc6c_…` | Trả đúng ba bộ của `DIVERSE`: {01,02} {04,05} {01,05,06} → {01,02,04,06} {01,02,05} {04,05}. `tc5` còn so `previousOptions` với `SAME`: thêm …0206 vào cả ba |

Đổi kỳ vọng (9 test):

| Test | Cũ → mới | Lý do |
|---|---|---|
| `PlanPipelineDiversityTest`: `tc6b_…`, `tc7_secondCallFails_…`, `tc7_secondCallMalformed_…`, `tc8_…`, `tc9_…`, `secondNotBetter_…` | Mọi phương án cùng bộ {01,02,04} → ba phương án có 4, 3, 2 nơi, đều nằm trong {01,02,04,06}, phương án đầy là đúng bộ đó | Ba nhịp có số nơi khác nhau nên không thể cùng một bộ. …0205 chỉ có ở lần gọi hai, nên vẫn phân biệt được đang trả lần gọi nào |
| `MockPlannerModelTest.default_threeOptions_…` | Phương án 3 ngày 2: 06, 01, 02 → 05, 06 | Phương án 3 có 2 nơi mỗi ngày |
| `MockPlannerModelTest.retained_placeNeverPicked_…` (đổi đuôi tên `TakesTwo` → `TakesOneLess`) | Mỗi phương án 2 nơi ngày 1, 3 nơi ngày 2 → ngày 1: 3, 2, 1; ngày 2: 2, 3, 2 | 4, 3, 2 trừ 1 nơi giữ lại; phương án 1 chỉ còn 2 nơi chưa dùng cho ngày 2 |
| `MockPlannerModelTest.dayWithThreeRetained_…` (đổi đuôi tên `allSessionsEmpty` → `onlyDensestOptionTakesOne`) | Ngày có 3 nơi giữ lại: trống, ngày kia 3 nơi → 1, 0, 0 và 2, 2, 2 | 4 − 3 = 1; 3 nơi còn lại chia cho 2 ngày |

- **Kiểm test không bị yếu đi:** cố ý phá 6 luật trong code (lấp cuối ngày trước giữa ngày, bỏ luật quá giống, bỏ chặn trùng phương án khi bỏ lặp, luôn lấy lần gọi hai, luôn lấy lần gọi đầu, bỏ giới hạn 20 giây). Lần nào cũng có test vừa sửa đỏ. Đã khôi phục code.
- **Tự soát với phiếu:** AC-T138-1 → 7 đều có test. Khác §12: không sửa cách dựng `GeneratedOption` trong `PlanOptionSnapshotFactoryTest` vì test lấy phương án từ pipeline; thêm `PipelineFixtures.placeServicePlus` cùng các lớp test, fixture trong bảng trên theo lựa chọn của Bình. Độ phủ `OptionPace` 100% dòng, `PaceSelector` 70/71 dòng (đo bằng jacoco tạm, dự án không cài).
- **Bằng chứng DoD:** `./gradlew clean build`: đạt, 1609 test, 0 đỏ, 0 bỏ qua. EVAL-02, EVAL-03 đạt 100%. Chưa chạy với AI thật, tuyến Vietmap hay staging.

## Sửa sau khi soát code, 28/12/2026
Agent `reviewer` soát PR 149, tìm ra: ngày có chặng liên tỉnh dài hơn cả khung giờ vẫn có trần 1/1/1 dù không xếp được nơi nào. Mức tối thiểu vì thế cao hơn thực tế, chuyến 2 ngày đi tàu 923 phút chỉ còn một phương án `relaxed`.

- Bình chốt 17:03, chọn "Sửa cả 5 rồi push": "Sửa code, phiếu 138, 144 và 1 test (1/1/1 thành 0/0/0)". Luật mới ở TASK-138 §6.1 còn chờ Sang duyệt.
- `OptionPace`: không còn giờ sau chặng liên tỉnh ⇒ trần 0. Hoạt động giữ lại vẫn được giữ.
- Test mới: `tc01b_…`, `tc16_trainLongerThanDay_…`; đỏ trước khi sửa.

| Test cũ đã đổi | Cũ | Mới |
|---|---|---|
| `OptionPaceTest.legLongerThanWindow_countsAsUnderTwoHours`, nay là `legLongerThanWindow_zero` | 1/1/1 | 0/0/0 |

Chưa làm, để sau: cách gắn nhịp có thể bỏ một phương án dùng được khi phương án đứng trước có ngày quá ít nơi (cần đổi FR-T138-4); ngày còn dưới 2 giờ mà không nơi nào vừa vẫn tính vào mức tối thiểu; test pipeline so giờ sau khi cắt.
