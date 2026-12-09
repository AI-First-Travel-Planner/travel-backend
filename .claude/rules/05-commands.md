# 05-commands.md — Lệnh chuẩn afp-backend

> ✅ ADR-E02 đã `Accepted` (Sang duyệt 26/10/2026). Các dòng đã điền dùng công cụ có sẵn trong repo (`build.gradle`, `docker-compose.yml`, README); **chưa chạy thử** vì máy chưa có JDK 21 (journal 26/10). Dòng `<điền>` = chưa có công cụ.
> Agent dùng **đúng** các lệnh dưới đây; lệnh chưa có ⇒ hỏi, không tự đoán. Windows PowerShell: thay `./gradlew` bằng `.\gradlew.bat`.

| Việc | Lệnh |
|---|---|
| Cài đặt | `.env.example` → `.env`, rồi `docker compose up -d` (Postgres + PostGIS, pgAdmin, Mailpit, Firebase Auth Emulator) |
| Chạy local | `./gradlew bootRun` (cần JDK 21) |
| Test toàn bộ | `./gradlew test` |
| Test một file / watch | `./gradlew test --tests '<lớp hoặc phương thức>'` · watch: `./gradlew test --continuous` |
| Lint · kiểm kiểu | kiểm kiểu: `./gradlew compileJava compileTestJava` · lint: `<điền>` (chưa có Checkstyle/Spotless — thêm cần duyệt, hard rule #5) |
| Build | `./gradlew build` |
| Migration tạo / áp / trạng thái | tạo: thêm `src/main/resources/db/migration/V{n}__{mô_tả}.sql` (forward-only) · áp: tự chạy khi `bootRun` và khi test (`spring.flyway.enabled: true`) · trạng thái: `<điền>` (chưa cấu hình plugin Flyway cho Gradle) |
| Chạy eval AI | tất định: `./gradlew test` (EVAL-02..04) · EVAL-01: `EVAL_TOKEN=<ID token> node evals/eval-01/run.mjs --runs 3` (gọi staging, Gemini thật; xem `evals/README.md`) |
| Dữ liệu địa điểm: kiểm · nạp | `./gradlew bootRun --args="--app.places.command=validate --app.places.file=data/places/<code>.json --server.port=0"` · thay `validate` bằng `load` để ghi (TASK-020; chỉ chạy `load` lúc máy chủ không có người dùng) |
| Bảng chặng liên tỉnh: kiểm · nạp | `./gradlew bootRun --args="--app.intercity.command=validate --app.intercity.file=data/intercity/intercity-legs.json --server.port=0"` · thay `validate` bằng `load` để ghi; dòng ô tô chỉ tính khi `INTEGRATION_ROUTES` khác `mock` (TASK-035) |
| Build image · chạy thử container | `docker build -t travel-backend .` · `docker run --rm -p 8080:8080 --env-file .env -e POSTGRES_HOST=host.docker.internal travel-backend` (khoá Firebase qua `FIREBASE_SERVICE_ACCOUNT_B64`) |
| Deploy staging | merge vào `main` ⇒ Railway tự build, deploy khi `/healthz` 200 · về bản cũ: Redeploy trong Railway (`docs/deploy/staging-railway.md`) |
| Kiểm staging | `npx newman run postman/travel-backend.postman_collection.json -e postman/staging.postman_environment.json --env-var token=<ID token>` |
| Kiểm tra sức khoẻ | `GET /healthz` → 200 |
| Va chạm file giữa task | `bash .claude/skills/_shared/task-collision.sh <NHOM_VIEC> [TASK-NNN]` |
