# 2026-12-31 · TASK-180 · Ảnh ngoài kho cho điểm tham quan

Căn cứ: TASK-180 bản sửa 31/12 (CR-020 §8), `place-api.md` v0.10 §3.7, đang chờ duyệt ở travel-spec PR 296.

- Việc đã làm: bỏ điều kiện chỉ lấy ảnh ngoài kho cho quán ăn, chỗ ở; điểm tham quan chưa có ảnh ở kho cũng dùng ảnh này khi bật cờ. Sửa chú thích, README. Không có migration.
- Quyết định: ngày 31/12/2026 Bình được hỏi có đồng ý đẩy nhánh sửa backend này và mở PR ở travel-backend, kèm PR sửa quy định ở travel-spec không. Bình trả lời nguyên văn: "oke". **Sang chưa duyệt**, chờ ở travel-spec PR 296.
- Giá trị mong đợi của test cũ có đổi: TC-04 (AC-T180-4) từ `attraction_neverUsesExternalPhoto`, `photos` rỗng, thành `attraction_usesExternalPhoto`, có một ảnh ngoài kho. Đây là hệ quả của quy định mới. Câu hỏi cho Bình không nêu riêng việc sửa test, nên cần Bình hoặc Sang xác nhận trước khi merge.
- Còn lại: merge travel-spec PR 296 trước, ghim specs, rồi mới merge PR code. Chú thích trong V45 vẫn ghi "quán ăn, chỗ ở" vì không sửa migration đã chạy.
- Bằng chứng DoD: toàn bộ test xanh ở `067404c`: 2.346 test, 0 đỏ, 0 bỏ qua. Sau đó chỉ thêm journal và sửa một chú thích trong test.
