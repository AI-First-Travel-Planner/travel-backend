# prompts/

Prompt gửi nhà cung cấp AI (rule 07, FR-AI-04). Thư mục này là nguồn tài nguyên của Gradle: file prompt nằm ở gốc classpath lúc chạy.

- Mỗi prompt một file `<id>.v<N>.md`; front-matter: `id`, `version`, `model` (mã mô hình đã ghim), `evals`.
- Phần sau front-matter là chỉ dẫn hệ thống, gửi nguyên văn. Dữ liệu chuyến đi gửi riêng (JSON), không ghép vào prompt.
- Đổi nội dung hoặc mã mô hình ⇒ file version mới, commit `spec(prompt): …`, chạy lại eval trong front-matter.

| Prompt | Dùng ở | Đầu ra |
|---|---|---|
| `plan-options.v3.md` | `integrations/ai/GeminiPlannerModel` | `PlannerResponse` (TASK-011 §5.2) |
