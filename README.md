# 🌍 Travel Backend – AI-First Travel Planner

Máy chủ cho ứng dụng di động lập kế hoạch du lịch: tài khoản, chuyến đi, tạo lịch trình bằng AI có kiểm ràng buộc, chi phí ước tính, dữ liệu địa điểm và tuyến đường cho 6 điểm đến (Hà Nội, Đà Nẵng, Hội An, Đà Lạt, TP.HCM, Vũng Tàu).

Kiến trúc **modular monolith**: một ứng dụng Spring Boot, chia module theo nghiệp vụ. AI chỉ đề xuất địa điểm từ dữ liệu đã cấp; giờ giấc, chi phí, xếp hạng do code tất định quyết.

Spec, contract API, ADR nằm ở repo `travel-spec`, gắn vào đây qua submodule `specs/` (chỉ đọc).

## 1. Công nghệ

| Phần | Dùng |
|---|---|
| Nền | Java 21 (LTS), Spring Boot 3.5.6, Gradle Wrapper |
| Web, bảo mật | Spring Web, Spring Security, Bean Validation, SpringDoc OpenAPI (Swagger UI), Actuator (`GET /healthz`) |
| Dữ liệu | PostgreSQL 16 + PostGIS, Spring Data JPA/Hibernate (+ Hibernate Spatial), Flyway (chỉ đi tiến, `ddl-auto: validate`) |
| Đăng nhập, email | Firebase Authentication (Firebase Admin SDK 9.2.0); thư xác minh, đặt lại mật khẩu do Firebase gửi |
| AI tạo phương án | Google Gemini (`generateContent` qua REST) |
| Tuyến đường | Vietmap Route v4 (xe máy, taxi, ô tô); Valhalla tự dựng hoặc ước lượng (đi bộ); bảng chặng liên tỉnh |
| Test | JUnit 5, Spring Boot Test, Testcontainers (PostGIS thật), MockMvc |

Mọi dịch vụ ngoài đều có bản mock và bật bản thật bằng biến môi trường (mục 6).

## 2. Yêu cầu

- **JDK 21** (Temurin). Gradle toolchain ghim Java 21.
- **Docker Desktop**: chạy PostgreSQL, công cụ phụ trợ local, và Testcontainers khi chạy test.
- **Git**.

## 3. Cài đặt và chạy local

### Bước 1: Clone repo kèm spec

```bash
git clone --recurse-submodules https://github.com/AI-First-Travel-Planner/travel-backend.git
cd travel-backend
```

Đã clone mà thiếu `specs/`: `git submodule update --init specs`.

### Bước 2: File cấu hình

Chép `.env.example` thành `.env`, rồi điền kết nối PostgreSQL (host, port, DB, user, mật khẩu). Ứng dụng tự đọc `.env` (`spring.config.import`). Mặc định mọi dịch vụ ngoài chạy mock, nên chạy được ngay mà không cần khoá nào.

**Khoá Firebase Admin SDK** (chỉ cần khi `INTEGRATION_IDENTITY=real` không dùng emulator):

- [Firebase Console](https://console.firebase.google.com/) → project **TravelPlannerAI** → Project settings → Service accounts → **Generate new private key**.
- Đổi tên thành `firebase-service-account.json`, đặt vào `secrets/` ở gốc repo, rồi trong `.env` đặt `FIREBASE_CONFIG_PATH=file:./secrets/firebase-service-account.json`.
- Không đặt khoá trong `src/main/resources/` (sẽ bị đóng gói vào `app.jar`). Không commit khoá, không commit `.env`.

### Bước 3: Dịch vụ phụ trợ (Docker Compose)

| Service | Vai trò | Địa chỉ |
|---|---|---|
| `postgres` | PostgreSQL 16 + PostGIS | `localhost:${POSTGRES_PORT}` |
| `pgadmin` | Quản trị DB | `http://localhost:${PGADMIN_PORT}` |
| `mailpit` | SMTP giả cho local | SMTP `localhost:1025`, giao diện `http://localhost:8025` |
| `firebase-emulator` | Firebase Auth Emulator (không cần khoá thật) | `localhost:9099` |

```bash
docker compose up -d      # khởi động
docker compose ps         # trạng thái
docker compose logs -f postgres
docker compose down       # dừng
```

### Bước 4: Chạy ứng dụng

```powershell
.\gradlew.bat bootRun     # Windows
```

```bash
./gradlew bootRun         # macOS/Linux (lỗi quyền: chmod +x gradlew)
```

Flyway tự chạy migration khi khởi động. Kiểm tra: `GET http://localhost:8080/healthz` → 200.

## 4. Lệnh thường dùng

| Việc | Lệnh (Windows thay `./gradlew` bằng `.\gradlew.bat`) |
|---|---|
| Test toàn bộ | `./gradlew test` (cần Docker cho Testcontainers) |
| Test một lớp | `./gradlew test --tests '<lớp hoặc phương thức>'` |
| Kiểm kiểu | `./gradlew compileJava compileTestJava` |
| Build | `./gradlew build` |
| Thêm migration | tạo `src/main/resources/db/migration/V{n}__{mo_ta}.sql`, ghi một dòng vào `docs/db/MIGRATIONS.md` |

## 5. Nạp dữ liệu

Các lệnh nạp chạy một lượt rồi thoát; mã 0 là đạt. Tệp sai thì không ghi gì. Chữ tiếng Việt hiện sai trong PowerShell: chạy `$env:JAVA_TOOL_OPTIONS="-Dstdout.encoding=UTF-8"` và `chcp 65001` trước lệnh.

### Địa điểm (`data/places/<code>.json`)

```powershell
.\gradlew.bat bootRun --args="--app.places.command=validate --app.places.file=data/places/ha_noi.json --server.port=0"
```

Thay `validate` bằng `load` để ghi. Chỉ chạy `load` lúc máy chủ không có người dùng. `load` từ chối nếu tệp bỏ địa điểm đang nằm trong lịch trình đã lưu hoặc phương án chờ chọn.

### Ảnh địa điểm (`data/places/photos/<code>.json`)

```powershell
.\gradlew.bat bootRun --args="--app.places.command=validate-photos --app.places.file=data/places/photos/ha_noi.json --server.port=0"
```

Thay `validate-photos` bằng `load-photos` để tải ảnh lên kho rồi ghi CSDL. Chạy sau khi nạp địa điểm, cần `INTEGRATION_MEDIA=cloudinary`, `CLOUDINARY_URL` và `MEDIA_FOLDER` đúng môi trường. Lỗi giữa chừng thì chạy lại, ảnh đã tải được dùng tiếp.

### Ảnh điểm đến (`data/destinations/photos.json`)

```powershell
.\gradlew.bat bootRun --args="--app.destination-photos.command=validate --app.destination-photos.file=data/destinations/photos.json --server.port=0"
```

Một tệp cho cả 6 điểm đến, tối đa 4 ảnh mỗi nơi, ảnh đầu là ảnh đại diện. Thay `validate` bằng `load` để tải ảnh lên kho rồi ghi CSDL; cần các biến kho ảnh như ảnh địa điểm. Ảnh phải ngang và rộng từ 1.200 px. Nơi không có trong tệp sẽ mất ảnh cũ. Không chạy hai lệnh `load` cùng lúc trên một môi trường.

### Bảng chặng liên tỉnh (`data/intercity/intercity-legs.json`)

Thời gian máy bay, tàu, xe khách giữa 6 điểm đến, dùng cho gợi ý thứ tự điểm đến và chặng liên tỉnh trong lịch trình.

```powershell
.\gradlew.bat bootRun --args="--app.intercity.command=validate --app.intercity.file=data/intercity/intercity-legs.json --server.port=0"
```

Thay `validate` bằng `load` để ghi (thay toàn bộ bảng). Khi `INTEGRATION_ROUTES` khác `mock`, lệnh `load` tính thêm dòng ô tô bằng Vietmap (tối đa 30 lượt gọi).

## 6. Dịch vụ ngoài: mock hay thật

| Biến | `mock` (mặc định) | Bản thật | Biến cần thêm |
|---|---|---|---|
| `INTEGRATION_IDENTITY` | token giả (`mock:…`) | `real`: Firebase (emulator nếu có `FIREBASE_AUTH_EMULATOR_HOST`) | `FIREBASE_PROJECT_ID`, `FIREBASE_CONFIG_PATH`, `FIREBASE_WEB_API_KEY` |
| `INTEGRATION_PLACES` | dữ liệu mẫu trong code | `real`: đọc bảng `place*` đã nạp | `PLACES_EXTERNAL_PHOTOS` (mặc định `false`; `true` hiện ảnh Google Maps cho nơi chưa có ảnh, chỉ cho demo nội bộ) |
| `INTEGRATION_AI` | phương án mẫu | `real`: Gemini | `GEMINI_API_KEY` |
| `INTEGRATION_ROUTES` | ước lượng đường chim bay | `vietmap`: Vietmap cho xe, đi bộ dùng Valhalla nếu có cấu hình, không thì ước lượng; `real`: chỉ Valhalla | `VIETMAP_API_KEY`, `VIETMAP_DAILY_LIMIT`, `VALHALLA_URL`, `VALHALLA_DATA_VERSION` |

Danh sách đủ ở `.env.example`.

## 7. Cấu trúc mã nguồn

```
src/main/java/com/aitravelplanner/
├── account       tài khoản, đăng nhập, email xác minh, xoá tài khoản
├── trip          chuyến đi, danh mục điểm đến
├── planner       job tạo phương án, gọi AI, bộ xếp giờ, bộ kiểm ràng buộc, xếp hạng
├── costing       ước tính chi phí
├── place         dữ liệu địa điểm, lệnh nạp
├── routing       tuyến, bản đồ lịch trình, bảng chặng liên tỉnh, gợi ý thứ tự điểm đến
├── itinerary     lịch trình đã chọn, sửa tay, ghim hoạt động
├── integrations  adapter duy nhất tới dịch vụ ngoài (Firebase, Gemini, Vietmap, Valhalla), mỗi adapter có bản mock
└── common        envelope API, mã lỗi, đường dẫn API, idempotency
```

Thư mục khác: `data/` (dữ liệu nạp), `docs/` (journal, ledger migration, hướng dẫn staging), `postman/` (bộ request kiểm API), `prompts/`, `evals/`, `specs/` (submodule spec).

## 8. Tài liệu API

- Swagger UI khi chạy local: `http://localhost:8080/swagger-ui/index.html`.
- Contract chính thức (nguồn đúng duy nhất): `specs/afp-ecosystem/api-contracts/`, trạng thái từng endpoint ở `registry.md`.
- Postman: `postman/` (hướng dẫn trong `postman/README.md`).

## 9. Staging và chạy bằng Docker

Merge vào `main` ⇒ Railway tự build image từ `Dockerfile` và deploy khi `/healthz` trả 200. Chi tiết: `docs/deploy/staging-railway.md`.

Chạy image giống staging ở máy:

```powershell
docker build -t travel-backend .
docker run --rm -p 8080:8080 --env-file .env -e POSTGRES_HOST=host.docker.internal travel-backend
```

Image chạy bằng user không phải root. Khoá Firebase truyền qua `FIREBASE_SERVICE_ACCOUNT_B64` (base64 của file khoá).

## 10. Quy ước đóng góp

- Không push thẳng `main`; mọi thay đổi qua nhánh và PR. Tiêu đề PR bắt đầu bằng `(backend)`.
- Commit theo tiền tố `test(TASK-NNN)` trước `feat(TASK-NNN)`, `fix(BUG-NNN)`, `chore(…)`, `docs(…)`, `tweak(…)`.
- Mỗi task có phiếu ở `specs/afp-backend/docs/specs/tasks/`; PR ghim commit spec qua submodule `specs/`.
- Quy tắc đầy đủ: `CLAUDE.md` và `.claude/rules/`.
