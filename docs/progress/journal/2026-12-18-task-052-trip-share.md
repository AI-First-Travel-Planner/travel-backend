# 2026-12-18 · TASK-052 chia sẻ chuyến ba mức, đổi link

## Quyết định

- Ghi nhận: Bình bảo "làm đi" sau khi TASK-051 merge (#89, spec #88) → làm TASK-052 (chain CH-046-community 7/20). Ghim `specs/` 6d68906.
- `WEB_BASE_URL` mặc định `http://localhost:8080` theo phiếu §11 (chờ CQ-CM-04). Staging phải đặt biến này, nếu không `linkUrl` trỏ localhost; đã thêm vào `.env.example`.
- `PUT`, `link-rotation` khoá chia sẻ dòng chuyến (`TripService.lockForRead`) trước khi ghi: xoá chuyến hay ghi lịch trình không xen giữa (/code-review). `GET` chỉ đọc, không khoá.
- `caption` chỉ khoảng trắng ⇒ coi như `null` (xoá). Vắng `caption` ⇒ giữ; có mặt mà `null` ⇒ xoá (contract §2.5).
- `content_updated_at` chỉ đổi khi `level`, `caption`, `showDates`, `showCost` đổi; đổi link không đổi (phiếu §11, CQ-CM-02).
- Dữ liệu mẫu §5 (`…c0001`, `…c0002`, `…c0003`) chưa thêm vào seeder: cần chuyến và lịch trình mẫu của `mock:user-a`, `mock:user-b`, mà seeder hiện không có. Để TASK-054 (xem chuyến) thêm cùng dữ liệu xem.

## Việc đã làm

- V23 `community_shared_trip`, `community_link_access` (cascade theo chuyến, tài khoản).
- `GET`, `PUT /community/trips/{tripId}/share`, `POST …/share/link-rotation` (`Idempotency-Key`, `IdempotentExecution.run`).
- `LinkTokens` 16 byte `SecureRandom`, base64url 22 ký tự. Mã lỗi `COMMUNITY_TRIP_NOT_SHAREABLE`, `COMMUNITY_SHARE_PRIVATE`.

## Rà giao dịch

- Chết giữa chừng: mỗi lần ghi một giao dịch; đổi link chốt bản ghi idempotency cùng giao dịch.
- Chồng request: `INSERT … ON CONFLICT (trip_id) DO NOTHING` rồi `SELECT … FOR UPDATE`, token sinh một lần.
- Ghi lỗi: chuyến bị xoá giữa chừng ⇒ khoá dòng chuyến chặn, người đến sau nhận `404 TRIP_NOT_FOUND`.

## Bằng chứng

- Test đỏ trước: 4de5952; code xanh: d91a6af, 3d8ddf1.
- `./gradlew build` xanh: 1083 test, 0 lỗi (commit 3d8ddf1). `TripShareIT` 9/9.
- /code-review: 3 điểm (WEB_BASE_URL, xoá chuyến giữa chừng, kiểm lịch trình không khoá) đã xử lý.
