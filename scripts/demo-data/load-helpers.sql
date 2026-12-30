-- Thiếu hoặc đã ẩn dù chỉ một nơi ⇒ dừng, không ghi gì. Khoá để nơi không bị ẩn giữa chừng.
CREATE TEMP TABLE mau_noi ON COMMIT DROP AS
SELECT p.source_ref, p.id FROM place p JOIN mau_can USING (source_ref) WHERE p.retired_at IS NULL FOR SHARE OF p;
DO $$
DECLARE thieu text;
BEGIN
    SELECT string_agg(source_ref, ', ') INTO thieu FROM mau_can WHERE source_ref NOT IN (SELECT source_ref FROM mau_noi);
    IF thieu IS NOT NULL THEN
        RAISE EXCEPTION 'CSDL thiếu nơi: %', thieu;
    END IF;
END $$;

CREATE FUNCTION pg_temp.z(t timestamptz) RETURNS text LANGUAGE sql STABLE AS
$$ SELECT to_char(t AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"') $$;

CREATE FUNCTION pg_temp.p(ref text) RETURNS uuid LANGUAGE sql STABLE AS
$$ SELECT id FROM mau_noi WHERE source_ref = ref $$;

-- Cùng hình dạng với PlaceResponse.forStorage; giá, giờ lấy từ dòng đang có trong CSDL.
CREATE FUNCTION pg_temp.card(ref text) RETURNS jsonb LANGUAGE sql STABLE AS $$
SELECT jsonb_build_object(
    'id', p.id, 'destinationId', p.destination_id, 'type', p.type, 'name', p.name,
    'coordinates', CASE WHEN p.location IS NOT NULL THEN
        jsonb_build_object('lat', ST_Y(p.location::geometry), 'lng', ST_X(p.location::geometry)) END,
    'interestTags', to_jsonb(p.interest_tags), 'dishes', to_jsonb(p.dishes),
    'openingHours', jsonb_build_object('status', p.opening_hours_status,
        'weekly', (SELECT jsonb_agg(jsonb_build_object('dayOfWeek', d.day_of_week, 'isClosed', d.closed, 'periods', d.periods)
                                    ORDER BY d.day_of_week)
                   FROM (SELECT o.day_of_week, bool_and(o.is_closed) AS closed,
                                COALESCE(jsonb_agg(jsonb_build_object('open', to_char(o.open_time, 'HH24:MI'),
                                    'close', to_char(o.close_time, 'HH24:MI')) ORDER BY o.open_time)
                                    FILTER (WHERE NOT o.is_closed), '[]'::jsonb) AS periods
                         FROM place_opening_period o WHERE o.place_id = p.id GROUP BY o.day_of_week) d),
        'closedDates', (SELECT COALESCE(jsonb_agg(c.closed_on ORDER BY c.closed_on), '[]'::jsonb)
                        FROM place_closed_date c WHERE c.place_id = p.id),
        'source', p.opening_hours_source, 'updatedAt', pg_temp.z(p.opening_hours_updated_at)),
    'visitDuration', jsonb_build_object('minutes', p.visit_minutes,
        'status', CASE WHEN p.visit_minutes IS NULL THEN 'unknown' ELSE 'known' END,
        'source', p.visit_source, 'updatedAt', pg_temp.z(p.visit_updated_at)),
    'price', jsonb_build_object('amountVnd', p.price_amount_vnd,
        'status', CASE WHEN p.price_amount_vnd IS NULL THEN 'unknown' ELSE 'known' END,
        'unit', p.price_unit, 'isEstimate', true, 'source', p.price_source, 'updatedAt', pg_temp.z(p.price_updated_at)),
    'rating', p.rating, 'ratingCount', p.rating_count, 'providerUrl', p.provider_url, 'source', p.source,
    'updatedAt', pg_temp.z(p.source_updated_at), 'address', p.address, 'category', p.category,
    'diningCategory', p.dining_category, 'coverPhoto', NULL, 'origin', 'catalog')
FROM place p WHERE p.id = pg_temp.p(ref) $$;

CREATE FUNCTION pg_temp.meal(meal text, hang int, chon boolean, ref text) RETURNS jsonb LANGUAGE sql STABLE AS
$$ SELECT jsonb_build_object('meal', meal, 'rank', hang, 'isSelected', chon, 'place', pg_temp.card(ref),
    'isUsedForCost', chon AND meal <> 'cafe') $$;

CREATE FUNCTION pg_temp.stay(dest text, refs text[]) RETURNS jsonb LANGUAGE sql STABLE AS
$$ SELECT jsonb_build_object('destinationId', dest, 'choices', jsonb_agg(jsonb_build_object('rank', i,
    'place', pg_temp.card(r), 'distance', jsonb_build_object('meters', NULL, 'status', 'unknown'),
    'isUsedForCost', i = 1) ORDER BY i)) FROM unnest(refs) WITH ORDINALITY AS x(r, i) $$;
