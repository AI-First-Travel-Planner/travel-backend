# 2026-12-28 · TASK-138 · Chia phương án thành ba nhịp đi

- **Trạng thái: chưa xong.** Code và test mới xong, 22 test có sẵn đang đỏ, chờ Bình quyết theo hard rule #3. Commit ở máy, chưa push, chưa mở PR.
- **Căn cứ:** CR-015, Bình chốt hướng 27/12/2026. Sang chưa duyệt S1–S5, App chưa ACK CASC-E-038. Số 4 / 3 / 2 và bảng ngày ngắn là phương án đề xuất, khai một chỗ trong `OptionPace`.
- **Việc đã làm:**
  - `OptionPace`: trần số nơi mỗi ngày theo nhịp và theo giờ còn xếp được. `PaceSelector`: dự định nhịp, cắt nơi vượt trần, gắn nhịp theo số nơi thật. Cả hai là hàm thuần.
  - `PlanPipeline`: bỏ nơi lặp → dự định nhịp và cắt → lấp khoảng trống tới trần → kiểm → gắn nhịp → kiểm lại → chi phí, quán ăn. `rank` tính như cũ. Dòng log có nhịp dự định, nhịp thật, số nơi, số nơi bị cắt.
  - `GapFiller`: ba bước lấp không vượt trần của ngày.
  - `MockPlannerModel`: 4, 3, 2 nơi mỗi ngày, không lặp nơi trong một phương án, nơi chưa biết thời lượng chọn cuối.
  - Eval `evalPace_…`, fixture `eval-pace.json`.
- **Q3 (dữ liệu mẫu):** giữ 10 địa điểm mẫu, `defaultMock_threeRankedValidOptions_stagesInOrder` đổi sang chuyến 1 ngày. Đây là mặc định đã báo Bình, Bình chưa trả lời trực tiếp.
- **Đo trên đầu ra AI thật đã lưu** (EVAL-06 v11, hai lượt ngày 27/12, 120 lượt chạy, 6 điểm đến, không gọi AI, không có tuyến đường thật):

| Bù từ danh mục | Đủ 3 nhịp | 2 nhịp | 1 nhịp |
|---|---|---|---|
| Bật | 114 (95%) | 6 | 0 |
| Tắt | 105 (87,5%) | 14 | 1 |

- **Test có sẵn đang đỏ (22), không sửa expected.** Lý do chung: dữ liệu test chỉ có 2–3 nơi mỗi ngày nên không đủ mức tối thiểu của nhịp dày, phương án thừa bị bỏ (AC-T138-5), hoặc ngày đã đủ trần nên không chèn thêm (AC-T138-3).

| Lớp | Test | Vì sao đỏ |
|---|---|---|
| `MockPlannerModelTest` | `default_threeOptions_rotatedFromPositionKMinus1_twoMorningOneAfternoon`, `retained_placeNeverPicked_dayWithOneRetainedTakesTwo`, `dayWithThreeRetained_allSessionsEmpty` | Chờ mỗi ngày đúng 3 nơi; phiếu §12 đổi mock sang 4, 3, 2 |
| `PlanOptionSnapshotFactoryTest` | `snapshot_hasPlanOptionFieldsInContractShape` | Chuyến 2 ngày của mock nay có phương án hạng 1 bắt đầu bằng `…0202`, test chờ `…0201` |
| `PlanPipelineDiversityTest` | `tc5`, `tc6`, `tc6b`, `tc6c`, `tc7` (2 test), `tc8`, `tc8b`, `tc9`, `secondNotBetter_keepsFirst` | 1 ngày, 2–3 nơi mỗi phương án: còn 1–2 phương án |
| `PlanPipelineEvalTest` | `evalDiversity_…`, `evalRegenerate_aiFollowsV5_…`, `evalRegenerate_duplicateAndForeignIdsRejected_…` | Như trên, fixture ít nơi |
| `PlanPipelineRepeatTest` | `droppingWouldEqualAnotherOption_…`, `extraMakesOptionsTooSimilar_…` | 2 ngày, 3–4 nơi: chỉ dựng được `relaxed` |
| `PlanPipelineDiningTest` | `tc10_tc11_…` | 1 ngày, 2 nơi mỗi phương án: chỉ còn 1 phương án |
| `PlanPipelineCatalogTest` | `placeMakingOptionsTooSimilar_skippedForNextOne` | Phương án 1 đã đủ trần 3 nơi, không chèn nơi thứ tư |
| `PlanPipelineDayEndTest` | `midDayFillOfEveryOptionRunsBeforeAnyDayEndFill` | Phương án 2 thành `relaxed`, cắt còn 2 nơi |

- **Vướng:** NFR-AI-04 (EVAL-02, EVAL-03 đạt 100%) chưa đạt khi ba case `evalDiversity_…`, `evalRegenerate_…` còn đỏ.
- **Bằng chứng DoD:** `./gradlew clean build --continue`: 1609 test, 1587 xanh, 22 đỏ như trên. Chưa chạy với AI thật, tuyến Vietmap hay staging.
