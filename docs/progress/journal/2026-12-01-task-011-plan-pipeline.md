# 2026-12-01 · TASK-011 · Pipeline sinh phương án (AI mock)

- Spec: `travel-spec` `9a9785e` (PR travel-spec#26 — FRS TASK-011 sau khi tách, TASK-015 mới; PR travel-spec#25 PRD v2.2 đã merge). Submodule `specs/` ghim ở commit này.
- Nhánh code: `backend/feat/plan-pipeline`, cắt từ `main` (`b94db14`, sau #18, #19).
- Ghi nhận (00-authority §E), Bình chốt 01/12/2026, nguyên văn: "không cần giờ tôi tự chốt luôn miễn không ảnh hưởng đến luồng chung là được" — áp mọi đề xuất đang treo, không đổi contract, không đổi schema ngoài spec:
  - Quyền Backend TL (đã chốt): OQ-22 thử lại AI 1 lần, 25 giây/lần gọi (bản thật), 55 giây/job (TASK-015) · OQ-16 chưa giới hạn số lần tạo · `generation_run` hoãn tới bản AI thật · job khởi động lại dùng `PLANNER_INTERNAL_ERROR`.
  - Quyền Sang (Bình chốt tạm, chờ Sang hậu kiểm; không treo hard rule nào vì đều là quyết-định-tạm đã ghi trong spec): OQ-BE-06 ngày liên tỉnh suy từ chặng `intercity` · OQ-BE-08 gửi xe `unknown` khi dùng xe cá nhân · OQ-BE-03 khoảng đệm 15 phút (`app.planner.unknown-leg-buffer-minutes`) · tạo hôm nay 19:10 không có giờ đi: ngày 1 không được miễn ngày rỗng (theo câu chữ AC-BE-24.4) · CQ-IT-07 cho tạo phương án cả khi ngày đi đã qua · DX-03 chưa có huỷ.
- Thêm ngoài §12 của phiếu: `src/test/java/com/aitravelplanner/planner/application/PipelineFixtures.java` — dữ liệu test dùng chung cho 3 lớp test pipeline (không phải mã chính).
- Sửa test sau commit `test(TASK-011)` (`867ec49`): ca `wrong_destination` dựng trên chuyến 1 điểm đến nên địa điểm Hội An không phải ứng viên (spec §6 ⇒ `unknown_place`). Đổi kịch bản sang chuyến Đà Nẵng → Hội An 3 ngày, giữ nguyên giá trị kỳ vọng — commit `test(TASK-011)` riêng, trước `feat`.
- Bằng chứng DoD: `./gradlew clean build` xanh — 43 suite, 336 test, 0 lỗi (Docker + Testcontainers PostGIS); test riêng TASK-011: `PlanPipelineTest` 12, `PlanPipelineEvalTest` 4 (EVAL-02, EVAL-03), `PlanningInputFactoryTest` 8, `PlaceInputMapperTest` 5, `MockPlannerModelTest` 6, `AiIntegrationConfigTest` 4.
- Không endpoint ⇒ `registry.md` không đổi. Chưa review. Kế tiếp: TASK-015 (job `plan-jobs`, `V6__plan_job.sql`).
