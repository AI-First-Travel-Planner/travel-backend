# 2026-12-09 — TASK-034 thư xác minh, đặt lại mật khẩu qua Firebase

## Quyết định
- Ghi nhận: Bình chốt 09/12/2026 hướng B — Backend giữ `POST /account/me/email-verification`, `POST /account/password-reset-requests` và quy tắc báo rõ lý do; thư do Firebase gửi (`accounts:sendOobCode`, mẫu tiếng Việt); liên kết mở trang hành động của Firebase. Ghi ở ADR-E06 sửa 09/12/2026, `account-api.md` v0.3 (CASC-E-013), DECISIONS 09/12/2026. Không treo luật nào; đổi ADR và contract do Sang duyệt ở PR spec.
- Thêm danh tính mock `mock:email-new` (contract v0.3 §5) để thử gửi thư sau khi tạo tài khoản email.

## Đã làm
- `integrations/identity`: `AccountEmailSender` + `FirebaseAccountEmailSender` (RestClient, `X-Firebase-Locale: vi`, emulator theo `FIREBASE_AUTH_EMULATOR_HOST`) + `MockAccountEmailSender`; `IdentityProvider.isEmailVerified`.
- `AccountEmailService`: kiểm điều kiện đặt lại (`not_found`, `google_only`, `email_unverified`), gửi lại thư xác minh, gửi thư sau khi tạo tài khoản email chưa xác minh. Tài khoản ghi "chưa xác minh" thì hỏi lại IdP trước khi từ chối.
- `AccountController`: hai endpoint mới; `POST /account/password-reset-requests` công khai.
- Biến mới `FIREBASE_WEB_API_KEY` (`application.yaml`, `.env.example`). `INTEGRATION_IDENTITY=real` không emulator mà thiếu biến ⇒ không khởi động.

## Việc tay trước khi merge
- Railway staging: đặt `FIREBASE_WEB_API_KEY` = Web API Key của dự án Firebase (Project settings → General). Thiếu biến thì bản deploy mới không khởi động.
- Bảng điều khiển Firebase: Authentication → Settings → Password policy, độ dài tối thiểu 8 (ADR-E06 sửa 09/12/2026 S2).

## Kiểm
- `AccountEmailIT` (15), `AccountEmailServiceTest`, `FirebaseAccountEmailSenderTest`, các test `account.*`: xanh.
