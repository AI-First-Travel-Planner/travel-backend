-- BUG-003 · Idempotency-Key: chốt bản ghi trong cùng giao dịch với tài nguyên + giữ chỗ có thời hạn.
-- owner_token: request đang giữ bản ghi in_progress; lease_until: hết hạn mà vẫn in_progress ⇒ lần chạy trước chết
-- trước commit, request sau được giành quyền. Bản ghi cũ (trước V7) để NULL ⇒ không giành quyền, chờ hết TTL.

ALTER TABLE idempotency_key ADD COLUMN owner_token uuid;
ALTER TABLE idempotency_key ADD COLUMN lease_until timestamptz;
