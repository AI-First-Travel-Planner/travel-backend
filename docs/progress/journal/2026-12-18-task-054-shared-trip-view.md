# 2026-12-18 · TASK-054 xem chuyến được chia sẻ, quyền xem chung

## Quyết định

- Ghi nhận: Bình bảo "làm đi" sau khi TASK-053 merge (#91, spec #90) → làm TASK-054 (chain CH-046-community 9/20). Ghim `specs/` cb4e4f9.
- `SharedTripAccess`: hàm `canView` và điều kiện SQL `visibleSql` giữ khớp nhau; `SharedTripAccessTest` kiểm hàm, `SharedTripViewIT` kiểm SQL.
- Lịch trình đọc theo lô: tách `ItineraryService.view` thành `compose` (một lần truy vấn ngày, hoạt động, chặng, địa điểm cho cả lô) + `composeOne`. Đường của chủ (`GET …/itinerary`, sửa tay, ghim) gọi `compose` với một chuyến, hành vi không đổi.
- Lịch trình không dựng được (địa điểm bị gỡ, OQ-BE-12): trang người đăng bỏ chuyến đó; xem một chuyến vẫn lỗi như `GET …/itinerary` của chủ (/code-review). `pagination.total` vẫn đếm chuyến bị bỏ.
- Dữ liệu mẫu §5 (hẹn từ TASK-052): mỗi module tự ghi bảng của mình (`TripMockSeeder`, `ItineraryMockSeeder`, `CommunityMockSeeder`), tránh đọc ghi thẳng bảng module khác (CR-007 §3). Chuyến mẫu `…d0001`–`…d0003`; token mẫu `mock-link-0001`, `mock-link-0003` cho hai chuyến `public` (cột `link_token` bắt buộc khi khác `private`). Lịch mẫu dùng id địa điểm mock nên chỉ dựng khi `INTEGRATION_PLACES=mock`; không dựng thì bỏ chia sẻ `c0001`, `c0002` (/code-review).
- Bình luận mẫu của `c0001` (§5) chưa có: bảng bình luận thuộc TASK-057.
- Phiếu §5 ghi `{ items, pagination }` cho trang người đăng; code trả `data` là mảng như mọi danh sách (`_conventions.md`), như TASK-053.
- `MySharesIT` (TASK-053): `reset` xoá chuyến chia sẻ mẫu sau `seed()`. Chỉ đổi dữ liệu dựng, không đổi giá trị mong đợi.

## Việc đã làm

- `GET /community/shared-trips/{id}`, `…/by-link/{token}` (ghi `community_link_access` chỉ khi token vẫn là link hiện tại), `GET /community/profiles/{id}/shared-trips`.
- `SharedTripMapper`: chỉ field §3.4; `showDates = false` ⇒ mọi ngày `null`; `showCost = false` ⇒ `costEstimate`, `place.price` `null`; số thích, bình luận, lưu trả `0`, `false`, `null`.
- `TripDirectory` (trip), `SharedItineraryReader` (itinerary): đọc không kiểm chủ, theo lô. `PostReportTarget` cho `targetType = post`. Mã lỗi `COMMUNITY_SHARED_TRIP_NOT_FOUND`.

## Rà giao dịch

- Chết giữa chừng: mỗi lần đọc một giao dịch; `by-link` ghi một dòng quyền.
- Chồng request: đổi link chen giữa ⇒ câu ghi quyền lọc theo token hiện tại, không ghi quyền cho link cũ; mở lại ⇒ `ON CONFLICT DO UPDATE`.
- Ghi lỗi: chuyến bị xoá giữa chừng ⇒ `INSERT … SELECT` không ghi gì, dựng bỏ dòng ⇒ `404`.

## Bằng chứng

- Test đỏ trước: fd7bb61, bb28705; code xanh: 6ebc088, a808c45.
- `./gradlew build` xanh: 1101 test, 0 lỗi (commit a808c45). `SharedTripViewIT` 11/11, `SharedTripAccessTest` 4/4.
- /code-review: 2 điểm quan trọng (một chuyến lỗi làm hỏng cả danh sách; lịch mẫu khi địa điểm thật) đã sửa.
