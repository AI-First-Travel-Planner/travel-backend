# Postman cho travel-backend

- `travel-backend.postman_collection.json`: 104 request: 85 request phủ 77 endpoint có tới 19/12/2026 (healthz + 76 endpoint `/api/app/v1`), 3 request Trợ lý La Cà (TASK-073), 8 request Thông báo (TASK-068, 069), 5 request Ảnh (TASK-070, gồm một bước tải byte lên kho), Xem trước tối ưu lịch trình (TASK-071) và 2 request lưu quán theo bữa (TASK-081: `meals`, `diningPlaceIds` ⇒ 422). Auth Bearer `{{token}}` ở cấp collection. Folder: Account, Trip, Place, Lập lịch (SP-01), Lịch trình, Tuyến/bản đồ, Cộng đồng, Trợ lý La Cà, Thông báo, Ảnh (media), Dọn dẹp.
- `local.postman_environment.json`: `baseUrl=http://localhost:8080`, `token=mock:user-a`.

## Import

1. Postman → **Import** → kéo cả hai file vào.
2. Xoá collection "OpenAPI definition" cũ (nó gắn `?id=` thừa và body mẫu sai).
3. Góc trên phải chọn environment **AI Travel Planner – Local**.

## Chạy app local

```powershell
docker compose up -d postgres
.\gradlew bootRun
```

Mặc định `INTEGRATION_IDENTITY=mock`, token dạng `mock:user-a`, `mock:user-b`, `mock:google-new` (chưa có tài khoản).

## Ghi chú

- Chạy "Tạo chuyến đi" trước: script lưu `tripId`, `tripVersion` vào biến collection cho Xem/Sửa/Xoá.
- Ngày đi/về tự tính (hôm nay +7/+9 ngày) vì `startDate` không được ở quá khứ.
- Body PATCH có `"version": {{tripVersion}}` không nằm trong ngoặc kép nên Postman tô đỏ, vẫn gửi đúng.
- Chạy cả bộ từ dòng lệnh: `npx newman run postman/travel-backend.postman_collection.json -e postman/local.postman_environment.json`

## Thứ tự chạy và biến

- Chạy cả bộ từ trên xuống: SP-01 tạo chuyến có lịch trình (`planTripId`), các folder Lịch trình, Tuyến, Cộng đồng dùng chuyến đó, folder **Dọn dẹp** xoá chuyến ở cuối.
- Request cần id (`planTripId`, `sharedTripId`, `commentId`, `placeId`, `activityId`…) tự bỏ qua khi biến còn trống; script test lưu id từ response vào biến collection.
- Mọi `POST` gửi `Idempotency-Key: {{$guid}}`.
- Một vài request đặt token riêng ở tab Authorization:
  - `{{otherToken}}` (mặc định `mock:user-b`): chép, lưu chuyến của người khác — chép, lưu chuyến của mình trả `422`. `otherAccountId` là id tài khoản đó.
  - `{{phoneOtpToken}}`, `{{phoneResetToken}}`, `phoneNumber`, `phonePassword`: luồng số điện thoại (mock `mock:phone-new`, `mock:phone-user`).
  - Email liên hệ dùng `mock:phone-user-session`; gửi lại thư xác minh dùng `mock:user-unverified`.
  - **Dọn dẹp** tạo rồi xoá một tài khoản bằng `{{disposableToken}}` (mặc định `mock:google-new`), không đụng tài khoản chính. Danh tính đã xoá không dùng lại được, nên lần chạy sau trên cùng CSDL nhận `401 AUTH_SESSION_REVOKED` (test chấp nhận).
- Chạy local với `INTEGRATION_PLACES=mock`: địa điểm mock không có trong bảng `place`, nên lưu, chấm sao địa điểm trả `404 COMMUNITY_PLACE_NOT_FOUND` (test chấp nhận); với dữ liệu thật thì `200`.
- Folder **Ảnh (media)** đi đủ ba bước như app: xin chữ ký → tải `postman/mau-anh.png` (PNG 1×1) lên `upload.url` → báo đã tải xong. Đường dẫn tệp tính từ thư mục travel-backend: newman chạy ở đó là được; Postman desktop cần đặt Settings → General → Working directory là thư mục travel-backend, nếu không bước tải byte lỗi và "Báo đã tải xong ảnh" trả `409 MEDIA_UPLOAD_MISSING` (test chấp nhận).
- Folder **Thông báo**: "Đăng ký máy nhận đẩy" tự sinh `notificationDeviceId` lần đầu; `fcmToken` là chuỗi giả.
- `newman` local: 103 request chạy, 1 tự bỏ qua, 188 assertion, 0 lỗi (25/12/2026, `INTEGRATION_AI=mock`, `INTEGRATION_PLACES=real`). "Chấm sao địa điểm" trả `201` lần đầu, `200` lần sau (community-api §PUT reviews/me).

## Staging (Railway)

- `staging.postman_environment.json`: `baseUrl` là tên miền Railway, `token` để trống — staging dùng Firebase thật, cần ID token thật (token `mock:*` trả `401`).
- Cách lấy token và lệnh newman: `docs/deploy/staging-railway.md`.
- Staging không có tài khoản mock: điền `otherToken`, `otherAccountId` (một tài khoản thử thứ hai), token `phone` cho luồng số điện thoại, và `disposableToken` (tài khoản chịu xoá). Để trống `disposableToken` thì các request xoá tài khoản tự bỏ qua.
