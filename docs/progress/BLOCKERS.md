# BLOCKERS — afp-backend

> Hook SessionStart in 30 dòng đầu file này mỗi phiên — giữ mục **đang mở** ở trên. Một dòng ≤ 200 ký tự.
> Nhãn: **A** code · **B** spec sai/thiếu · **C** đầu ra AI · **EXT** chờ bên ngoài · **DEC** chờ quyết định.

| ID | Nhãn | Ngày | Vấn đề | Chặn | Chủ | Trạng thái |
|---|---|---|---|---|---|---|
| B-02 | DEC | 23/10 | Dữ liệu địa điểm chưa chốt (ADR-E04); AI đã chốt Gemini (ADR-E03) | FL-07, 11, 13, 14, 35 | Chủ dự án + Backend TL | Đóng 06/12 · ADR-E04 `Accepted` 03/12 (OSM + nhập tay có nguồn) |
| B-03 | EXT | 23/10 | Chưa có dữ liệu mẫu 1 điểm đến cho walking skeleton | Nhóm Luồng AI | P4 | Đóng 06/12 · `data/places/ha_noi.json` 30 địa điểm, nạp bằng `load` (TASK-020, 021) |
| B-05 | EXT | 13/11 | INT-02 dữ liệu địa điểm: code `real` đã có (`DbPlaceSource`, TASK-021) nhưng staging còn `INTEGRATION_PLACES=mock`; mới có dữ liệu Hà Nội | Staging `real`, demo M3 | Backend TL + P4 | Mở · đổi `real` phải xoá chuyến đi trên staging (TASK-021 §6) |
| B-06 | EXT | 01/12 | INT-01 AI: có adapter Gemini (`INTEGRATION_AI=real`); ghim `gemini-3.5-flash-lite` (Bình chốt ghim chính thức 02/12; `gemini-3.8-flash` trả 503 khi gọi thử), chưa chạy EVAL-01, chưa đọc điều khoản OQ-27 | Staging `real`, EVAL-01 | Backend TL + chủ dự án | Mở · 07/12 staging bật `real` bằng khoá gói **miễn phí** (chỉ tài khoản thử, dữ liệu giả); bật thanh toán trước khi người ngoài nhóm dùng (ADR-E03 chọn gói trả phí) |
| B-04 | DEC | 23/10 | Rule 02 đã điền (E02, E05). Còn: rule 03 chờ TL xác nhận cây package Java; rule 05 còn `<điền>` ở lint, trạng thái migration, eval | Audit harness | Backend TL | Mở · hạn trước khi dựng scaffold |
| B-01 | DEC | 23/10 | Stack máy chủ chưa chốt (ADR-E02) | Mọi task code | Backend TL | Đóng 26/10 · ADR-E02 `Accepted` (Sang duyệt) |
