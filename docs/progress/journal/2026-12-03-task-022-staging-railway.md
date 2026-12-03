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
- Sau review của Bình (03/12/2026, 4 điểm trên PR #34):
  1. `gradlew` trong Git là mode 100644 ⇒ build từ checkout sạch (Railway) không chạy được; build local trên Windows không lộ lỗi vì Docker Desktop đánh dấu mọi file là chạy được. Sửa: `RUN chmod +x gradlew` trong Dockerfile; kiểm bằng `git archive HEAD | docker build -` (giữ mode của Git).
  2. README hướng dẫn đặt khoá Firebase trong `src/main/resources/` ⇒ có thể bị đóng gói vào `app.jar`. Sửa: `.dockerignore` loại `**/*service-account*.json`, `**/*firebase-adminsdk*.json`; README và `.env.example` chuyển sang `secrets/` + `FIREBASE_CONFIG_PATH=file:./secrets/…`.
  3. Railway đã bỏ Config as Code, service mới không dùng `railway.json` (tài liệu Railway đọc 03/12/2026, hạn chót 2027-01-01 cho service cũ). Sửa: xoá `railway.json` (lệch §12), runbook đặt Healthcheck Path và Restart Policy trong Service Settings, kiểm ở deployment đầu tiên.
  4. Smoke test chưa có trong repo và chưa đi qua lập lịch. Sửa: đưa `postman/` vào repo (không có token thật), thêm thư mục "Lập lịch (SP-01)": tạo chuyến đi, tạo job, chờ `succeeded`, lấy phương án, chọn, mở lịch trình, xoá chuyến đi.
- Chốt AC-T022-4 và AC-T022-5 trên Railway staging (Bình chạy và xác minh, 03/12/2026):
  - PR #34 merge vào `main` tại `8198c5e`; Railway tự build `Dockerfile` từ `main`, bắt đầu deploy 17:47 ICT.
  - AC-T022-4 đạt: Flyway áp đủ 9 migration lên CSDL trống, deployment chuyển Active sau khi healthcheck `/healthz` qua; `GET https://travel-backend-staging-50a365ac.up.railway.app/healthz` ⇒ 200. `GET /api/app/v1/account/me` ⇒ 401 khi thiếu token và khi dùng token mock (`INTEGRATION_IDENTITY=real`).
  - AC-T022-5 đạt: newman với tài khoản thử Firebase `ai-planner-g14` ⇒ 21 request, 38 kiểm tra, 0 lỗi; riêng thư mục "Lập lịch (SP-01)" ⇒ 8 lượt gọi, 11 kiểm tra, 0 lỗi.
  - Staging vẫn dùng AI mock và địa điểm mock (`INTEGRATION_AI=mock`, `INTEGRATION_PLACES=mock`).
  - Thông tin dự án điền vào `docs/deploy/staging-railway.md`: vùng Southeast Asia, Singapore (`asia-southeast1-eqsg3a`), gói Trial, tên miền `https://travel-backend-staging-50a365ac.up.railway.app`; `postman/staging.postman_environment.json` trỏ `baseUrl` về tên miền này. Dòng deploy đầu tiên ghi ở `docs/progress/DEPLOYS.md`.
  - TASK-022 xong toàn bộ AC.
