-- Chặng liên tỉnh: số liệu lấy từ bảng intercity_leg như lúc chọn phương án.
INSERT INTO itinerary_leg (id, day_id, scope, from_destination_id, to_destination_id, transport_mode, duration_minutes,
    distance_meters, source, is_estimate, source_updated_at, route_status)
SELECT m.id, m.day_id, 'intercity', m.from_destination_id, m.to_destination_id, m.transport_mode, l.duration_minutes,
    l.distance_meters, COALESCE(left(l.source_name, 64), 'Chưa có dữ liệu chặng liên tỉnh'), true, l.updated_at, 'unavailable'
FROM mau_intercity m LEFT JOIN intercity_leg l USING (from_destination_id, to_destination_id, transport_mode)
ON CONFLICT (id) DO NOTHING;

-- Ảnh check-in dùng lại ảnh có giấy phép của chính nơi đó (cùng kho, cùng cách ký URL). Bài ghi tác giả và giấy phép.
CREATE TEMP TABLE mau_anh ON COMMIT DROP AS
SELECT c.id AS check_in_id, c.n, c.owner_id, c.created_at, f.position, f.public_id, f.width, f.height, f.author, f.license
FROM mau_check_in c JOIN place_photo f ON f.place_id = c.place_id AND f.position = 0
WHERE f.author IS NOT NULL AND f.source_url LIKE 'https://commons.wikimedia.org/%'
    AND (f.license LIKE 'CC%' OR f.license = 'Public domain');
DO $$
DECLARE thieu text;
BEGIN
    SELECT string_agg(p.name, ', ') INTO thieu FROM mau_check_in c JOIN place p ON p.id = c.place_id
    WHERE NOT EXISTS (SELECT 1 FROM mau_anh a WHERE a.check_in_id = c.id);
    IF thieu IS NOT NULL THEN
        RAISE EXCEPTION 'nơi chưa có ảnh kèm giấy phép: %', thieu;
    END IF;
END $$;
INSERT INTO media (id, account_id, kind, status, moderation, content_type, size_bytes, width, height, store_public_id,
    upload_expires_at, created_at, processing_at, moderation_checked_at, ready_at, updated_at)
SELECT ('0190da7a-0000-7000-8009-' || lpad(n::text, 12, '0'))::uuid, owner_id, 'checkin', 'ready', 'passed', 'image/jpeg',
    1, width, height, public_id, created_at, created_at - interval '5 minutes', created_at - interval '4 minutes',
    created_at - interval '3 minutes', created_at - interval '3 minutes', created_at - interval '3 minutes'
FROM mau_anh ON CONFLICT (id) DO NOTHING;
INSERT INTO community_check_in (id, owner_id, place_id, destination_id, story, visibility, is_verified, visited_on,
    version, created_at, updated_at)
SELECT c.id, c.owner_id, c.place_id, p.destination_id,
    c.story || E'\n\nẢnh: ' || a.author || ' (' || a.license || '), Wikimedia Commons.', c.visibility, false, c.visited_on, 1,
    c.created_at, c.created_at
FROM mau_check_in c JOIN place p ON p.id = c.place_id JOIN mau_anh a ON a.check_in_id = c.id
ON CONFLICT (id) DO NOTHING;
INSERT INTO community_check_in_photo (check_in_id, position, media_id)
SELECT check_in_id, 1, ('0190da7a-0000-7000-8009-' || lpad(n::text, 12, '0'))::uuid FROM mau_anh
ON CONFLICT (check_in_id, position) DO NOTHING;
