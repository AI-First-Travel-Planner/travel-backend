-- Gỡ bộ dữ liệu mẫu (mọi tài khoản có id 0190da7a-...). Chạy thử: -v ghi=0. Gỡ thật: -v ghi=1
-- Mặc định KHÔNG xoá dòng nào của tài khoản thật: tài khoản mẫu đã được người thật thích, bình luận, lưu, theo dõi,
-- nhắn tin... thì giữ nguyên và liệt kê ra. -v ca_dau_vet=1 mới gỡ hết, kèm các tương tác đó của người thật.
\set ON_ERROR_STOP on
\encoding UTF8
\if :{?ghi}
\else
\set ghi 0
\endif
\if :{?ca_dau_vet}
\else
\set ca_dau_vet 0
\endif
SET client_min_messages = warning;
BEGIN;
SET LOCAL lock_timeout = '10s';
SET LOCAL statement_timeout = '120s';
CREATE TEMP TABLE che_do ON COMMIT DROP AS SELECT :'ca_dau_vet' = '1' AS go_het;

-- Người thật không chen thêm tương tác giữa lúc đếm và lúc xoá (chỉ chặn ghi, vài giây; đọc vẫn chạy).
LOCK TABLE community_follow, community_block, community_hidden_author, community_hidden_post, community_report,
    community_link_access, community_trip_copy, community_saved_trip, community_saved_check_in, community_post_like,
    community_comment, community_comment_like, chat_conversation, chat_message IN SHARE ROW EXCLUSIVE MODE;

CREATE FUNCTION pg_temp.la_mau(id uuid) RETURNS boolean LANGUAGE sql IMMUTABLE AS
$$ SELECT COALESCE(id::text LIKE '0190da7a-%', false) $$;
CREATE FUNCTION pg_temp.la_that(id uuid) RETURNS boolean LANGUAGE sql IMMUTABLE AS
$$ SELECT id IS NOT NULL AND id::text NOT LIKE '0190da7a-%' $$;

-- Số dòng gắn với tài khoản thật ở mọi bảng trỏ tới account (tự dò theo khoá ngoại, kể cả bảng thêm sau này).
CREATE FUNCTION pg_temp.dem_that() RETURNS TABLE (cot text, so bigint) LANGUAGE plpgsql AS $$
DECLARE r record;
BEGIN
    FOR r IN SELECT c.conrelid::regclass AS bang, a.attname FROM pg_constraint c
        JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = c.conkey[1]
        WHERE c.contype = 'f' AND c.confrelid = 'account'::regclass LOOP
        cot := r.bang || '.' || r.attname;
        EXECUTE format('SELECT count(*) FROM %s WHERE pg_temp.la_that(%I)', r.bang, r.attname) INTO so;
        RETURN NEXT;
    END LOOP;
    cot := 'account.id';
    SELECT count(*) INTO so FROM account WHERE pg_temp.la_that(id);
    RETURN NEXT;
END $$;
CREATE TEMP TABLE truoc ON COMMIT DROP AS SELECT * FROM pg_temp.dem_that();

CREATE TEMP TABLE bai ON COMMIT DROP AS
SELECT id, owner_id FROM community_shared_trip WHERE pg_temp.la_mau(owner_id)
UNION ALL SELECT id, owner_id FROM community_check_in WHERE pg_temp.la_mau(owner_id);

CREATE TEMP TABLE dau_vet ON COMMIT DROP AS
WITH cham_bai AS (
    SELECT post_id AS id, 'thích bài' AS viec FROM community_post_like WHERE pg_temp.la_that(account_id)
    UNION ALL SELECT post_id, 'bình luận' FROM community_comment WHERE pg_temp.la_that(author_id)
    UNION ALL SELECT post_id, 'ẩn bài' FROM community_hidden_post WHERE pg_temp.la_that(account_id)
    UNION ALL SELECT shared_trip_id, 'lưu chuyến' FROM community_saved_trip WHERE pg_temp.la_that(account_id)
    UNION ALL SELECT check_in_id, 'lưu bài' FROM community_saved_check_in WHERE pg_temp.la_that(account_id)
    UNION ALL SELECT shared_trip_id, 'chép chuyến' FROM community_trip_copy WHERE pg_temp.la_that(account_id)
    UNION ALL SELECT shared_trip_id, 'mở link' FROM community_link_access WHERE pg_temp.la_that(account_id)
    UNION ALL SELECT target_id, 'báo cáo bài' FROM community_report WHERE pg_temp.la_that(reporter_id)
    UNION ALL SELECT post_id, 'gửi bài trong tin nhắn' FROM chat_message WHERE pg_temp.la_that(sender_id)
), cham_binh_luan AS (
    SELECT parent_comment_id AS id, 'trả lời' AS viec FROM community_comment WHERE pg_temp.la_that(author_id)
    UNION ALL SELECT comment_id, 'thích bình luận' FROM community_comment_like WHERE pg_temp.la_that(account_id)
    UNION ALL SELECT target_id, 'báo cáo bình luận' FROM community_report WHERE pg_temp.la_that(reporter_id)
)
SELECT b.owner_id AS account_id, c.viec FROM cham_bai c JOIN bai b USING (id)
-- Bình luận mẫu được chạm: giữ người viết, người viết câu gốc và chủ bài
UNION ALL SELECT x.account_id, c.viec FROM cham_binh_luan c JOIN community_comment m USING (id)
    LEFT JOIN community_comment g ON g.id = m.parent_comment_id LEFT JOIN bai b ON b.id = m.post_id
    CROSS JOIN LATERAL (VALUES (m.author_id), (g.author_id), (b.owner_id)) x(account_id) WHERE pg_temp.la_mau(x.account_id)
UNION ALL SELECT followee_id, 'theo dõi' FROM community_follow WHERE pg_temp.la_mau(followee_id) AND pg_temp.la_that(follower_id)
UNION ALL SELECT follower_id, 'theo dõi' FROM community_follow WHERE pg_temp.la_mau(follower_id) AND pg_temp.la_that(followee_id)
UNION ALL SELECT blocked_id, 'chặn' FROM community_block WHERE pg_temp.la_mau(blocked_id) AND pg_temp.la_that(blocker_id)
UNION ALL SELECT author_id, 'ẩn người đăng' FROM community_hidden_author WHERE pg_temp.la_mau(author_id) AND pg_temp.la_that(account_id)
UNION ALL SELECT target_account_id, 'báo cáo' FROM community_report WHERE pg_temp.la_mau(target_account_id) AND pg_temp.la_that(reporter_id)
UNION ALL SELECT target_id, 'báo cáo' FROM community_report WHERE pg_temp.la_mau(target_id) AND target_type = 'account' AND pg_temp.la_that(reporter_id)
UNION ALL SELECT low_account_id, 'nhắn tin' FROM chat_conversation WHERE pg_temp.la_mau(low_account_id)
UNION ALL SELECT high_account_id, 'nhắn tin' FROM chat_conversation WHERE pg_temp.la_mau(high_account_id);

\echo --- Tài khoản mẫu có dấu vết của người thật ---
SELECT p.username, v.viec, count(*) AS so_lan FROM dau_vet v JOIN community_profile p USING (account_id) GROUP BY 1, 2 ORDER BY 1, 2;

DELETE FROM account a WHERE pg_temp.la_mau(a.id)
    AND ((SELECT go_het FROM che_do) OR NOT EXISTS (SELECT 1 FROM dau_vet v WHERE v.account_id = a.id));

DO $$
DECLARE lech text;
BEGIN
    IF NOT (SELECT go_het FROM che_do) THEN
        SELECT string_agg(cot || ': ' || t.so || ' -> ' || s.so, ', ') INTO lech
        FROM truoc t JOIN pg_temp.dem_that() s USING (cot) WHERE t.so <> s.so;
        IF lech IS NOT NULL THEN
            RAISE EXCEPTION 'lệnh gỡ chạm dòng của tài khoản thật, đã huỷ: %', lech;
        END IF;
    END IF;
END $$;
\echo --- Dòng của người thật bị gỡ theo (trống nếu không chọn ca_dau_vet) ---
SELECT cot, t.so AS truoc, s.so AS sau FROM truoc t JOIN pg_temp.dem_that() s USING (cot) WHERE t.so <> s.so;
\echo --- Còn lại sau lượt này ---
SELECT 'tài khoản mẫu' AS loai, count(*) FROM account WHERE pg_temp.la_mau(id)
UNION ALL SELECT 'bài mẫu', (SELECT count(*) FROM community_shared_trip WHERE pg_temp.la_mau(id))
    + (SELECT count(*) FROM community_check_in WHERE pg_temp.la_mau(id))
UNION ALL SELECT 'ảnh mẫu', count(*) FROM media WHERE pg_temp.la_mau(id)
UNION ALL SELECT 'tài khoản thật', count(*) FROM account WHERE pg_temp.la_that(id);
\if :ghi
COMMIT;
\echo DA GO
\else
ROLLBACK;
\echo CHI THU, KHONG GO GI
\endif
