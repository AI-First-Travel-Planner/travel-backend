# Postman cho travel-backend

- `travel-backend.postman_collection.json`: 13 request (healthz + 12 endpoint `/api/app/v1`), auth Bearer `{{token}}` ở cấp collection.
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

## Staging (Railway)

- `staging.postman_environment.json`: `baseUrl` là tên miền Railway, `token` để trống — staging dùng Firebase thật, cần ID token thật (token `mock:*` trả `401`).
- Cách lấy token và lệnh newman: `docs/deploy/staging-railway.md`.
