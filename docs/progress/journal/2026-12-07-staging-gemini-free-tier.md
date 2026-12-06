# 2026-12-07 · Staging bật Gemini thật bằng gói miễn phí

- Ghi nhận: Bình chốt 07/12/2026 ("bật gemini thật", "oke hợp lí") → staging đặt `INTEGRATION_AI=real` với khoá Gemini **gói miễn phí** (chưa bật thanh toán) để kiểm luồng tạo phương án trước cổng M3.
- Lệch ADR-E03: ADR chọn gói trả phí vì ở gói miễn phí nội dung gửi lên có thể được nhà cung cấp dùng để cải thiện sản phẩm. Chấp nhận tạm vì staging chỉ có tài khoản thử và dữ liệu chuyến đi giả.
- Giới hạn: hạn mức request thấp; vượt ⇒ `429`, job tạo phương án `failed`. Không cho nhiều người thử cùng lúc.
- Điều kiện gỡ: bật thanh toán cho dự án của khoá **trước khi** giảng viên hoặc người ngoài nhóm tự dùng staging. Theo dõi ở BLOCKERS B-06.
- `INTEGRATION_PLACES` giữ `mock` (đổi `real` phải xoá dữ liệu chuyến đi, TASK-021 §6).
- Kết quả chạy thử: ghi ở `DEPLOYS.md`.
