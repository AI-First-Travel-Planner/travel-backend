# 2026-12-03 · TASK-022 · Dựng staging backend trên Railway

- Spec: FRS TASK-022 + ADR-E02 Decision 4, ADR-E10 sửa, DECISIONS 03/12/2026 "GĐ1 không dựng prod" (travel-spec PR #34, merge `538ec2b`); submodule `specs/` ghim `538ec2b`.
- Nhánh: `backend/feat/task-022-staging-railway`, cắt từ `main` (`3976b0a`).
- Quyết định đã có trong phiếu: Railway cho staging (Sang đồng ý); Firebase staging = dự án `ai-planner-g14`, `INTEGRATION_IDENTITY=real` (Bình chốt 03/12/2026); không dựng prod trong GĐ1, luồng thử là backend trên Railway + App bản staging qua Firebase App Distribution (Bình chốt 03/12/2026).
- Việc đã làm:
  - `Dockerfile` hai tầng: JDK 21 build `bootJar` (bỏ test, CI đã chạy), JRE 21 chạy bằng user `app` (uid 10001).
  - `scripts/docker-entrypoint.sh`: `SERVER_PORT` lấy từ `PORT`; `FIREBASE_SERVICE_ACCOUNT_B64` giải mã ra file quyền 600 trong thư mục 700, đặt `FIREBASE_CONFIG_PATH=file:…`, xoá biến base64 khỏi môi trường của Java; base64 hỏng ⇒ dừng với thông báo không chứa khoá.
  - `.dockerignore` loại `.env*`, `secrets/`, `specs/`, `build/`, `docs/`, `postman/`, `src/test/`…
  - `railway.json`: builder Dockerfile, healthcheck `/healthz` 300 giây, khởi động lại khi lỗi tối đa 3 lần.
  - Hướng dẫn `docs/deploy/staging-railway.md` (biến, khoá Firebase, kiểm sau deploy, vận hành), cập nhật `.env.example`, rule 02/05, README, DEPLOYS.
- Thêm ngoài §12: `.gitattributes` giữ LF cho `*.sh` và `Dockerfile` (CRLF làm script khởi động lỗi trong container Linux).
- Lệch §12: `postman/` chưa vào repo (bộ Postman đang để ngoài git trên máy Bình) ⇒ `postman/staging.postman_environment.json` và mục Staging trong `postman/README.md` chỉ có ở máy local, chưa commit.
- Bằng chứng (chạy tay, Docker local):
  - AC-T022-1: `id -u` = 10001; `/app` chỉ có `app.jar`; không có `.env`, `secrets/`, `specs/` trong image.
  - AC-T022-2: CSDL `postgis/postgis:16-3.4` trống ⇒ Flyway chạy 9 migration, `/healthz` 200.
  - AC-T022-3: khoá service account giả (RSA sinh tạm) + `INTEGRATION_IDENTITY=real` ⇒ khởi động xong, `/healthz` 200, `/v1/me` không token ⇒ 401; trong tiến trình Java chỉ còn `FIREBASE_CONFIG_PATH`, không còn biến base64; file khoá `-rw------- app`; log không có `PRIVATE`. Base64 hỏng ⇒ exit 1, thông báo `FIREBASE_SERVICE_ACCOUNT_B64 is not valid base64`.
  - `./gradlew build` xanh: 62 suite, 469 test, 0 lỗi, 0 bỏ qua (không đổi code Java).
- Chưa làm (cần trên Railway, sau khi merge): AC-T022-4 (deploy khi merge `main`), AC-T022-5 (newman với ID token thật), điền vùng, gói, tên miền vào `docs/deploy/staging-railway.md`, dòng đầu tiên trong `DEPLOYS.md`.
