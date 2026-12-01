# 2026-12-02 · TASK-017 · Xoá tài khoản trong ứng dụng và đăng xuất

- Spec: FRS TASK-017 + `data-model.md` (thêm `revoked_token`, `deletion_log.idp_deleted_at`, `UNIQUE (account_hash)`) + registry ở travel-spec nhánh `backend/spec/task-017` (`3bbec1b`, `861683b`), **chưa merge** lúc code; submodule `specs/` ghim lại sau khi PR spec merge.
- Nhánh code: `backend/feat/account-deletion-sign-out`, cắt từ `main` (`e615dd5`, sau PR #27).
- Quyết định trong phiếu (§11), chờ người duyệt khi xem PR:
  - OQ-BE-11 (cách thu hồi): dấu băm từng token theo đúng `account-api.md` §2.6, không dùng `sessions_valid_after` (cột đó thu hồi mọi thiết bị, trái AC-BE-06.4).
  - Hạn dấu băm = lúc đăng xuất + 1 giờ (thời hạn tối đa ID token Firebase), không đọc `exp` của token.
  - CQ-AC-04 đường 1: không bắt xác thực lại trước khi xoá.
  - Danh tính đã xoá tài khoản (có dòng `deletion_log`) ⇒ mọi request trả `401 AUTH_SESSION_REVOKED`, trừ `DELETE /account/me` (chạy tiếp bước IdP) — để token còn hạn không tạo lại được tài khoản.
- Thêm ngoài §12: `common/security/Sha256.java`, `account/persistence/AccountSessionStore.java` (thay cho entity/repository riêng của hai bảng — chỉ vài câu lệnh, dùng `JdbcTemplate`).
- Việc đã làm:
  - V9 `revoked_token`, `deletion_log`.
  - `POST /account/sign-out`: lưu SHA-256 của token; `SessionGuard` (common, `account` implement) kiểm mỗi request bằng một truy vấn.
  - `DELETE /account/me`: `AccountDeletionService` — giao dịch dữ liệu (khoá `account`, xoá khoá idempotency theo `sub`, ghi `deletion_log`, xoá `account` ⇒ FK cascade chuyến đi, job, phương án, lịch trình, hồ sơ, đồng ý, token đã thu hồi), rồi `IdentityProvider.deleteUser`; lỗi ⇒ `503`, gọi lại chạy tiếp.
  - `IdentityProvider.deleteUser`: Firebase (`USER_NOT_FOUND` coi như xong), mock (`failNextDeletes`, `deletedSubjects`).
  - `AccountCleanupJob` mỗi giờ dọn token quá hạn, nhật ký quá `purge_after` (chỉ dòng đã xong bước IdP).
- Ba câu hỏi giao dịch (TASK-017 §6) và test (`DeleteAccountIT`):
  1. Chết giữa chừng ⇒ bước dữ liệu một giao dịch; chết sau commit ⇒ `deletion_log.idp_deleted_at = null`, gọi lại chạy tiếp IdP: `idpFails_503_dataAlreadyDeleted_retry200_thenIdempotent`.
  2. Hai request chồng nhau ⇒ khoá dòng `account`: `concurrentDeletes_both200_oneLogRow`; xoá khi job đang chạy: `deleteWhileJobRunning_noJobRowsAfterRunnerFinishes`; tài khoản bị tạo lại do đua đăng ký: `accountRecreatedAfterDeletion_deletableAgain`.
  3. Ghi lỗi ⇒ rollback, không gọi IdP: `dbWriteFails_500_nothingDeleted_idpNotCalled`.
- Review (`/code-review high`): 4 lỗi quan trọng đã sửa — dọn nhật ký làm mất bước IdP chưa xong (giữ dòng `idp_deleted_at` null); lỗi CSDL khi kiểm phiên thành 500 trần (nay `503` có envelope); tài khoản bị tạo lại không xoá được vì trùng `account_hash` (`ON CONFLICT` đặt lại bước IdP); đăng xuất lỗi FK khi tài khoản vừa bị xoá (chèn có điều kiện). 2 góp ý nhỏ: mỗi bước dọn độc lập (đã sửa); hạn dấu băm không đọc `exp` (giữ theo phiếu §11 — token mock dùng lại sau 1 giờ chỉ ở môi trường thử).
- Bằng chứng DoD: `./gradlew clean build` xanh trên `dda61d2` — 60 suite, 418 test, 0 lỗi, 0 bỏ qua; test riêng TASK-017: `DeleteAccountIT` 9, `SignOutIT` 5, `AccountCleanupJobIT` 1, `FirebaseIdentityProviderMappingTest` +1.
- Thử tay với Firebase Auth Emulator (docker, project `demo-travel`, `INTEGRATION_IDENTITY=real`): tạo user → `POST /me` `201` → `DELETE /me` `200`, `deletion_log.idp_deleted_at` có giá trị, đăng nhập lại cùng email/mật khẩu ⇒ `EMAIL_NOT_FOUND` — Admin SDK `deleteUser` chạy đúng. Token cũ sau xoá: emulator trả `401 AUTH_TOKEN_INVALID` (emulator kiểm user còn tồn tại).
- Chưa thử với Firebase thật (`ai-planner-g14`) — cần một tài khoản thử dùng xong bỏ; Bình đồng ý để sau (02/12/2026).
