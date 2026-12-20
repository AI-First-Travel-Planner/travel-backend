# 2026-12-21 · Trang điều khoản và chính sách quyền riêng tư

Ghi nhận: Bình chốt (20/12, thread chạy thử staging) cho backend tự phục vụ hai trang tĩnh điều khoản sử dụng và chính sách quyền riêng tư, thay link giả `example.invalid` → làm theo mô tả miệng, treo hard rule #1 (không có TASK/spec riêng, `00-authority` §A).

## AC (EARS)
- Khi trình duyệt gọi `GET /legal/terms.html`, hệ thống trả 200 `text/html` có tiêu đề "Điều khoản sử dụng", không cần token.
- Khi trình duyệt gọi `GET /legal/privacy.html`, hệ thống trả 200 `text/html` có tiêu đề "Chính sách quyền riêng tư", không cần token.
- Hệ thống chỉ mở công khai `/legal/**`; mọi đường dẫn `/api/app/v1/**` khác vẫn cần token như cũ.
- Chính sách quyền riêng tư nêu đúng các bên nhận dữ liệu đang dùng: Firebase Authentication, Gemini (chỉ dữ liệu chuyến đi), Vietmap, Cloudinary (ảnh), Firebase Cloud Messaging (thông báo đẩy), Railway.
- Khi staging đặt `APP_LEGAL_TERMS_URL`, `APP_LEGAL_PRIVACY_URL` trỏ tới hai trang này và `APP_LEGAL_TERMS_VERSION=v1`, `GET /api/app/v1/account/legal` trả đúng các giá trị đó.

## Việc đã làm
- Thêm `src/main/resources/static/legal/{terms,privacy}.html`, `ApiPaths.LEGAL_PAGES`, mở `/legal/**` trong `SecurityConfig.PUBLIC_PATHS`, 2 test trong `PublicPathsTest`.
- Không đổi contract: `GET /account/legal` giữ nguyên shape, chỉ đổi giá trị cấu hình trên staging.

## Việc sau khi merge
- Railway: `APP_LEGAL_TERMS_URL=https://travel-backend-staging-50a365ac.up.railway.app/legal/terms.html`, `APP_LEGAL_PRIVACY_URL=…/legal/privacy.html`, `APP_LEGAL_TERMS_VERSION=v1`.
- Đổi `termsVersion` không bắt tài khoản cũ đồng ý lại (backend chỉ kiểm khi tạo tài khoản); tài khoản tạo sau dùng `v1`.

## Bằng chứng DoD
- `./gradlew compileJava compileTestJava` sạch. Test cần Docker (Testcontainers): chạy trên máy dev trước khi mở PR.
