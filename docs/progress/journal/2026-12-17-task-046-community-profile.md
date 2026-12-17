# 2026-12-17 · TASK-046 hồ sơ cộng đồng của mình và kiểm tên người dùng

## Quyết định

- Ghi nhận: Bình bảo "bắt đầu code đi" sau khi travel-spec #82 merge (ee0d3ad, chain CH-046-community 1/20) → làm TASK-046 theo `community-api.md` v0.1.1 §2.1. Ghim `specs/` ee0d3ad.
- Contract §5 gọi `mock:user`, `mock:user-2`; bộ mock tài khoản dùng `mock:user-a`, `mock:user-b`. Đọc `mock:user` = user-a, `mock:user-2` = user-b (id `…0a0002`).
- `CommunityProfileRepository` viết bằng `JdbcTemplate` (như `SignInAttemptStore`), không thêm entity JPA; `upsert` bằng `ON CONFLICT (account_id)`.
- `profileVisibility` sai giá trị ⇒ `422 COMMON_VALIDATION_FAILED` fieldError `profileVisibility` (contract chỉ liệt kê ba trường kia; giá trị enum sai suy ra cùng mã).
- `CommunityMockSeeder` chạy ở `ApplicationReadyEvent` để sau seeder tài khoản (`ApplicationRunner`).
- Test đồng thời đổi tài khoản thứ hai từ `mock:phone-user` sang `mock:user-unverified`: `mock:phone-user` trả `401` (cần token phiên), không phải lỗi của tính năng. Chỉ đổi người gọi, không đổi kỳ vọng.

## Việc đã làm

- V19 `community_profile` (`UNIQUE (username)`, `CHECK` định dạng, mức xem), cascade theo `account`.
- `GET`, `PUT /community/me/profile`; `GET /community/usernames/{username}/availability`. Số đếm trả `0` tới TASK-047, TASK-059.
- `CommunityAccess.summaries` (dựng `ProfileSummary` theo lô) cho các phiếu sau. Mã lỗi `COMMUNITY_USERNAME_TAKEN`.

## Rà giao dịch

- Chết giữa chừng: một câu `INSERT … ON CONFLICT` trong một giao dịch; lỗi ⇒ không ghi gì.
- Chồng request: hai người cùng tên ⇒ cả hai kiểm thấy trống, `UNIQUE` chặn người sau ⇒ `DuplicateKeyException` ⇒ `409` (TC-05). Hai `PUT` đầu cùng tài khoản gặp nhau ở `ON CONFLICT (account_id)`.
- Ghi lỗi: kiểm hợp lệ trước khi mở giao dịch; `422` không ghi dòng (TC-04).

## Bằng chứng

- `./gradlew build`: 1026 test, 0 lỗi, 0 bỏ qua (commit 8619d68).
