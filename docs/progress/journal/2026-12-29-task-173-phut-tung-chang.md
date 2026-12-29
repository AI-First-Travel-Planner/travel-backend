# 29/12/2026 — TASK-173: số phút từng chặng khi đề xuất thứ tự điểm đến

Căn cứ: TASK-173 (travel-backend issue 115), `route-api.md` v0.3 (CASC-E-045).

## Đã làm
- `GET /routing/destination-order` trả thêm `inputLegs`, `suggestedLegs`: id hai đầu và số phút từng chặng liền nhau, lấy nguyên từ bảng `intercity_leg`.
- Thiếu dữ liệu: `inputLegs` vẫn có, đúng chặng thiếu là `null`; `suggestedLegs = null`.
- Field cũ, cách chọn thứ tự, mã lỗi giữ nguyên. Không có migration, không thêm truy vấn.

## Test
- Mới: 5 ca (3 ở `DestinationOrderPlannerTest`, 2 ở `DestinationOrderIT`), viết trước code. Không sửa test cũ nào.
- Toàn bộ test trên máy: 1.841 test, 0 lỗi, 0 bỏ qua (29/12/2026).

## Còn lại
- Sau khi PR spec merge: ghim `specs/` vào commit spec đó.
- Sau khi lên staging: báo sha ở issue 115 để App đối chiếu; App mở phiếu hiện lại thời gian từng chặng.
- Sau khi PR backend merge: `registry.md` đổi "chưa code" ở dòng `destination-order` thành số PR.
- Rà soát độc lập: APPROVE.
