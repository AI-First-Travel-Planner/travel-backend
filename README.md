# 🌍 Travel Backend – AI-First Travel Planner

Backend độc lập dành cho ứng dụng di động hỗ trợ lập kế hoạch du lịch thông minh, tư vấn điểm đến và đề xuất lịch trình phù hợp với nhu cầu của người dùng.

Dự án được xây dựng theo mô hình **Monolithic Architecture**, sử dụng Java Spring Boot làm nền tảng phát triển backend, PostgreSQL + PostGIS để lưu trữ dữ liệu, và Swagger UI để tài liệu hóa, kiểm thử API.

##  1. Công nghệ sử dụng

* **Java 21 (LTS)**
* **Spring Boot 3.x**
* **Spring Web** (Xây dựng RESTful API)
* **Spring Data JPA & Hibernate** (Thao tác cơ sở dữ liệu)
* **PostgreSQL + PostGIS** (Cơ sở dữ liệu quan hệ và không gian, chạy qua Docker)
* **Flyway** (Migration schema, chỉ đi tiến)
* **Spring Boot Actuator** (`GET /healthz`)
* **Spring Security & Validation** (Bảo mật và kiểm tra dữ liệu đầu vào)
* **SpringDoc OpenAPI (Swagger UI)** (Tài liệu API trực quan)
* **Gradle Wrapper (`gradlew`)** (Quản lý build và dependencies)

##  2. Yêu cầu hệ thống

Trước khi cài đặt và chạy dự án, hãy đảm bảo máy tính đã có các công cụ sau:

- **Java JDK 21 (Temurin):** Môi trường chạy và biên dịch ứng dụng (Gradle toolchain ghim Java 21).
- **Docker Desktop:** Khởi chạy PostgreSQL bằng Docker trên Windows hoặc macOS.
- **Docker Compose:** Quản lý container cơ sở dữ liệu.
- **Git:** Tải mã nguồn từ repository.

##  3. Hướng dẫn cài đặt và chạy dự án

### Bước 1: Clone repository
### Bước 2: Chuẩn bị file cấu hình và Thiết lập Firebase Admin SDK

- `.env.example` → `.env` 

Sau đó kiểm tra và cập nhật thông tin kết nối PostgreSQL, bao gồm:

- Tên database.
- Username.
- Password.
- Host và port.
- Các cấu hình cần thiết khác của ứng dụng.

Thông tin kết nối trong `application.yml` phải khớp với thông tin cấu hình PostgreSQL trong Docker Compose.

**Thiết lập Firebase Admin SDK:**

- Truy cập [Firebase Console](https://console.firebase.google.com/) và đăng nhập bằng tài khoản Google đã được cấp quyền.
- Chọn project **TravelPlannerAI**.
- Vào **Project settings → Service accounts → Firebase Admin SDK**.
- Chọn **Generate new private key** để tải file JSON.
- Đổi tên thành `firebase-service-account.json`, đặt vào thư mục `secrets/` ở gốc repo, rồi trong `.env` đặt `FIREBASE_CONFIG_PATH=file:./secrets/firebase-service-account.json`.
- Không đặt khoá trong `src/main/resources/`: file ở đó bị đóng gói vào `app.jar`.

**Lưu ý:** Không push file `firebase-service-account.json` lên GitHub vì chứa khóa bí mật.

### Bước 3: Khởi động các dịch vụ phụ trợ

Đảm bảo Docker Desktop đang chạy. Compose dựng 4 service chỉ dùng cho môi trường local:

| Service | Vai trò | Địa chỉ |
|---|---|---|
| `postgres` | PostgreSQL 16 + PostGIS | `localhost:${POSTGRES_PORT}` |
| `pgadmin` | Quản trị DB | `http://localhost:${PGADMIN_PORT}` |
| `mailpit` | SMTP giả, xem thư xác minh/đặt lại mật khẩu | SMTP `localhost:1025`, giao diện `http://localhost:8025` |
| `firebase-emulator` | Firebase Auth Emulator (không cần khoá thật) | `localhost:9099` |

App Spring Boot chạy bằng Gradle (bước 4), chưa đóng gói trong Compose. Thực hiện lệnh tại thư mục chứa file `docker-compose.yml`:

Khởi động các service được khai báo trong file Docker Compose.

```bash
docker compose up -d
```

Kiểm tra trạng thái container:

```bash
docker compose ps
```

Xem tất cả container:

```bash
docker ps
```

Xem log PostgreSQL:

```bash
docker compose logs -f postgres
```

Dừng các service

```bash
docker compose down
```

Khởi động lại các service

```bash
docker compose up -d
```

### Bước 4: Khởi động ứng dụng Spring Boot

Chạy lệnh tại thư mục chứa Gradle Wrapper.

**Windows (PowerShell hoặc Command Prompt):**

```powershell
.\gradlew.bat bootRun
```

**macOS/Linux:**

```bash
./gradlew bootRun
```

Lệnh `bootRun` sẽ biên dịch và khởi chạy ứng dụng Spring Boot thông qua Gradle.

Nếu gặp lỗi quyền thực thi trên macOS/Linux:

```bash
chmod +x gradlew
./gradlew bootRun
```

### Nạp dữ liệu địa điểm

Mỗi điểm đến một tệp `data/places/<code>.json` (định dạng: TASK-020 §5). Kiểm tệp và xem độ phủ, không ghi CSDL:

```powershell
.\gradlew.bat bootRun --args="--app.places.command=validate --app.places.file=data/places/ha_noi.json --server.port=0"
```

Nạp vào CSDL (một giao dịch, lỗi thì không ghi gì) — thay `validate` bằng `load`. Lệnh chạy xong thì thoát, mã 0 là đạt.

- Chỉ chạy `load` lúc máy chủ không có người dùng: người dùng chọn phương án đúng lúc `load` xoá địa điểm đó thì lịch trình mất địa điểm.
- `load` từ chối nếu tệp bỏ địa điểm đang nằm trong lịch trình đã lưu hoặc phương án chờ chọn.
- Chữ tiếng Việt hiện sai trong cửa sổ PowerShell: chạy `$env:JAVA_TOOL_OPTIONS="-Dstdout.encoding=UTF-8"` và `chcp 65001` trước lệnh.

### Chạy bằng Docker (giống staging)

```powershell
docker build -t travel-backend .
docker run --rm -p 8080:8080 --env-file .env -e POSTGRES_HOST=host.docker.internal travel-backend
```

Image chạy bằng user không phải root, migration Flyway chạy lúc khởi động. Khoá Firebase truyền qua biến `FIREBASE_SERVICE_ACCOUNT_B64` (base64 của file khoá). Staging trên Railway: `docs/deploy/staging-railway.md`.

##  4. Kiến trúc hệ thống

Dự án áp dụng **Monolithic Architecture**, trong đó các chức năng backend được tổ chức trong cùng một ứng dụng Spring Boot.

Các thành phần chính:

- **RESTful API:** Tiếp nhận và xử lý các yêu cầu từ ứng dụng di động.
- **Business Logic:** Xử lý nghiệp vụ lập kế hoạch và đề xuất lịch trình du lịch.
- **PostgreSQL + PostGIS:** Lưu trữ dữ liệu ứng dụng và dữ liệu không gian; schema do Flyway quản lý.
- **Spring Security:** Hỗ trợ bảo vệ tài nguyên và kiểm soát quyền truy cập.
- **Job nền:** Tạo lịch trình chạy bằng thread pool trong tiến trình, trạng thái lưu ở bảng `plan_jobs` (ADR-E02).
- **Swagger UI:** Cung cấp giao diện tài liệu hóa và kiểm thử API.


##  5. Tài liệu API – Swagger UI

Truy cập Swagger UI tại địa chỉ mặc định:

```
http://localhost:8080/swagger-ui/index.html
```

