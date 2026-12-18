# BLOCKERS — afp-backend

> Hook SessionStart in 30 dòng đầu file này mỗi phiên — giữ mục **đang mở** ở trên. Một dòng ≤ 200 ký tự.
> Nhãn: **A** code · **B** spec sai/thiếu · **C** đầu ra AI · **EXT** chờ bên ngoài · **DEC** chờ quyết định.

| ID | Nhãn | Ngày | Vấn đề | Chặn | Chủ | Trạng thái |
|---|---|---|---|---|---|---|
| B-06 | EXT | 01/12 | Gemini `real` trên staging, bật thanh toán 08/12; chưa chạy EVAL-01, chưa đọc OQ-27 | EVAL-01 | Backend TL + chủ dự án | Mở · EVAL-01 đã chạy 10–17/12 (#66, #70, #82); còn chấm 3 người, OQ-27 |
| B-04 | DEC | 23/10 | Rule 02 đã điền (E02, E05). Còn: rule 03 chờ TL xác nhận cây package Java; rule 05 còn `<điền>` ở lint, trạng thái migration, eval | Audit harness | Backend TL | Mở · hạn trước khi dựng scaffold |
| B-05 | EXT | 13/11 | Staging places `real` từ 07/12, mới có Hà Nội; thiếu 5 điểm đến | AC-F34.1 | Backend TL + P4 | Đóng 19/12 · 6 điểm đến, 342 địa điểm (#55, #72), nạp staging 12/12 |
| B-02 | DEC | 23/10 | Dữ liệu địa điểm chưa chốt (ADR-E04); AI đã chốt Gemini (ADR-E03) | FL-07, 11, 13, 14, 35 | Chủ dự án + Backend TL | Đóng 06/12 · ADR-E04 `Accepted` 03/12 (OSM + nhập tay có nguồn) |
| B-03 | EXT | 23/10 | Chưa có dữ liệu mẫu 1 điểm đến cho walking skeleton | Nhóm Luồng AI | P4 | Đóng 06/12 · `data/places/ha_noi.json` 30 địa điểm, nạp bằng `load` (TASK-020, 021) |
| B-01 | DEC | 23/10 | Stack máy chủ chưa chốt (ADR-E02) | Mọi task code | Backend TL | Đóng 26/10 · ADR-E02 `Accepted` (Sang duyệt) |
