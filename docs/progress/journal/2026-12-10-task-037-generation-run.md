# 2026-12-10 · TASK-037 · Bản ghi chạy AI `generation_run`

## Quyết định

- Ghi nhận: Bình chốt 09/12/2026 làm `generation_run` trước khi chạy nghiệm thu EVAL-01 (không chạy luôn với báo cáo từ script). Không treo luật nào: có phiếu TASK-037, test trước code.

## Việc đã làm

- V16 `generation_run`: một dòng mỗi lần gọi AI (gồm lần thử lại), `job_id → plan_job ON DELETE CASCADE`.
- `PlannerModel.modelId()`, `promptVersion()`; Gemini trả mã đã ghim và version của prompt, mock trả `mock`.
- `PlanPipeline` gom `GenerationRunLog`: lần gọi lỗi có `error`, lần thành công cuối có ID bị loại, vi phạm, độ trễ từng bước; thất bại ⇒ `PlanGenerationException` mang bản ghi.
- `PlanJobRunner` lưu bản ghi khi job xong hoặc thất bại do pipeline; lưu lỗi ⇒ cảnh báo, job giữ kết quả.
- `GenerationRunCleanupJob` xoá dòng quá 30 ngày mỗi giờ.
- `app.build.commit` lấy `RAILWAY_GIT_COMMIT_SHA` (không có ⇒ `unknown`).

## Ghi chú test

- `GenerationRunIT` TC-05: đổi toán tử `latency_ms ? 'total'` thành `jsonb_exists(latency_ms, 'total')` vì JDBC hiểu `?` là tham số. Chỉ đổi cách truy vấn, không đổi giá trị kỳ vọng.
- Toàn bộ: 808 test xanh, `./gradlew build` sạch.
- CI đỏ `PlanPipelineEvalTest.sameInputSameAiOutput_identicalOptions` (local xanh do độ trễ đo được bằng nhau): `PipelineResult` mang thêm bản ghi chạy AI có độ trễ theo đồng hồ. Sửa: `PipelineResult.equals` chỉ so phương án và địa điểm bị loại. Không đổi test.
