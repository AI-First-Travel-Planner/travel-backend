# 2026-12-19 · TASK-067 tên hiển thị của tài khoản

## Quyết định

- Ghi nhận: Bình chốt 19/12/2026 trong thread backend, trả lời 4 câu, nguyên văn:
  1. Lưu ở `account.display_name`, cộng đồng đọc ghi qua cột này: "oke đồng ý. Nhưng giả sử đăng nhập bằng gg thì tên được lấy từ đâu, nếu user muốn đổi tên thì sao, cái này tôi chưa clear lắm"
  2. Khi nào bắt buộc: "có hết, tức là màn đăng ký sẽ là tên, mail/sđt, mật khẩu"
  3. Mã lỗi: "oke cái nào bạn thấy tối ưu là được"
  4. Breaking với App: "Cái này bên app bảo tôi thêm mà"
  → làm TASK-067. Quyết định §A (`00-authority`), không treo hard rule nào: spec viết trước (travel-spec nhánh `backend/spec/task-067-display-name`, `c7cb4cc`), test đỏ trước code.
- Hai chỗ Bình hỏi lại ở câu 1 làm theo đề xuất đã trả lời trong thread (Bình xác nhận ở PR): Google lấy claim `name` khi App không gửi tên, không có thì `422` (khớp "có hết"); đổi tên bằng `PATCH /account/me`. Các lần đăng nhập Google sau không ghi đè tên.
- Chạm afp-backend, afp-app ⇒ dòng `DECISIONS.md` 19/12/2026, `account-api.md` v1.2, `community-api.md` v0.1.3, CASC-E-028 (breaking; App đề nghị thêm, Bình chuyển lời ⇒ coi là ACK trước, App xác nhận lại khi làm màn).
- Mã lỗi: `422 COMMON_VALIDATION_FAILED` fieldError `displayName` cho `POST /me`, `PATCH /me`, như cộng đồng; §2.11 gom vào `422 ACCOUNT_REGISTRATION_INVALID` có sẵn để một lỗi chứa mọi trường của form. Không thêm mã.
- Giữ cột `community_profile.display_name` (thôi dùng, có `COMMENT`) thay vì xoá: chạy lại bản máy chủ cũ trên Railway vẫn đọc được bảng. Xoá ở migration sau.
- Xếp nhánh lên `backend/feat/task-066-google-merge-unverified` (PR #98 chưa merge): đụng cùng `AccountService`, `VerifiedIdentity`, `AuthenticatedIdentity`, `MockIdentityProvider`, `TestData`, và contract v1.1 → v1.2. Spec cũng xếp lên nhánh spec TASK-066.

## AC (EARS)

- WHEN token email tạo tài khoản không có `displayName` hợp lệ THE SYSTEM SHALL trả `422 COMMON_VALIDATION_FAILED` fieldError `displayName`, không tạo tài khoản.
- WHEN token Google tạo tài khoản không gửi tên THE SYSTEM SHALL lấy claim `name` (cắt còn 50 ký tự); không có thì `422`.
- WHEN §2.11 thiếu tên THE SYSTEM SHALL trả `422 ACCOUNT_REGISTRATION_INVALID` có fieldError `displayName`.
- WHEN `PATCH /me` với tên hợp lệ THE SYSTEM SHALL lưu, trả `Account` có tên mới; cộng đồng thấy cùng tên.
- WHEN `PUT /community/me/profile` lưu tên THE SYSTEM SHALL ghi vào tên tài khoản cùng giao dịch.
- WHEN tài khoản đã có nhận `POST /me` hoặc `GET /me` THE SYSTEM SHALL không đổi tên.

## Việc đã làm

- `V33__account_display_name.sql`: cột `account.display_name varchar(50)`, chép tên cộng đồng (cắt khoảng trắng, bỏ rỗng), đánh dấu cột cộng đồng thôi dùng.
- `DisplayNames` (hàm thuần): chuẩn hoá 1–50 ký tự theo code point; tên từ claim cắt thay vì lỗi; `Input` phân biệt vắng, không phải chuỗi.
- `VerifiedIdentity.displayName`, `AuthenticatedIdentity.displayName` (claim `name`); mock `mock:google-new` có `name = "Google New"`, thêm `mock:google-no-name`; tài khoản mẫu `mock:user-b` tên `Mock User 2`.
- `AccountService.create` kiểm tên sau bước "đã có tài khoản" và trước khi gỡ mật khẩu (TASK-066), `rename` (`PATCH /me`), `renameAccount`, `displayNames` cho cộng đồng; `PhoneAccountService.register` kiểm tên cùng lượt lỗi trường. DTO nhận `displayName` dạng nút JSON để số, boolean trả `422` thay vì `400`.
- Cộng đồng: `CommunityProfileRepository` không đọc ghi cột tên; `CommunityProfileService`, `CommunityAccess` ghép tên của tài khoản; `PUT /me/profile` ghi tên vào tài khoản.
- Test có sẵn tạo tài khoản bằng token email (`AccountEmailIT`), §2.11 (`PhoneAccountIT.registration`) thêm `displayName` vào body; `CommunityProfileViewIT` đặt tên mẫu ở tài khoản thay vì cột cộng đồng. Không đổi kỳ vọng.
- Postman: body `POST /account/me` thêm `displayName`.

## Rà giao dịch

- Chết giữa chừng: tạo tài khoản và đặt tên cùng một giao dịch; `PUT /community/me/profile` ghi hồ sơ và tên cùng giao dịch (`renameAccount` tham gia giao dịch đang mở).
- Chồng request: `PATCH /me` và `PUT /community/me/profile` cùng lúc ⇒ lần ghi sau thắng (cùng một cột). Hai `POST /me` song song: nhánh thua UNIQUE trả tài khoản đã có, tên của nhánh thắng.
- Ghi lỗi: tên sai ⇒ `422` trước khi gọi Firebase hoặc ghi CSDL.

## Bằng chứng

- RED: `compileTestJava` báo thiếu `DisplayNames`, `TOKEN_GOOGLE_NO_NAME`, `displayName()` trước khi có code (`8447760`).
- `./gradlew build` xanh sau feat: 1209 test, 0 lỗi; sau sửa review chạy lại: 1211 test, 0 lỗi.
- `DisplayNameIT` 12/12 (TC-01 → 09, TC-13 chép tên V33, `PATCH /me` không body, chưa đăng ký); `DisplayNamesTest` (TC-11); `PhoneAccountIT` thêm TC-10; `FirebaseIdentityProviderMappingTest` thêm TC-12.
- Thử Firebase thật 19/12/2026 (Bình, backend local nhánh này, `INTEGRATION_IDENTITY=real`, trang `_ghi-chu/firebase-test/test.html`): Gmail chưa có tài khoản, `POST /me` chỉ gửi `consent` ⇒ `success: true`, `displayName` lấy đúng từ claim `name` (CSDL lưu đủ 11 ký tự có dấu), `signInMethods = ["google"]`. Đạt. PowerShell 5.1 `Invoke-RestMethod` hiển thị sai dấu do đọc JSON không có `charset` như Latin-1; dữ liệu đúng.

## Review

- Review 9 mục: APPROVE. Đã sửa: thêm test câu chép tên của V33 (TC-13); `@DynamicUpdate` cho `AccountEntity` để `GET /me` lưu bản cũ không ghi đè tên vừa đổi; `PATCH /me` không body ⇒ `422` thay vì `400`; `renameAccount` lưu tên đã chuẩn hoá. Không sửa: V33 dùng `btrim` (chỉ dấu cách ASCII) — tên cộng đồng đã được cắt khoảng trắng bằng Java khi ghi; DB dev có sẵn không tự có tên "Mock User 2" nếu hồ sơ cộng đồng mẫu chưa có (V33 chép nếu có).
