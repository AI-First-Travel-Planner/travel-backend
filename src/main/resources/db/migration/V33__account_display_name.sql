-- TASK-067: tên hiển thị ở tài khoản, một nguồn cho tài khoản và cộng đồng (account-api v1.2, community-api v0.1.3)
ALTER TABLE account ADD COLUMN display_name varchar(50);

-- Chép tên cộng đồng đã có (TASK-046) sang tài khoản
UPDATE account a
SET display_name = btrim(c.display_name)
FROM community_profile c
WHERE c.account_id = a.id
  AND c.display_name IS NOT NULL
  AND btrim(c.display_name) <> '';

-- Giữ cột để bản máy chủ cũ (Railway Redeploy) vẫn đọc được bảng; xoá ở migration sau
COMMENT ON COLUMN community_profile.display_name IS 'Thôi dùng từ V33 (TASK-067): tên ở account.display_name';
