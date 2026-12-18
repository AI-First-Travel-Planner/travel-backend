-- TASK-066: Google gộp vào tài khoản email chưa xác minh ⇒ thu hồi phiên mật khẩu mở trước mốc (theo auth_time).
-- Khác sessions_valid_after (V2): cột đó thu hồi mọi token theo iat.
ALTER TABLE account ADD COLUMN email_sign_in_valid_after timestamptz;
