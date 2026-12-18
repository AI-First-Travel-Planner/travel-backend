# 2026-12-18 · TASK-066 gộp Google vào tài khoản email chưa xác minh

## Quyết định

- Ghi nhận: Bình chốt 18/12/2026 trong thread backend, nguyên văn: "oke vậy làm theo hướng bạn đề xuất đi" → khi token Google vào tài khoản email chưa xác minh, gỡ mật khẩu ở Firebase, thu hồi phiên mật khẩu mở trước đó, giữ phiên Google. Quyết định §A (`00-authority`), không treo hard rule nào: spec viết trước (travel-spec nhánh `backend/spec/task-066-google-merge-unverified`, commit `407495b`), test đỏ trước code.
- Chạm afp-backend, afp-app ⇒ dòng `DECISIONS.md` 18/12/2026, `account-api.md` v1.1, CASC-E-027 (không breaking, ACK hậu kiểm), ADR-E06 mục "Sửa 18/12/2026". AC-F04.5 do Sang xác nhận 23/10/2026 ⇒ Sang duyệt lại ở PR.
- Bối cảnh: thử Firebase 18/12/2026 — tạo người dùng email + mật khẩu chưa xác minh, rồi đăng nhập Google cùng Gmail ⇒ cùng `uid`, nhà cung cấp `[google.com, password]`, `emailVerified = true`, mật khẩu cũ vẫn đăng nhập được.
- Lệch so với đề xuất ban đầu (chỉ `GET /me`): thêm gỡ ở `POST /me` bằng token Google (FR-T066-2). Kẻ đăng ký trước có thể không gọi `POST /me`; khi đó tài khoản ATP tạo bằng token Google mà Firebase vẫn giữ mật khẩu cũ, và `GET /me` sau đó bằng token mật khẩu sẽ thêm `email_password`. `unlinkPassword` trả `true/false` để chỉ đặt mốc khi thật sự có mật khẩu. Ghi ở TASK-066 §11 mục 3 để Sang xác nhận.
- So `auth_time` thay `iat`: Firebase làm mới ID token từ refresh token cũ cho `iat` mới nhưng giữ `auth_time`. Mốc so bằng ≤ (cùng giây với lúc gỡ cũng bị chặn).
- Không gọi `revokeRefreshTokens`: thu hồi cả phiên Google của chủ thật.

## AC (EARS)

- WHEN token Google gọi `GET /me` của tài khoản email chưa xác minh có `email_password` THE SYSTEM SHALL gỡ mật khẩu ở IdP, bỏ `email_password`, đặt `email_sign_in_valid_after`, rồi đánh dấu `verified`.
- WHEN token `password` có `auth_time` ≤ mốc THE SYSTEM SHALL trả `401 AUTH_SESSION_REVOKED`; sau mốc thì nhận như thường.
- WHEN tài khoản email đã xác minh nhận token Google THE SYSTEM SHALL giữ cả hai cách, không gỡ.
- WHEN IdP lỗi lúc gỡ THE SYSTEM SHALL trả `503 COMMON_SERVICE_UNAVAILABLE`, không đổi tài khoản.
- WHEN token Google tạo tài khoản cho danh tính còn mật khẩu THE SYSTEM SHALL gỡ mật khẩu và đặt mốc.
- WHEN token Google của chính chủ (kể cả mở trước mốc) gọi API THE SYSTEM SHALL nhận như thường.

## Việc đã làm

- `V32__email_sign_in_valid_after.sql`: cột `account.email_sign_in_valid_after` (mốc thu hồi phiên mật khẩu). Tên đề xuất ban đầu `password_sessions_valid_after` làm đỏ `CreateAccountIT.accountTable_hasNoPasswordColumn` (AC-BE-03.7 chặn mọi cột `account` chứa "pass") ⇒ đổi tên, không sửa test. Field Java giữ tên `passwordSessionsValidAfter`.
- `VerifiedIdentity.authTime`, `AuthenticatedIdentity.authTime` (claim `auth_time`); `IdentityProvider.unlinkPassword` (Firebase: `getUser` xem `providerData`, `updateUser` `setProvidersToUnlink`; mock giữ tập danh tính có mật khẩu, `mock:user-unverified-google`, hậu tố `@<epoch>` cho `auth_time`).
- `AccountService`: gộp ở `getAndSync` (FR-T066-1), gỡ trước khi tạo ở `create` (FR-T066-2). `AccountSessionGuard` + `AccountSessionStore.flags`: token `password` có `auth_time` ≤ mốc ⇒ `TOKEN_REVOKED` (FR-T066-3).
- Ngoài §12 ban đầu: `AuthenticatedIdentity` (cần `authTime` ở `getAndSync`, sửa sau review), đã thêm vào §12 phiếu.
- `specs/` chưa ghim: commit spec (`travel-spec` nhánh `backend/spec/task-066-google-merge-unverified`) chưa push; ghim sau khi PR spec merge như các task trước.

## Rà giao dịch

- Chết giữa chừng: gọi Firebase nằm trong giao dịch `GET /me`; IdP lỗi ⇒ rollback, `503`. Đã gỡ ở Firebase mà commit lỗi ⇒ điều kiện đọc từ CSDL nên lần `GET /me` sau chạy lại (gỡ lại trả `false`, vẫn ghi CSDL).
- Chồng request: hai `GET /me` Google cùng gỡ, cùng ghi một kết quả. Hai `POST /me` Google: request gỡ được mà thua UNIQUE ghi mốc vào tài khoản request kia tạo (review). Request mang phiên mật khẩu cũ lọt kiểm phiên ngay trước khi gộp commit: `getAndSync` chỉ thêm lại `email_password` khi `auth_time` sau mốc (review, TC-12).
- Ghi lỗi: `IdentityUnavailableException` ⇒ `ApiException(COMMON_SERVICE_UNAVAILABLE)`; log chỉ `account.id` và mã lỗi IdP.

## Review

- Review lần 1: CHANGES. Đã sửa: (1) hai `POST /me` song song mất mốc; (2) phiên cũ thêm lại `email_password`; (5) thêm test `hasPasswordProvider`. Không sửa: (4) token `password` thiếu `auth_time` không bị chặn — Firebase thật luôn có `auth_time`, chặn thì đổi TC-09 của phiếu; (3) gọi Firebase trong giao dịch là có chủ ý (ghi ở phiếu §6).
- Chưa có test tự động cho hai `POST /me` song song (khó dựng thứ tự chen); sửa theo đọc code.

## Bằng chứng

- Test đỏ trước: commit `test(TASK-066)` (2 commit), không biên dịch được khi chưa có code.
- `./gradlew build` xanh: 1195 test, 0 lỗi; `GoogleMergeUnverifiedIT` 10/10 (TC-01 → 09, 12), `FirebaseIdentityProviderMappingTest` 13/13 (TC-10, 13), `CreateAccountIT` 7/7, `FlywayMigrationVersionsTest` xanh (TC-11).
- Thử Firebase thật 18/12/2026 (Bình, backend local nhánh này, `INTEGRATION_IDENTITY=real`, dự án `ai-planner-g14`, trang `_ghi-chu/firebase-test/test.html`): đăng nhập mật khẩu email chưa xác minh (token A) → `POST /me` ra `email_password`, `unverified` → đăng nhập Google cùng email → `GET /me` bằng token Google ra `signInMethods = ["google"]`, `verified` → `GET /me` bằng token A ra `401 AUTH_SESSION_REVOKED`. Đạt.
