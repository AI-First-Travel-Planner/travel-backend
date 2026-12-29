-- TASK-176 · Ảnh đại diện (community-api.md v0.2 §2.1, media-api.md v0.1.2 §1.3).
-- FK không cascade: ảnh đang làm ảnh đại diện không xoá được, kể cả bởi bản máy chủ cũ chưa biết đối tượng giữ này.
-- Xoá tài khoản xoá cả hồ sơ lẫn ảnh trong cùng câu lệnh nên không vướng ràng buộc.

ALTER TABLE community_profile ADD COLUMN avatar_media_id uuid REFERENCES media (id);

-- Một ảnh thuộc một người nên chỉ một hồ sơ giữ; chỉ mục cũng phục vụ câu hỏi "ai đang giữ ảnh này"
CREATE UNIQUE INDEX uq_community_profile_avatar ON community_profile (avatar_media_id)
    WHERE avatar_media_id IS NOT NULL;

-- Lúc đối tượng cuối cùng thôi giữ ảnh; bộ dọn đợi thêm 24 giờ kể từ mốc này để "Hoàn tác" còn dùng được
ALTER TABLE media ADD COLUMN released_at timestamptz;
