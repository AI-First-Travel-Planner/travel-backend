# 2026-12-16 · Hoàn tác PR #75 (dữ liệu địa điểm đợt 3)

## Quyết định

- Ghi nhận: Bình chốt revert PR #75 ngày 16/12/2026 trên thẻ "Có 37 tên địa điểm đã duyệt bị đè, đổi sang revert PR 75?", chọn "Revert PR 75 rồi làm lại" — "PR revert đưa main về đúng bản đợt 2 đã kiểm (khớp staging). Phần giá, giờ, thời lượng có ích làm lại ở PR riêng, giữ tên đợt 2." Không treo luật nào.

## Lý do

PR #75 (`aa34827`, 13 commit, 12 tệp `data/places/*.json`) merge không qua TASK, không review. `PlaceFileValidator` chạy trên `main` sau #75:

- `ha_noi.json`: 11 `sourceRef` mới dùng dấu `_` (`manual:ha_noi-...`), sai mẫu `manual:<slug>` ⇒ bộ kiểm từ chối cả tệp.
- `can_tho`, `hue`, `khanh_hoa`, `lao_cai`, `ninh_binh`, `quang_ninh`: không có trong bảng `destination` (V5 chỉ 6 điểm đến) ⇒ từ chối cả tệp; thêm 263 `sourceRef` sai định dạng.
- 37/37 tên đã duyệt ở `data/places/sources/ra-soat-ten-nhan-2026-12-12.json` (đợt 2, PR #72) bị đè bằng tên OSM thô (vd "Tượng đài V.I. Lênin" → "В.И. Ленину", "Dinh I Bảo Đại" → "Dinh Bao Dai 1").
- Giá, giờ mở cửa, thời lượng thêm mới không có tệp nguồn trong `data/places/sources/` (ADR-E04).

## Việc đã làm

- `git revert -m 1 aa34827`: `data/places/` về đúng cây của `e2d5694` (đợt 2, 342 địa điểm).
- Staging: kiểm bằng SQL ngày 16/12/2026 — 342 địa điểm (ha_noi 41), 0 tên OSM thô ⇒ chưa nạp #75, không cần nạp lại. Lần deploy #75 trên Railway đã Skip.

## Việc tiếp

- Làm lại phần giá, giờ, thời lượng cho 6 điểm đến hiện có ở PR mới theo TASK: giữ tên đợt 2, kèm tệp nguồn, `validate` 0 lỗi.
- `sourceRef` nhập tay dùng gạch ngang (`manual:ha-noi-...`).
- 6 tỉnh mới chờ mở rộng danh mục điểm đến (spec + migration + chặng liên tỉnh).

## Bằng chứng

- Cây `data/places/` sau revert trùng `e2d5694` (`git diff --stat e2d5694 HEAD` rỗng).
- `PlaceFileValidator` trên 6 tệp (bộ mã đích 6 điểm đến của V5): cả 6 tệp 0 lỗi, tổng 342 địa điểm. Chạy thẳng lớp kiểm, không qua `bootRun` vì máy không bật Docker.
- `StayChoicesEvalTest`: xanh. Các IT cần Testcontainers chưa chạy được trên máy (không có Docker), để CI chạy.
