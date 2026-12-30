# 30/12/2026 — TASK-186: danh sách địa điểm xếp theo số lượt đánh giá

Căn cứ: TASK-186, `place-api.md` v0.9 §2.1 (CASC-E-052).

## Đã làm
- `GET …/destinations/{destinationId}/places` xếp theo số lượt đánh giá, rồi điểm, rồi `id`; thiếu thì xếp sau.
- Thứ tự này chỉ dùng trong `PlaceService.search`. Ứng viên gửi AI, chọn quán, chọn chỗ ở, nơi gần đó có thứ tự riêng nên không đổi.

## Test
- Viết test trước (`9f2ce7a`), code sau (`55ee977`).
- Đổi giá trị mong đợi của hai test cũ kiểm đúng thứ tự cũ: `PlaceServiceTest` (danh sách mặc định) và `PlaceSearchIT` (đọc cả danh sách). Ba nơi đầu của dữ liệu mẫu Hội An đổi chỗ; giá trị từng trường giữ nguyên.
- Toàn bộ test: 2.013 test, 0 lỗi, 0 bỏ qua (chạy trên máy, vì GitHub Actions chưa chạy được).

## Lùi lại
- Hoàn tác PR rồi deploy. Không có migration hay dữ liệu phải sửa.
