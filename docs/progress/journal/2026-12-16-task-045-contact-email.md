# 2026-12-16 · TASK-045 email liên hệ của tài khoản số điện thoại

## Quyết định

- Ghi nhận: Bình bảo "làm tiếp" sau TASK-044 (16/12/2026) → làm phiếu 2/2 của CH-044 theo ADR-E06 sửa 16/12/2026 P4 và `account-api.md` v1.0 §2.14, §2.15. Phiếu: TASK-045 (PR travel-spec #76, xếp trên #75).
- Ba điểm Backend đề xuất ở §11 phiếu, chờ Sang duyệt: chặn email đuôi `@phone.invalid`; kiểm trùng ở CSDL trước khi gọi Firebase; giả định `sendOobCode` gửi tới email hiện tại của người dùng Firebase.

## Việc đã làm

- V18: `account.contact_email`, `account.contact_email_verification`, `UNIQUE lower(contact_email)`, chỉ tài khoản số.
- `IdentityProvider.updateEmail` (Admin SDK `updateUser`; `EMAIL_ALREADY_EXISTS` ⇒ `EmailAlreadyInUseException`); mock giữ email, trạng thái xác minh theo danh tính.
- `ContactEmailService`, `ContactEmailController` (§2.14 `PUT`, `DELETE`; §2.15). `GET /me` đồng bộ `contactEmailVerification` từ token.

## Rà giao dịch

- Chết giữa chừng: đổi email ở Firebase nằm trong giao dịch có khoá dòng `account`; commit lỗi sau khi Firebase đã đổi ⇒ đổi Firebase về email cũ, `503`.
- Chồng request: hai `PUT` cùng tài khoản chạy lần lượt nhờ khoá dòng; hai tài khoản cùng email ⇒ Firebase `EMAIL_ALREADY_EXISTS` hoặc index `UNIQUE` ⇒ `409`.
- Ghi lỗi: gửi thư lỗi sau commit ⇒ email vẫn lưu, `503 ACCOUNT_EMAIL_SEND_FAILED`, người dùng gửi lại bằng §2.15.

## Bằng chứng

- `./gradlew build`: 970 test, 0 lỗi, 0 bỏ qua.
- Chưa thử với Firebase thật: cần thử trên staging rằng thư xác minh tới email liên hệ vừa đổi.
