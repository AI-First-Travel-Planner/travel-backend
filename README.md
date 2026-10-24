# 🌍 Travel Backend – AI-First Travel Planner

Backend độc lập dành cho ứng dụng di động hỗ trợ lập kế hoạch du lịch thông minh, tư vấn điểm đến và đề xuất lịch trình phù hợp với nhu cầu của người dùng.

Dự án được xây dựng theo mô hình **Monolithic Architecture**, sử dụng Java Spring Boot làm nền tảng phát triển backend, PostgreSQL để lưu trữ dữ liệu, WebSocket hỗ trợ giao tiếp thời gian thực với trợ lý AI và Swagger UI để tài liệu hóa, kiểm thử API.

##  1. Công nghệ sử dụng

* **Java 17 (LTS)**
* **Spring Boot 3.x**
* **Spring Web** (Xây dựng RESTful API)
* **Spring Data JPA & Hibernate** (Thao tác cơ sở dữ liệu)
* **PostgreSQL** (Cơ sở dữ liệu quan hệ, chạy qua Docker)
* **WebSocket** (Hỗ trợ luồng tin nhắn chat real-time với AI)
* **Spring Security & Validation** (Bảo mật và kiểm tra dữ liệu đầu vào)
* **SpringDoc OpenAPI (Swagger UI)** (Tài liệu API trực quan)
* **Gradle Wrapper (`gradlew`)** (Quản lý build và dependencies)

##  2. Yêu cầu hệ thống

Trước khi cài đặt và chạy dự án, hãy đảm bảo máy tính đã có các công cụ sau:

- **Java JDK 17:** Môi trường chạy và biên dịch ứng dụng.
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
- Đổi tên thành `firebase-service-account.json` và đặt vào `src/main/resources/`.

**Lưu ý:** Không push file `firebase-service-account.json` lên GitHub vì chứa khóa bí mật.

### Bước 3: Khởi động PostgreSQL

Đảm bảo Docker Desktop đang chạy, sau đó thực hiện lệnh tại thư mục chứa file `docker-compose.yml`:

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

##  4. Kiến trúc hệ thống

Dự án áp dụng **Monolithic Architecture**, trong đó các chức năng backend được tổ chức trong cùng một ứng dụng Spring Boot.

Các thành phần chính:

- **RESTful API:** Tiếp nhận và xử lý các yêu cầu từ ứng dụng di động.
- **Business Logic:** Xử lý nghiệp vụ lập kế hoạch và đề xuất lịch trình du lịch.
- **PostgreSQL:** Lưu trữ dữ liệu ứng dụng.
- **Spring Security:** Hỗ trợ bảo vệ tài nguyên và kiểm soát quyền truy cập.
- **WebSocket:** Hỗ trợ trao đổi tin nhắn theo thời gian thực giữa client và backend.
- **Swagger UI:** Cung cấp giao diện tài liệu hóa và kiểm thử API.


##  5. Tài liệu API – Swagger UI

Truy cập Swagger UI tại địa chỉ mặc định:

```
http://localhost:8080/swagger-ui/index.html
```

