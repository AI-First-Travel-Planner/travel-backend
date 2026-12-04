# 2026-12-05 · TASK-024 · Tạo lại lịch trình, AI biết hoạt động giữ lại (CH-023 2/2)

- Spec: FRS TASK-024 (travel-spec `1f040b0`, PR travel-spec #39), ghim ở commit `chore(specs)` đầu nhánh. Không đổi contract: `itinerary-api.md` v0.4 §3.11 cột Gửi đã có "hoạt động cố định/sửa tay khi tạo lại".
- Nhánh: `backend/feat/task-024-regenerate-ai`, cắt từ `main` `ab7fd66` (sau khi TASK-023, PR #40, merge).
- Ghi nhận: Bình duyệt phiếu 05/12/2026 ("ok"). Prompt v5 dựa trên v3 theo quyết định 02/12/2026 (v1, v2, v4 chỉ là vết thử). Không treo luật nào.
- Việc đã làm:
  - `PlannerModel.PlannerRequest` thêm field cuối `retained` (`Retained(dayIndex, date, placeId, startTime, endTime)`, giờ gửi dạng `HH:mm`); hàm dựng 11 tham số giữ cho chỗ gọi cũ, `retained = []`.
  - `PlanPipeline.request()` điền `retained` từ `PlanningInput.retained()` sau bước chia ngày: `dayIndex` theo ngày lịch trên chuyến đi hiện tại, sắp theo ngày rồi giờ bắt đầu. Không gửi cờ, id hoạt động, id lịch trình.
  - `prompts/plan-options.v5.md` (commit `spec(prompt)`): v3 + ý nghĩa `retained`; không chọn lại địa điểm giữ lại; chỉ chọn vừa khoảng trống; hoạt động giữ lại tính vào số 2–4 địa điểm mỗi ngày; quy tắc độ khác nhau không đếm địa điểm giữ lại. Schema đầu ra giữ nguyên.
  - `GeminiPlannerModel.PROMPT` = v5. `MockPlannerModel` bỏ địa điểm giữ lại, ngày có `r` hoạt động giữ lại chọn tối đa `max(0, 3 − r)`.
  - Fixture `evals/fixtures/planner/eval-regenerate.json`; `evals/README.md`, `prompts/README.md` cập nhật.
  - `PipelineFixtures.java` có trong §12 của phiếu nhưng không cần sửa (đã có `retained(...)` từ TASK-023).
- Đổi kỳ vọng test có phiếu (TASK-024 §10): bộ field gửi AI 11 → 12 (`GeminiPlannerModelTest`, và `PlanPipelineEvalTest.requestToAi_hasNoPersonalOrAccountData` cùng ghim bộ field theo FR-T024-1), `prompt=v3` → `v5`, `version = v3` → `v5`. Viết trong `test(TASK-024)` đỏ trước.
- Sửa cho xanh: TC-4 đỏ vì Jackson ghi `LocalTime` thành `09:00:00`; phiếu §5 ghi `HH:mm` ⇒ thêm `@JsonFormat(pattern = "HH:mm")` cho `Retained`. Không đổi giá trị kỳ vọng. `Day.windowStart/End` vẫn ghi `HH:mm:ss` như trước (ngoài phạm vi).
- Rà giao dịch: không thêm lần ghi CSDL, không đổi job nền; chỉ đổi dữ liệu gửi AI và mock.
- Thứ tự: `chore(specs)` → `test(TASK-024)` (đỏ: chưa biên dịch được vì chưa có `Retained`; TC-11 đỏ với mock cũ vì chọn lại địa điểm giữ lại) → `spec(prompt)` → `feat(TASK-024)`.
- Bằng chứng: `./gradlew build` xanh: 70 suite, 572 test, 0 lỗi, 0 bỏ qua.
- Review (`/code-review` medium), 3 nit:
  - Giờ hoạt động giữ lại gửi `HH:mm` sẽ cắt giây: giữ nguyên — giờ hoạt động theo contract là `HH:mm` (sửa tay, chọn phương án), không có giây.
  - Mock không tính giờ trống: thêm một câu vào Javadoc của `MockPlannerModel`; TC-11 chỉ đo việc lọc trùng (A-T024-2).
  - `promptFile_pinsModel` chỉ đọc front-matter, không so với `application.yaml`: giữ nguyên — đổi mã mô hình đã buộc làm file prompt version mới (`prompts/README.md`).
- Lượt gọi Gemini thật (chạy tay 05/12/2026, `gemini-3.5-flash-lite`, prompt v5, địa điểm mock, gọi thẳng pipeline không qua job; "không biết" = cùng prompt v5 nhưng gửi `retained = []`, tương đương hành vi TASK-023):

  | Ca | AI biết hoạt động giữ lại | AI không biết |
  |---|---|---|
  | A · Đà Nẵng 2 ngày, giữ `0201` ngày 1 09:00–09:45 và `0204` ngày 2 14:00–15:30 | 3/3 lượt: 3 phương án → 3 hợp lệ, 0 địa điểm bị loại, 9–10 hoạt động AI chọn, 6,4–9,0 giây | 3 lượt: 2–3 phương án hợp lệ, 4–6 địa điểm bị loại `DUPLICATE_RETAINED`, 6 hoạt động AI chọn, 2,7–3,8 giây |
  | B · [Hội An, Đà Nẵng] 4 ngày, giữ `0201` ngày 3 14:00–14:45 | 2 lượt: 3 → 3 hợp lệ, 0 bị loại, 26–27 hoạt động, 6,0 giây · 1 lượt `PLANNER_AI_UNAVAILABLE` (Gemini lỗi, như TASK-018) | 3/3 lượt: 3 → 3 hợp lệ, 3 bị loại `DUPLICATE_RETAINED`, 27 hoạt động |

  Mục tiêu phiếu (0 địa điểm bị loại `DUPLICATE_RETAINED` trên các lượt hoàn tất) đạt 5/5. Ca A: mất phương án vì trùng không còn, hoạt động AI chọn tăng từ 6 lên 9–10. Thời gian gọi tăng (≤ 9 giây), vẫn dưới 25 giây/lần.
- Còn lại: `registry.md` dòng `POST …/plan-jobs` bỏ ghi chú "`regenerate` chưa có" ở PR travel-spec riêng; cảnh báo chồng giờ giữa hai hoạt động giữ lại để phiếu sửa tay F-GD1-28.
