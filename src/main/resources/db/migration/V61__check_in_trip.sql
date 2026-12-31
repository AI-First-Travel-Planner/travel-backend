-- TASK-220 · Gắn bài check-in vào chuyến (community-api.md v0.6 §2.12). Module sở hữu: community; cột ở expense do module expense giữ.

-- Chuyến đang gắn. Xoá chuyến thì bài vẫn còn, chỉ thôi gắn
ALTER TABLE community_check_in ADD COLUMN trip_id uuid REFERENCES trip (id) ON DELETE SET NULL;
CREATE INDEX ix_community_check_in_trip ON community_check_in (trip_id, visited_on DESC, created_at DESC)
    WHERE trip_id IS NOT NULL;

-- Bài đã tạo khoản chi. Xoá bài thì module community xoá khoản chi trước; SET NULL chỉ xảy ra khi người đăng xoá tài
-- khoản: khoản chi của nhóm được giữ, như mọi khoản khác (TASK-219)
ALTER TABLE expense ADD COLUMN check_in_id uuid REFERENCES community_check_in (id) ON DELETE SET NULL;
-- Đã sửa tay ở Chi tiêu: sửa chi phí của bài không ghi đè nữa (CQ-E07)
ALTER TABLE expense ADD COLUMN edited_by_hand boolean NOT NULL DEFAULT false;
CREATE UNIQUE INDEX uq_expense_check_in ON expense (check_in_id) WHERE check_in_id IS NOT NULL;
