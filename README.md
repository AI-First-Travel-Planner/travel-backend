<div align="center">

# AI Travel Planner · Máy chủ

**API, lập lịch bằng AI và dữ liệu địa điểm cho ứng dụng du lịch trong nước**

[![Java](https://img.shields.io/badge/Java-21-E76F00?logo=openjdk&logoColor=white)](build.gradle)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.5.6-6DB33F?logo=springboot&logoColor=white)](build.gradle)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16_·_PostGIS-4169E1?logo=postgresql&logoColor=white)](docker-compose.yml)
[![Hợp đồng API](https://img.shields.io/badge/API-Hợp_đồng-0B5FD3)](https://github.com/AI-First-Travel-Planner/travel-spec/blob/main/afp-ecosystem/api-contracts/registry.md)

[Tổng quan](#tổng-quan) · [Kiến trúc](#kiến-trúc) · [Chạy trên máy](#chạy-trên-máy) · [Dịch vụ ngoài](#dịch-vụ-ngoài) · [Kiểm thử](#kiểm-thử) · [Triển khai](#triển-khai) · [Đóng góp](#đóng-góp)

</div>

---

## Tổng quan

Máy chủ của AI Travel Planner nhận điểm đến, ngày đi, ngân sách và sở thích, rồi tạo tối đa ba phương án lịch trình. Ngoài lập lịch, máy chủ phục vụ tài khoản, chuyến đi nhóm, chi tiêu, cộng đồng, trò chuyện và thông báo.

Ba điểm chính trong thiết kế:

- **AI chỉ chọn địa điểm trong dữ liệu có sẵn.** Thứ tự, giờ giấc, ràng buộc và chi phí do mã tất định tính, nên kiểm thử được.
- **Mọi dịch vụ ngoài có bản giả lập.** Clone về là chạy được, không cần khoá nào.
- **Hợp đồng đi trước.** Đường dẫn, trường dữ liệu và mã lỗi theo hợp đồng trong [travel-spec](https://github.com/AI-First-Travel-Planner/travel-spec), gắn ở đây qua submodule `specs/`.

Kho liên quan: [travel-connect](https://github.com/AI-First-Travel-Planner/travel-connect) (ứng dụng Android) và [travel-spec](https://github.com/AI-First-Travel-Planner/travel-spec) (đặc tả).

## Kiến trúc

Một ứng dụng Spring Boot chia thành các mô-đun nghiệp vụ. Mô-đun `integrations` là nơi duy nhất gọi dịch vụ ngoài.

```mermaid
flowchart LR
    App["Ứng dụng Android"] -- "REST, WebSocket" --> API["Lớp API"]
    API --> Core["Mô-đun nghiệp vụ"]
    Core --> DB[("PostgreSQL<br/>PostGIS")]
    Core --> Int["integrations"]
    Int --> Ext["Gemini · Firebase · Vietmap · Cloudinary"]
```

| Nhóm | Mô-đun |
|---|---|
| Tài khoản và chuyến đi | `account` tài khoản, phiên, hồ sơ · `trip` chuyến đi, điểm đến · `collab` thành viên, lời mời · `expense` chi tiêu |
| Lập kế hoạch | `planner` tạo phương án · `itinerary` lịch đã chọn, sửa, tối ưu · `routing` tuyến đường · `costing` chi phí ước tính · `place` địa điểm · `tour` danh mục tour · `assistant` trợ lý La Cà |
| Cộng đồng và liên lạc | `community` bài đăng, theo dõi, chia sẻ · `chat` tin nhắn · `realtime` WebSocket · `notification` thông báo · `media` ảnh |
| Nền chung | `common` khuôn phản hồi, mã lỗi, chống gửi trùng · `integrations` kết nối dịch vụ ngoài |

```text
travel-backend/
├── src/main/java/com/aitravelplanner/   Mã nguồn theo mô-đun
├── src/main/resources/db/migration/     Migration Flyway
├── prompts/                             Câu lệnh gửi AI, có đánh phiên bản
├── evals/                               Bộ đo chất lượng AI
├── data/                                Dữ liệu điểm đến, địa điểm, chặng liên tỉnh
├── postman/                             Bộ request kiểm API
├── docs/                                Hướng dẫn và sổ ghi
└── specs/                               Đặc tả (submodule, chỉ đọc)
```

## Chạy trên máy

**Cần có:** JDK 21, Docker Desktop, Git.

**1. Lấy mã nguồn kèm đặc tả**

```bash
git clone --recurse-submodules https://github.com/AI-First-Travel-Planner/travel-backend.git
cd travel-backend
```

Đã clone mà thiếu `specs/` thì chạy `git submodule update --init specs`.

**2. Tạo tệp cấu hình**

Chép `.env.example` thành `.env`, rồi điền tên cơ sở dữ liệu, tài khoản và mật khẩu cho PostgreSQL và pgAdmin.

**3. Khởi động**

```bash
docker compose up -d
./gradlew bootRun          # Windows: .\gradlew.bat bootRun
```

Migration tự chạy khi khởi động. Máy chủ sẵn sàng khi `http://localhost:8080/healthz` trả mã 200.

| Địa chỉ | Dùng để |
|---|---|
| `http://localhost:8080/swagger-ui/index.html` | Xem và thử API |
| `http://localhost:5050` | pgAdmin, theo `PGADMIN_PORT` |
| `http://localhost:8025` | Mailpit, xem thư gửi ở máy |
| `localhost:9099` | Firebase Auth Emulator |

Muốn có dữ liệu địa điểm thật trong cơ sở dữ liệu, xem [Nạp dữ liệu](docs/data/NAP-DU-LIEU.md).

## Dịch vụ ngoài

Mặc định mọi biến dưới đây là `mock`. Đổi giá trị trong `.env` để dùng dịch vụ thật.

| Biến | Giá trị bật bản thật | Cần thêm |
|---|---|---|
| `INTEGRATION_IDENTITY` | `real` (Firebase) | `FIREBASE_PROJECT_ID`, `FIREBASE_CONFIG_PATH`, `FIREBASE_WEB_API_KEY`, `PHONE_SIGN_IN_HMAC_KEY` |
| `INTEGRATION_AI` | `real` (Gemini) | `GEMINI_API_KEY` |
| `INTEGRATION_ROUTES` | `vietmap`, hoặc `real` (chỉ Valhalla) | `VIETMAP_API_KEY`, hoặc `VALHALLA_URL` |
| `INTEGRATION_PLACES` | `real` (bảng địa điểm đã nạp) | Dữ liệu từ bước nạp |
| `INTEGRATION_MEDIA` | `cloudinary` | `CLOUDINARY_URL`, `MEDIA_FOLDER` |
| `INTEGRATION_MEDIA_MODERATION` | `cloudinary` | Gói kiểm duyệt của Cloudinary |
| `INTEGRATION_PUSH` | `fcm` | Khoá Firebase có quyền gửi thông báo |

Giải thích từng biến nằm trong [`.env.example`](.env.example).

**Khoá Firebase:** tải ở Firebase Console, mục Project settings, Service accounts. Đặt vào `secrets/firebase-service-account.json` và trỏ `FIREBASE_CONFIG_PATH` tới đó. Không đặt khoá trong `src/main/resources/`, vì tệp ở đó bị đóng gói vào ứng dụng. Không commit khoá hay `.env`.

## Kiểm thử

| Việc | Lệnh |
|---|---|
| Toàn bộ kiểm thử | `./gradlew test` |
| Một lớp hoặc một ca | `./gradlew test --tests '<tên>'` |
| Chỉ biên dịch | `./gradlew compileJava compileTestJava` |
| Đo chất lượng AI | Xem [`evals/README.md`](evals/README.md) |

`./gradlew test` cần Docker đang chạy, vì kiểm thử tích hợp dùng PostgreSQL và PostGIS thật qua Testcontainers. Bộ đo AI gọi Gemini thật và tốn phí, nên được tách riêng.

Kiểm API bằng tay: [bộ Postman](postman/README.md).

## Triển khai

Mỗi lần `main` có thay đổi, Railway dựng image từ [`Dockerfile`](Dockerfile) và chuyển sang bản mới khi `/healthz` trả 200. Các bước chi tiết: [Hướng dẫn triển khai](docs/deploy/staging-railway.md).

Chạy thử image ở máy:

```bash
docker build -t travel-backend .
docker run --rm -p 8080:8080 --env-file .env -e POSTGRES_HOST=host.docker.internal travel-backend
```

Image chạy bằng người dùng không phải root. Trong container, khoá Firebase truyền qua `FIREBASE_SERVICE_ACCOUNT_B64` (nội dung tệp khoá mã hoá base64).

## Đóng góp

- Làm trên nhánh riêng và mở pull request có tiêu đề bắt đầu bằng `(backend)`. Không push thẳng lên `main`.
- Commit theo tiền tố: `test(TASK-NNN)` trước `feat(TASK-NNN)`, `fix(BUG-NNN)`, `chore(...)`, `docs(...)`, `tweak(...)`.
- Mỗi công việc có phiếu ở `specs/afp-backend/docs/specs/tasks/`. Đổi API thì sửa hợp đồng ở travel-spec trước.
- Thêm migration: tạo `V{n}__{mo_ta}.sql` và ghi một dòng vào [`docs/db/MIGRATIONS.md`](docs/db/MIGRATIONS.md). Không sửa migration đã chạy.

Quy tắc đầy đủ: [`CLAUDE.md`](CLAUDE.md).
