# 2026-12-09 — TASK-033 tính lại chặng khi sửa tay

## Quyết định
- Ghi nhận: Bình chốt làm tính lại chặng khi sửa tay ("làm đi") → `PUT …/activities` tính lại chặng nội thành của ngày bị sửa, thay hành vi FR-T030-10 (chỉ bỏ). Không treo luật nào.
- Test `ItineraryEditLegsIT` của TASK-030 TC-12 (`tc12_putChangesDay1_…`) kỳ vọng ngày 1 chỉ còn chặng `intercity`. Hành vi này bị thay bởi phiếu TASK-033 đã ký (FR-T033-1 → 3), nên test được viết lại thành `task033_tc01_tc02_…`: ngày 1 có chặng `intracity` mới, ngày 2 giữ nguyên id chặng. Người duyệt PR xác nhận.
- Gọi tuyến ngoài giao dịch: giao dịch lưu commit trước, tính chặng không giữ khoá, giao dịch thứ hai ghi khi `version` chưa đổi. Ghi chặng không tăng `version`.

## Đã làm
- `ItineraryLegRecalculator`: đọc ngày bị sửa, tính chặng bằng `RouteService.forJob` (phương tiện của chuyến đi, không có thì của hồ sơ), ghi kèm đường vẽ.
- `ItineraryEditService.saveActivities`: lưu → tính lại → trả lịch trình đọc lại; lỗi khi tính chặng chỉ log, lần sửa vẫn thành công.

## Kiểm
- TC-01 → TC-06, TC-08 ở `ItineraryEditLegsIT`; TC-07, TC-09 ở `ItineraryLegRecalculatorTest`. TC-08 gọi thẳng `recalculate` với `version` cũ (IT thay vì unit — cần CSDL).
- Build toàn bộ: 741 test, 0 lỗi.

## Rà giao dịch
- Chết giữa hai giao dịch: lần sửa đã lưu, ngày đó không có chặng tới lần sửa sau (như trước phiếu).
- Hai lần lưu chồng: lần cũ thấy `version` đổi thì không ghi (TC-08).
- Ghi chặng lỗi: log cảnh báo, response là lịch trình đã lưu không có chặng ngày đó.
