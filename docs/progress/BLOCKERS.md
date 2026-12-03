# BLOCKERS — afp-backend

> Hook SessionStart in 30 dòng đầu file này mỗi phiên — giữ mục **đang mở** ở trên. Một dòng ≤ 200 ký tự.
> Nhãn: **A** code · **B** spec sai/thiếu · **C** đầu ra AI · **EXT** chờ bên ngoài · **DEC** chờ quyết định.

## Mục Lục
1. [Danh sách Blockers](#danh-sách-blockers)

## Danh sách Blockers

| ID | Nhãn | Ngày | Vấn đề | Chặn | Chủ | Trạng thái |
|---|---|---|---|---|---|---|
| B-02 | DEC | 23/10 | Dữ liệu địa điểm chưa chốt (ADR-E04); AI đã chốt Gemini (ADR-E03) | FL-07, 11, 13, 14, 35 | Chủ dự án + Backend TL | Mở · hạn trước khi dựng tích hợp thật |
| B-07 | DEC | 01/12 | `PlaceSyncService`/`DestinationController` cần thêm cột `latitude`, `longitude`, `place_sync_*`, `image_*` vào `destination` và `is_public` vào `trip` | Đồng bộ place/ảnh nền, public trip | Backend TL | Mở · chờ duyệt schema (code ở `be9eda9`) |
| B-08 | DEC | 01/12 | Module `rag/` (18 file) cần extension `pgvector` (đã gỡ ở BUG-002 theo ADR-E02 Decision 8) | API-22..27 RAG | Backend TL + chủ dự án | Mở · chờ ADR cho `pgvector` (code ở `be9eda9`) |
| B-09 | DEC | 01/12 | Thêm `spring-ai-starter-model-google-genai*` + adapter thật dưới `app.experimental.*` (mặc định tắt/mock) | Bật Gemini, Overpass, Mapbox, Wikimedia | Backend TL | Mở · chờ TL duyệt rule #5 & ADR-E03/E04/E05 |
| B-02 | DEC | 23/10 | Nhà cung cấp AI + dữ liệu địa điểm chưa chốt (ADR-E03, E04) | FL-07, 11, 13, 14, 35 | Chủ dự án + Backend TL | Mở · hạn trước khi dựng tích hợp thật |
| B-03 | EXT | 23/10 | Chưa có dữ liệu mẫu 1 điểm đến cho walking skeleton | Nhóm Luồng AI | P4 | Mở · hạn trước khi mở closed testing |
| B-05 | EXT | 13/11 | INT-02 dữ liệu địa điểm: chỉ có `MockPlaceSource` (TASK-008, 60 địa điểm mẫu tên chung); `INTEGRATION_PLACES=real` không khởi động | Staging `real` cuối nhóm Luồng AI | Backend TL + P4 | Mở · chờ ADR-E04 |
| B-06 | EXT | 01/12 | INT-01 AI: có adapter Gemini (`INTEGRATION_AI=real`); ghim `gemini-3.5-flash-lite` (Bình chốt ghim chính thức 02/12; `gemini-3.8-flash` trả 503 khi gọi thử), chưa chạy EVAL-01, chưa đọc điều khoản OQ-27 | Staging `real`, EVAL-01 | Backend TL + chủ dự án | Mở · ADR-E03 Accepted, mã mô hình đã chốt |
| B-04 | DEC | 23/10 | Rule 02 đã điền (E02, E05). Còn: rule 03 chờ TL xác nhận cây package Java; rule 05 còn `<điền>` ở lint, trạng thái migration, eval | Audit harness | Backend TL | Mở · hạn trước khi dựng scaffold |
| B-01 | DEC | 23/10 | Stack máy chủ chưa chốt (ADR-E02) | Mọi task code | Backend TL | Đóng 26/10 · ADR-E02 `Accepted` (Sang duyệt) |
