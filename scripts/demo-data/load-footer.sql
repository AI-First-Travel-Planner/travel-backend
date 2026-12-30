-- Tự kiểm trước khi chốt: sai một điều là huỷ cả lượt.
DO $$
DECLARE loi text;
BEGIN
    SELECT string_agg(x, '; ') INTO loi FROM (
        SELECT 'số tài khoản thật đổi' AS x FROM mau_truoc
            WHERE nguoi_that <> (SELECT count(*) FROM account WHERE id::text NOT LIKE '0190da7a-%')
        UNION ALL SELECT 'có dòng ở tương lai' WHERE EXISTS (
            SELECT 1 FROM community_post_like WHERE account_id::text LIKE '0190da7a-%' AND created_at > now()
            UNION ALL SELECT 1 FROM community_comment WHERE author_id::text LIKE '0190da7a-%' AND created_at > now()
            UNION ALL SELECT 1 FROM community_check_in WHERE owner_id::text LIKE '0190da7a-%'
                AND (created_at > now() OR visited_on > created_at::date + 1)
            UNION ALL SELECT 1 FROM community_shared_trip WHERE owner_id::text LIKE '0190da7a-%' AND content_updated_at > now())
        UNION ALL SELECT 'thích trước khi có bài' WHERE EXISTS (
            SELECT 1 FROM community_post_like l LEFT JOIN community_shared_trip s ON s.id = l.shared_trip_id
                LEFT JOIN community_check_in c ON c.id = l.check_in_id
            WHERE l.account_id::text LIKE '0190da7a-%' AND l.created_at < COALESCE(s.created_at, c.created_at))
        UNION ALL SELECT 'bình luận trước bài hoặc trước câu gốc' WHERE EXISTS (
            SELECT 1 FROM community_comment l LEFT JOIN community_shared_trip s ON s.id = l.shared_trip_id
                LEFT JOIN community_check_in c ON c.id = l.check_in_id LEFT JOIN community_comment g ON g.id = l.parent_comment_id
            WHERE l.author_id::text LIKE '0190da7a-%' AND (l.created_at < COALESCE(s.created_at, c.created_at)
                OR l.created_at < g.created_at OR l.post_id <> g.post_id))
        UNION ALL SELECT 'người mẫu tương tác với bài của người thật' WHERE EXISTS (
            SELECT 1 FROM community_post_like l LEFT JOIN community_shared_trip s ON s.id = l.shared_trip_id
                LEFT JOIN community_check_in c ON c.id = l.check_in_id
            WHERE l.account_id::text LIKE '0190da7a-%' AND COALESCE(s.owner_id, c.owner_id)::text NOT LIKE '0190da7a-%')
        UNION ALL SELECT 'hoạt động chồng giờ' WHERE EXISTS (
            SELECT 1 FROM itinerary_activity a JOIN itinerary_activity b ON a.day_id = b.day_id AND a.id < b.id
                AND a.start_time < b.end_time AND b.start_time < a.end_time WHERE a.id::text LIKE '0190da7a-%')
    ) k;
    IF loi IS NOT NULL THEN
        RAISE EXCEPTION 'dữ liệu mẫu sai: %', loi;
    END IF;
END $$;
\echo --- Trong CSDL sau lượt này (chỉ dòng mẫu) ---
SELECT 'tài khoản' AS loai, count(*) FROM account WHERE id::text LIKE '0190da7a-%'
UNION ALL SELECT 'theo dõi', count(*) FROM community_follow WHERE follower_id::text LIKE '0190da7a-%'
UNION ALL SELECT 'chuyến đi', count(*) FROM trip WHERE account_id::text LIKE '0190da7a-%'
UNION ALL SELECT 'chuyến công khai', count(*) FROM community_shared_trip WHERE owner_id::text LIKE '0190da7a-%' AND level = 'public'
UNION ALL SELECT 'hoạt động trong lịch', count(*) FROM itinerary_activity WHERE id::text LIKE '0190da7a-%'
UNION ALL SELECT 'bài check-in', count(*) FROM community_check_in WHERE owner_id::text LIKE '0190da7a-%'
UNION ALL SELECT 'lượt thích bài', count(*) FROM community_post_like WHERE account_id::text LIKE '0190da7a-%'
UNION ALL SELECT 'bình luận', count(*) FROM community_comment WHERE author_id::text LIKE '0190da7a-%'
UNION ALL SELECT 'thích bình luận', count(*) FROM community_comment_like WHERE account_id::text LIKE '0190da7a-%'
UNION ALL SELECT 'lưu chuyến, lưu bài', (SELECT count(*) FROM community_saved_trip WHERE account_id::text LIKE '0190da7a-%')
    + (SELECT count(*) FROM community_saved_check_in WHERE account_id::text LIKE '0190da7a-%')
UNION ALL SELECT 'lưu địa điểm', count(*) FROM community_saved_place WHERE account_id::text LIKE '0190da7a-%'
UNION ALL SELECT 'đánh giá', count(*) FROM community_review WHERE account_id::text LIKE '0190da7a-%';
\if :ghi
COMMIT;
\echo DA GHI
\else
ROLLBACK;
\echo CHI THU, KHONG GHI GI
\endif
