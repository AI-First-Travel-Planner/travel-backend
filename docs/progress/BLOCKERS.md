# BLOCKERS — afp-backend

> Hook SessionStart in 30 dòng đầu file này mỗi phiên — giữ mục **đang mở** ở trên. Một dòng ≤ 200 ký tự.
> Nhãn: **A** code · **B** spec sai/thiếu · **C** đầu ra AI · **EXT** chờ bên ngoài · **DEC** chờ quyết định.

| ID | Nhãn | Ngày | Vấn đề | Chặn | Chủ | Trạng thái |
|---|---|---|---|---|---|---|
| B-02 | DEC | 23/10 | Dữ liệu địa điểm chưa chốt (ADR-E04); AI đã chốt Gemini (ADR-E03) | FL-07, 11, 13, 14, 35 | Chủ dự án + Backend TL | Mở · hạn trước khi dựng tích hợp thật |
| B-03 | EXT | 23/10 | Chưa có dữ liệu mẫu 1 điểm đến cho walking skeleton | Nhóm Luồng AI | P4 | Mở · hạn trước khi mở closed testing |
| B-05 | EXT | 13/11 | INT-02 dữ liệu địa điểm: chỉ có `MockPlaceSource` (TASK-008, 60 địa điểm mẫu tên chung); `INTEGRATION_PLACES=real` không khởi động | Staging `real` cuối nhóm Luồng AI | Backend TL + P4 | Mở · chờ ADR-E04 |
| B-06 | EXT | 01/12 | INT-01 AI: có adapter Gemini (`INTEGRATION_AI=real`); ghim `gemini-3.5-flash-lite` (Bình chốt ghim chính thức 02/12; `gemini-3.8-flash` trả 503 khi gọi thử), chưa chạy EVAL-01, chưa đọc điều khoản OQ-27 | Staging `real`, EVAL-01 | Backend TL + chủ dự án | Mở · ADR-E03 Accepted, mã mô hình đã chốt |
| B-04 | DEC | 23/10 | Rule 02 đã điền (E02, E05). Còn: rule 03 chờ TL xác nhận cây package Java; rule 05 còn `<điền>` ở lint, trạng thái migration, eval | Audit harness | Backend TL | Mở · hạn trước khi dựng scaffold |
| B-01 | DEC | 23/10 | Stack máy chủ chưa chốt (ADR-E02) | Mọi task code | Backend TL | Đóng 26/10 · ADR-E02 `Accepted` (Sang duyệt) |
