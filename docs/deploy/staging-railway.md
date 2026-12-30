# Staging trên Railway

> TASK-022 · ADR-E02 Decision 4 (sửa 03/12/2026) · ADR-E10. GĐ1 chỉ có staging, không dựng prod.
> Luồng thử: backend chạy trên Railway, App bản `staging` (Firebase App Distribution) gọi vào URL Railway.

## Thành phần

| Dịch vụ Railway | Nguồn | Ghi chú |
|---|---|---|
| `postgis` | image `postgis/postgis:16-3.4` | DB/user `travel_staging`, volume gắn `/var/lib/postgresql/data`, `PGDATA=/var/lib/postgresql/data/pgdata`, **không** bật public networking |
| `travel-backend` | repo GitHub `travel-backend`, nhánh `main` | Build bằng `Dockerfile` ở gốc repo, một replica; health check và restart policy đặt trong Service Settings |

Dự án Railway: `travel-staging`, môi trường `staging`. Vùng, gói, tên miền: bảng "Thông tin dự án" bên dưới.

## Dựng dịch vụ backend (làm một lần)

1. Trong dự án `travel-staging` → **Create** → **GitHub Repo** → chọn `travel-backend`. Railway thấy `Dockerfile` ở gốc repo thì build bằng Dockerfile.
2. **Settings** của dịch vụ:
   - Source → Branch: `main` (mỗi commit vào `main` tự build và deploy).
   - Deploy → **Healthcheck Path**: `/healthz`. Thời gian chờ để mặc định 300 giây (đổi được bằng biến `RAILWAY_HEALTHCHECK_TIMEOUT_SEC`).
   - Deploy → **Restart Policy**: `On Failure`.
   - Repo không có `railway.json`: Railway đã bỏ Config as Code, service mới không dùng được (tài liệu Railway "Config as Code", đọc 03/12/2026). Thay thế là Railway IaC (`.railway/railway.ts`), chưa dùng ở staging này.
   - Deploy → Replicas: **1**. Không tăng: job lập lịch chạy trong tiến trình, `PlanJobRecovery` đánh lỗi job dở khi khởi động.
   - Networking → **Generate Domain** (cổng do Railway cấp qua `PORT`, script khởi động tự chuyển sang `SERVER_PORT`).
3. **Variables** của dịch vụ backend (Raw Editor). `${{postgis.…}}` là biến tham chiếu sang dịch vụ CSDL; tên dịch vụ phải đúng `postgis`.

```
APP_BASE_URL=https://${{RAILWAY_PUBLIC_DOMAIN}}
POSTGRES_HOST=${{postgis.RAILWAY_PRIVATE_DOMAIN}}
POSTGRES_PORT=5432
POSTGRES_DB=${{postgis.POSTGRES_DB}}
POSTGRES_USER=${{postgis.POSTGRES_USER}}
POSTGRES_PASSWORD=${{postgis.POSTGRES_PASSWORD}}
INTEGRATION_IDENTITY=real
FIREBASE_PROJECT_ID=ai-planner-g14
FIREBASE_SERVICE_ACCOUNT_B64=<dán chuỗi base64, xem dưới>
INTEGRATION_AI=mock
GEMINI_API_KEY=
INTEGRATION_PLACES=mock
MAIL_HOST=localhost
MAIL_PORT=1025
MAIL_USERNAME=unused
MAIL_PASSWORD=unused
APP_LEGAL_TERMS_VERSION=mock-1
APP_LEGAL_TERMS_URL=https://example.invalid/terms
APP_LEGAL_PRIVACY_URL=https://example.invalid/privacy
WEB_BASE_URL=https://${{RAILWAY_PUBLIC_DOMAIN}}
ANDROID_PACKAGE=vn.travelconnect.app.staging
APP_DOWNLOAD_URL=<link mời của Firebase App Distribution>
```

   - Không đặt `SERVER_PORT`, `FIREBASE_CONFIG_PATH`, `FIREBASE_AUTH_EMULATOR_HOST`, `SPRING_PROFILES_ACTIVE`.
   - `WEB_BASE_URL` là gốc của link chia sẻ chuyến. Thiếu thì `linkUrl` trỏ `localhost`. Đổi tên miền thì link đã gửi không mở được nữa.
   - `APP_DOWNLOAD_URL` trống thì trang chờ ẩn nút "Tải ứng dụng" (TASK-207).
   - `MAIL_*` là giá trị giả: dịch vụ email chưa chốt (ADR-E06), staging không gửi thư.
   - `INTEGRATION_PLACES` đổi sang `real` chỉ sau TASK-021 và khi đã nạp dữ liệu Hà Nội; lúc đổi phải xoá dữ liệu chuyến đi trên staging (TASK-021 §6).

4. Lấy chuỗi `FIREBASE_SERVICE_ACCOUNT_B64` từ file khoá service account của dự án `ai-planner-g14` (file đang dùng ở local trong `secrets/`). Chép thẳng vào clipboard, không in ra màn hình:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("secrets\firebase-service-account.json")) | Set-Clipboard
```

   Dán vào biến rồi chép một thứ khác vào clipboard để xoá.

5. **Deploy**. Sau deployment đầu tiên, mở tab Deployments xem bản đó có bước healthcheck `/healthz` và chỉ chuyển sang Active sau khi qua; nếu không thấy, kiểm lại hai mục Healthcheck Path và Restart Policy ở bước 2. Log đúng có dòng Flyway `Successfully applied 9 migrations` (lần đầu, CSDL trống) và `Started TravelBackendApplication`. Railway chỉ chuyển sang bản mới khi `/healthz` trả 200; bản lỗi thì bản cũ vẫn chạy.

## Kiểm sau mỗi lần deploy

```powershell
curl.exe -s -o NUL -w "%{http_code}" https://travel-backend-staging-50a365ac.up.railway.app/healthz
```

Phải trả 200. Sau đó chạy bộ Postman (mục dưới) và ghi một dòng vào `docs/progress/DEPLOYS.md`.

### Bộ Postman trên staging

Staging dùng Firebase thật nên token `mock:*` bị từ chối (`401`). Cần một ID token thật của tài khoản thử trong `ai-planner-g14`:

- Lấy từ App bản staging (đăng nhập rồi đọc token ở log debug), hoặc
- Nếu dự án bật đăng nhập email/mật khẩu: gọi `accounts:signInWithPassword` với Web API key của dự án, lấy trường `idToken`.

ID token sống một giờ. Không lưu token vào file trong repo; truyền bằng dòng lệnh:

```powershell
npx newman run postman/travel-backend.postman_collection.json -e postman/staging.postman_environment.json --env-var "baseUrl=https://travel-backend-staging-50a365ac.up.railway.app" --env-var "token=<ID token>"
```

Tài khoản thử dùng chung danh sách người dùng Firebase với máy local (cùng dự án), nhưng dữ liệu CSDL tách riêng.

## Vận hành

- **Deploy lại / về bản cũ:** tab Deployments → chọn bản cũ → **Redeploy**. Migration là forward-only: bản cũ hơn một migration vẫn chạy được nếu migration mới chỉ thêm; nếu không, sửa tiến bằng commit mới.
- **Mỗi lần deploy** khởi động lại tiến trình ⇒ job lập lịch đang chạy thành `failed PLANNER_INTERNAL_ERROR`, App cho tạo lại.
- **Sao lưu:** không làm. Dữ liệu staging là dữ liệu thử, mất được.
- **Xem CSDL:** không mở cổng ra ngoài. Dùng `railway connect postgis` (Railway CLI) khi cần.
- **Đổi khoá Firebase:** tạo khoá mới trong Firebase Console, cập nhật biến, deploy lại, rồi xoá khoá cũ trong Console.

## Thông tin dự án

| Mục | Giá trị |
|---|---|
| Dự án / môi trường | `travel-staging` / `staging` |
| Vùng | Southeast Asia, Singapore (`asia-southeast1-eqsg3a`) |
| Gói | Trial (30 ngày hoặc 5 USD); hết Trial thì chọn gói trả phí, cập nhật dòng này |
| Tên miền backend | https://travel-backend-staging-50a365ac.up.railway.app |
| Firebase | `ai-planner-g14` |
