-- TASK-169 (CR-019, trip-api.md v0.4 §3.1): toạ độ trung tâm của điểm đến, để bản đồ ghim vị trí mở đúng nơi.
ALTER TABLE destination
    ADD COLUMN lat double precision,
    ADD COLUMN lng double precision,
    ADD CONSTRAINT ck_destination_coordinates CHECK ((lat IS NULL) = (lng IS NULL));

-- Nguồn tra ngày 29/12/2026. OpenStreetMap: © những người đóng góp OpenStreetMap, ODbL.
UPDATE destination SET lat = 21.028333, lng = 105.854041 WHERE code = 'ha_noi';   -- OpenStreetMap node 74132064
UPDATE destination SET lat = 16.068501, lng = 108.224024 WHERE code = 'da_nang';  -- OpenStreetMap node 369487028
UPDATE destination SET lat = 15.879586, lng = 108.331941 WHERE code = 'hoi_an';   -- OpenStreetMap node 110506070
UPDATE destination SET lat = 11.940242, lng = 108.437576 WHERE code = 'da_lat';   -- OpenStreetMap node 369486906
UPDATE destination SET lat = 10.775556, lng = 106.701944 WHERE code = 'tp_hcm';   -- Wikidata Q1854, P625
UPDATE destination SET lat = 10.348189, lng = 107.075335 WHERE code = 'vung_tau'; -- OpenStreetMap node 369487044
