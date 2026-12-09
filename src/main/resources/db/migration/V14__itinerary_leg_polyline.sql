-- TASK-032 · FR-BE-42, AC-BE-29.5: đường vẽ polyline5 lưu cùng chặng với phút, mét của cùng kết quả tuyến.
-- NULL được: chặng không có tuyến, và chặng lưu trước V14 (bản đồ trả unavailable).
ALTER TABLE itinerary_leg ADD COLUMN encoded_polyline text;
