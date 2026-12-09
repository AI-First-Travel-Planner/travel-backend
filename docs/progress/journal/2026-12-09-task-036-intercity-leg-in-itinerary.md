# 2026-12-09 — TASK-036 chặng liên tỉnh của phương án đọc bảng chặng liên tỉnh

## Quyết định
- Làm AC-BE-29.7 (PRD v1.4): chặng `intercity` lấy phương tiện từ `intercityTransport` của chuyến đi, thời lượng, khoảng cách, nguồn từ bảng `intercity_leg` (ADR-E05 sửa 09/12/2026 lần 2 S15–S17). `itinerary-api.md` v0.6 (CASC-E-016).
- Ghi nhận: Bình chốt 09/12/2026 (1a, 2a): chuyến đi đã chọn phương tiện mà bảng thiếu dòng ⇒ vẫn ghi phương tiện, thời lượng "chưa xác định"; nguồn chặng ghi theo nguồn của dòng (hãng, nhà xe, Vietmap). Ghi ở DECISIONS 09/12/2026, TASK-036 §6. Không treo luật nào.

## Đã làm
- `routing/application/IntercityLegLookup`: tra bảng theo phương tiện, một truy vấn mỗi job.
- `PlanningInput.intercityTransport` lấy từ chuyến đi; `PlanPipeline` điền chặng liên tỉnh của `DaySelection`; bộ xếp giờ lùi giờ bắt đầu ngày liên tỉnh theo số phút (đã có sẵn).
- `PlanOptionSnapshotFactory`: chặng `intercity` ghi phương tiện, phút, mét, nguồn; `cost` giữ `unknown` (CQ-IT-04), `routeStatus` luôn `unavailable`.

## Còn lại
- Phương án, lịch trình tạo trước phiếu này giữ nguyên.
