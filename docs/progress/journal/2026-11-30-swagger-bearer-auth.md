# 2026-11-30 · chore(api-docs) · Bearer auth trên Swagger UI
- Việc đã làm: thêm `common/api/OpenApiConfig` khai báo Bearer scheme `bearerAuth` cho toàn bộ OpenAPI (Swagger UI có nút "Authorize"; chế độ mock nhập `mock:user-a`…). Thêm `account/api/AccountOpenApiConfig` ẩn tham số `@CurrentAccount` (`AccountRef`) khỏi tài liệu. Test `OpenApiDocsTest`.
- Quyết định nhỏ: Binh chốt làm để test API thủ công trên Swagger. Chỉ đổi tài liệu OpenAPI, không đổi quyền truy cập (`SecurityConfig` giữ nguyên), không thêm dependency (springdoc đã có sẵn). `/account/legal`, `/healthz` vẫn công khai dù Swagger hiện ổ khoá chung.
- Vướng / chuyển BLOCKERS: không.
- Bằng chứng DoD: build/test chạy ở CI của PR (môi trường soạn không tải được dependency Gradle, không có Docker cho Testcontainers).
