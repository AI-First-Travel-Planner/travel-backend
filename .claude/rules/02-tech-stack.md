# Tech Stack Rules — afp-backend

> ✅ **ADR-E02, E05 đã `Accepted` (Sang duyệt 26/10/2026; E05 sửa 08/12/2026 — tuyến bằng Valhalla)**, ADR-E03 `Accepted` 02/12/2026, ADR-E04 `Accepted` 03/12/2026 — phần nền tảng, bản đồ, đăng nhập, dữ liệu địa điểm điền dưới đây. ⏳ Còn chờ ADR-E06 (email, chờ spike) — dòng nào ghi `<điền>` thì chưa thêm package liên quan (hard rule #5).
> TL sở hữu file này. Điền ngay sau khi ADR `Accepted`, cùng PR với ADR.

## Nền tảng
- Ngôn ngữ + phiên bản (ghim): **Java 21 LTS** (Gradle toolchain trong `build.gradle`)
- Framework: **Spring Boot 3.5.6** (ghim trong `build.gradle`), Gradle wrapper; modular monolith một tiến trình, job nền bằng `ThreadPoolTaskExecutor` + bảng `plan_jobs` (ADR-E02 Decision 3)
- Lưu trữ chính: **PostgreSQL 16 + PostGIS** (Spring Data JPA/Hibernate + Hibernate Spatial) · migration: **Flyway** (forward-only; `ddl-auto: validate`, cấm `update`)
- Hạ tầng triển khai: **staging trên Railway** — image từ `Dockerfile` (JRE 21, user không phải root), Postgres `postgis/postgis:16-3.4` mạng riêng, một replica (ADR-E02 Decision 4 sửa 03/12/2026, TASK-022, `docs/deploy/staging-railway.md`) · GĐ1 không dựng prod · môi trường: `dev` · `staging`

## Validation, log, cấu hình
- Validation request: **Bean Validation** (`spring-boot-starter-validation`); đầu ra AI parse vào `record` bằng Jackson rồi kiểm schema
- Log có `correlationId`; **không log** mật khẩu, token, email, vị trí, nội dung prompt có dữ liệu người dùng
- Cấu hình qua biến môi trường; bí mật qua kho bí mật, không commit `.env`

## AI và dịch vụ ngoài (rule 07 + ADR-E07 mock-first)
| Dịch vụ | Nhà cung cấp | Gói/SDK (ghim) | Mock | ADR |
|---|---|---|---|---|
| AI sinh phương án | **Google Gemini** (dòng Flash, gói trả phí); dự phòng OpenAI — chưa dựng | gọi REST `generateContent` bằng HTTP client của Spring, không thêm thư viện; ghim **`gemini-3.5-flash-lite`** (`application.yaml`) | ✅ | E03 |
| Dữ liệu địa điểm | **OSM** (bản trích Geofabrik, ODbL) + nhập tay có nguồn | không gọi dịch vụ lúc chạy, không thêm thư viện; nạp tệp `data/places/<code>.json` bằng lệnh `load` (TASK-020), `real` đọc bảng `place*` (`DbPlaceSource`, TASK-021); `scripts/osm-places.py` chỉ dùng thư viện chuẩn Python | ✅ | E04 |
| Bản đồ / tuyến | Tuyến xe máy, ô tô: **Vietmap Route v4** (gói Trial, ADR-E05 sửa 09/12/2026); đi bộ: **Valhalla tự dựng** trên OSM hoặc ước lượng; bản đồ hiển thị trên App: Mapbox | `GET /api/route/v4`, `POST /route` bằng `RestClient` của Spring, không thêm thư viện; tự ngừng ở `VIETMAP_DAILY_LIMIT` (450) lượt/ngày (TASK-031); Valhalla ảnh ghim digest + bản trích OSM ghi mốc (`VALHALLA_DATA_VERSION`); `route_cache` không hạn (TASK-030) | ✅ | E05 |
| Email | **Firebase Authentication** gửi thư xác minh, đặt lại mật khẩu (`accounts:sendOobCode`, ADR-E06 sửa 09/12/2026, TASK-034) | REST bằng `RestClient` của Spring, không thêm thư viện; khoá `FIREBASE_WEB_API_KEY` | ✅ | E06 |
| Đăng nhập Google | **Firebase Authentication** | `com.google.firebase:firebase-admin:9.2.0`; local dùng Firebase Auth Emulator | — | E06 |
| Đẩy thông báo | **Firebase Cloud Messaging** (ADR-E12 `Proposed`, TASK-069) | `FirebaseMessaging.sendEach` của `firebase-admin` 9.2.0 có sẵn, không thêm thư viện; `INTEGRATION_PUSH=mock\|fcm`, mặc định `mock` tới khi ADR-E12 `Accepted` | ✅ | E12 |
| Kho ảnh | **Cloudinary** (gói Free cho staging; ADR-E11 `Accepted` 21/12/2026, TASK-070); kiểm nội dung: add-on có phí, demo dùng bản giả | REST bằng `RestClient` của Spring, tự ký SHA-256, không thêm thư viện; `INTEGRATION_MEDIA=mock\|cloudinary`, `INTEGRATION_MEDIA_MODERATION=mock\|cloudinary`, khoá `CLOUDINARY_URL`, thư mục `MEDIA_FOLDER`; prod không chạy bản giả | ✅ | E11 |

## Test
- Unit + integration: **JUnit 5 + Spring Boot Test + Testcontainers (PostgreSQL/PostGIS)**; ArchUnit và JaCoCo thêm khi có TASK cần · coverage dòng tối thiểu: **≥70% toàn hệ · ≥85% cho bộ kiểm ràng buộc, bộ xếp giờ, tính chi phí** (DECISIONS 25/10), đo ở CI
- Eval AI: `evals/` (rule 07)

## Dependency đã duyệt
| Package | Pin | Vì sao (1 dòng) | License | Duyệt (ai · ngày) |
|---|---|---|---|---|
| `spring-boot-starter-actuator` | theo Spring Boot BOM 3.5.6 | `/healthz` và metric (ADR-E02 Decision 8) | Apache-2.0 | Sang · 26/10/2026 |
| `spring-boot-starter-websocket` | theo Spring Boot BOM 3.5.6 | WebSocket thuần cho nhắn riêng (ADR-E14, TASK-202) | Apache-2.0 | theo ADR-E14 (PR travel-spec 286) · 31/12/2026 |
| `org.flywaydb:flyway-core`, `flyway-database-postgresql` | theo Spring Boot BOM 3.5.6 | Migration forward-only (ADR-E02 Decision 2) | Apache-2.0 (bản Community) | Sang · 26/10/2026 |
| `org.hibernate.orm:hibernate-spatial` | theo Spring Boot BOM 3.5.6 | Kiểu `geometry`/`geography` cho PostGIS (ADR-E02 Decision 2) | LGPL-2.1 | Sang · 26/10/2026 |
| `spring-boot-testcontainers`, `org.testcontainers:junit-jupiter`, `org.testcontainers:postgresql` | theo Spring Boot BOM 3.5.6 | Test tích hợp với Postgres/PostGIS thật (ADR-E02 Decision 8) | MIT | Sang · 26/10/2026 |
| `com.google.firebase:firebase-admin` | 9.2.0 | Kiểm ID token, quản lý user (ADR-E06); gửi FCM (ADR-E12, TASK-069) | Apache-2.0 | giữ từ khung có sẵn · ADR-E02 Decision 8 |
