# 2026-12-16 · TASK-044 đăng ký, đăng nhập, đặt lại mật khẩu bằng số điện thoại

## Quyết định

- Ghi nhận: Bình chốt 16/12/2026 lối số điện thoại + mật khẩu, OTP chỉ lúc đăng ký và quên mật khẩu (ADR-E06 sửa 16/12/2026, `account-api.md` v1.0, PR travel-spec #73, #74), rồi bảo "bắt đầu code". Phiếu: `TASK-044` (PR travel-spec #75).
- Ba điểm Backend đề xuất trong phiếu (§11), chờ Sang duyệt ở PR #75: tài khoản số từ chối token `password`/`google.com` (FR-T044-3); khoá HMAC `PHONE_SIGN_IN_HMAC_KEY`; Firebase tự khoá ⇒ `429`, `Retry-After: 900`.
- Sửa expected của một test cũ theo spec mới: `FirebaseIdentityProviderMappingTest` bỏ ca `custom` bị từ chối (TASK-002), vì `account-api.md` v1.0 §1.1 nhận `custom` cho tài khoản số. Nêu trong PR để Sang xác nhận.
- Ghi nhận: Bình chốt 16/12/2026 ("oke") sửa expected trên theo contract v1.0 §1.1 → giữ thay đổi, treo hard rule #3 theo `00-authority` §A; Sang xác nhận khi duyệt PR.
- Ghi nhận: Bình chốt 16/12/2026 (thẻ quyết định "Đồng ý thêm") token `custom` thiếu `phone_number` bị từ chối `401 AUTH_TOKEN_INVALID`, để custom token phát cho việc khác không thành tài khoản số; khớp `account-api` v1.0 §1.1. Test `signInProvider_custom_withoutPhoneNumber_isRejectedAsInvalid`.

## Việc đã làm

- V17: `account.email` null được, `account.phone_number` (UNIQUE, `+84` + 9 số), bảng `sign_in_attempt` (HMAC, không lưu số).
- `integrations/identity`: token `phone`, `custom` → `phone_password`; thao tác Admin SDK gắn/đặt mật khẩu, thu hồi phiên, custom token; `FirebasePasswordChecker` (`accounts:signInWithPassword`); mock theo `account-api.md` v1.0.1 §5.
- `common/security`: token OTP chỉ qua §2.11, §2.13; `SessionGuard` thêm phiên bị thu hồi theo `sessions_valid_after` và chặn sai loại token cho tài khoản số (vẫn một truy vấn mỗi request).
- `account`: `PhoneAccountService`, `PhoneAccountController` (§2.11–2.13); xoá tài khoản xoá bộ đếm; job dọn bộ đếm cũ; `POST /me` từ chối token số không có tài khoản.

## Rà giao dịch

- Chết giữa chừng ở §2.11: chèn tài khoản rồi mới gắn mật khẩu trong cùng giao dịch; gắn lỗi ⇒ rollback; commit lỗi sau khi gắn ⇒ gỡ phương thức mật khẩu, `503`.
- Chồng request: hai §2.11 cùng số ⇒ request sau chờ UNIQUE, `409`, không đổi mật khẩu; bộ đếm tăng bằng `INSERT … ON CONFLICT` khoá dòng.
- Ghi lỗi ở §2.13 sau khi Firebase đã đặt mật khẩu: mật khẩu mới vẫn có hiệu lực, refresh token đã thu hồi ở Firebase; chỉ thiếu mốc `sessions_valid_after` và chưa xoá bộ đếm ⇒ trả lỗi, người dùng làm lại.

## Bằng chứng

- `./gradlew build`: 951 test, 0 lỗi, 0 bỏ qua (Docker chạy).
- Chưa thử với Firebase thật hay emulator: cần bật Phone provider, đặt `PHONE_SIGN_IN_HMAC_KEY` trên Railway trước khi deploy staging.
