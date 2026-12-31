# 31/12/2026 · TASK-215, 216 · Tìm bạn theo một phần tên, ảnh nơi khi check-in

Hợp đồng: `community-api.md` v0.5 §2.1, §3.16. Nguồn: issue #185 (Sang chốt 30/12), #191 mục 2. Không có migration.

## Cách làm
- Tên hiển thị ở module account, tên người dùng ở module community, nên `ProfileSearchService` so trong bộ nhớ trên mọi hồ sơ công khai. Vài nghìn người thì đủ nhanh; nhiều hơn mới cần cột tìm riêng.
- Giới hạn 60 lượt trong 60 giây đếm trong bộ nhớ, khởi động lại thì đếm lại.
- `coverPhoto` dùng lại `PhotoResponse.coverOf`, ảnh đã có sẵn khi đọc địa điểm nên không thêm truy vấn.

## Test
- Mới: `ProfileSearchIT` (5), `CheckInSuggestionIT.coverPhoto_inEveryGroup_nullWithoutPhoto`. Không đổi kỳ vọng test cũ.
