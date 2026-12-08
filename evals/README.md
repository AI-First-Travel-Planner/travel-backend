# evals/

Bộ đánh giá AI của afp-backend (rule 07).

| Eval | Loại | Chạy | Nơi |
|---|---|---|---|
| EVAL-02 | Tất định — mọi phương án `valid` qua bộ kiểm không vi phạm | `./gradlew test --tests 'com.aitravelplanner.planner.application.PlanPipelineEvalTest'` (cũng chạy trong `./gradlew test`, CI) | `src/test/.../PlanPipelineEvalTest.java` |
| EVAL-03 | Tất định — ID ngoài danh sách ứng viên bị loại, có lý do | như trên | như trên |
| EVAL-04 | Tất định — chuyến Hà Nội 2 ngày trên `data/places/ha_noi.json`: 3 nơi ở, mỗi ngày 3 nơi ăn của Hà Nội, hai ngày không trùng quán (TASK-028) | `./gradlew test --tests 'com.aitravelplanner.planner.domain.StayChoicesEvalTest'` (cũng chạy trong `./gradlew test`, CI) | `src/test/.../StayChoicesEvalTest.java` |
| EVAL-01 | Người chấm — bộ 20 chuyến mẫu FL-33 | chưa có (cần bản AI thật, ADR-E03) | — |

## fixtures/

Đầu ra AI cố định theo schema `PlannerResponse` (`TASK-011` §5.2), dùng thay lời gọi AI trong eval.

- `planner/eval-foreign-id.json` — chuyến 2 ngày Đà Nẵng (địa điểm mock TASK-008), có ID lạ và cờ hợp lệ AI tự báo.
- `planner/eval-regenerate.json` — chuyến tạo lại 2 ngày Đà Nẵng, giữ lại `…0e0201` ngày 1 09:00–09:45; đầu ra làm đúng prompt v5 (không chọn lại địa điểm giữ lại, 3 phương án khác nhau). TASK-024.

Thêm fixture: một file một kịch bản, ghi mục đích ở `_comment`, dùng ID của `MockPlaceSource` (`01900000-0000-7000-8000-0000000e{DD}{SS}`).
