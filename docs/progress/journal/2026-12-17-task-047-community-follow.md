# 2026-12-17 · TASK-047 theo dõi, bỏ theo dõi

## Quyết định

- Ghi nhận: Bình bảo "làm đi" sau khi TASK-046 merge (#84, spec #83) → làm TASK-047 (chain CH-046-community 2/20). Ghim `specs/` 1e59ec5 (`community-api.md` v0.1.2).
- `PairLock.key` = 64 bit đầu SHA-256 của hai id đã sắp thứ tự; khoá bằng `pg_advisory_xact_lock` trong giao dịch ghi. TASK-048 dùng cùng khoá cho chặn.
- Kiểm tồn tại tài khoản qua `AccountService.exists` (thêm mới), không đọc bảng `account`. Người kia xoá tài khoản giữa lúc kiểm và lúc ghi ⇒ khoá ngoại chặn ⇒ `404 COMMUNITY_PROFILE_NOT_FOUND`.
- `DELETE /follow` kiểm như `PUT`: chính mình ⇒ `422 COMMUNITY_FOLLOW_SELF`, không có ⇒ `404` (contract §2.2 liệt kê lỗi chung cho cả hai).
- Dữ liệu mẫu (`mock:user-b` theo dõi `mock:user-a`) chỉ thêm lúc hồ sơ `mock_user_2` vừa được tạo, và chỉ khi tài khoản `mock:user-a` có id cố định: bỏ theo dõi rồi khởi động lại không bị thêm lại, tài khoản đăng ký lại với id khác không làm hỏng khởi động (/code-review).
- `409 COMMUNITY_BLOCKED` của §2.2 chưa có: bảng chặn thuộc TASK-048, phiếu đó thêm kiểm vào `CommunityFollowService.follow`.
- `CommunityMyProfileIT` (TASK-046): `reset` thêm xoá `community_follow`, vì dữ liệu mẫu mới (`mock:user-b` theo dõi `mock:user-a`) làm số người theo dõi của hồ sơ trống khác 0. Chỉ đổi dữ liệu dựng, không đổi giá trị mong đợi; dữ liệu mẫu theo dõi do `CommunityFollowIT` kiểm.

## Việc đã làm

- V20 `community_follow` (PK cặp, `CHECK` không tự theo dõi, index theo người được theo dõi), cascade hai phía theo `account`.
- `PUT`, `DELETE /community/profiles/{accountId}/follow` → `{ isFollowing, followerCount }`; hồ sơ người kia `private` ⇒ `followerCount = null`.
- `GET /me/profile` trả số người theo dõi, đang theo dõi đếm khi đọc; `CommunityAccess.summaries` điền `isFollowing`.
- Mã lỗi `COMMUNITY_PROFILE_NOT_FOUND`, `COMMUNITY_FOLLOW_SELF`.

## Rà giao dịch

- Chết giữa chừng: một câu ghi trong một giao dịch; lỗi ⇒ không ghi gì, khoá cặp nhả theo giao dịch.
- Chồng request: cùng cặp ⇒ tuần tự nhờ `PairLock`; lặp `PUT` ⇒ `ON CONFLICT DO NOTHING`, số không tăng (TC-01).
- Ghi lỗi: tài khoản bị xoá giữa chừng ⇒ khoá ngoại ⇒ `404`, không `500`.

## Bằng chứng

- Test đỏ trước: b1755df, f7a3636; code xanh: 1fdd99c, 9cb1685.
- `./gradlew build` xanh: 1038 test, 0 lỗi, 0 bỏ qua (commit 9cb1685). Test cộng đồng 40/40.
- /code-review: 2 điểm quan trọng + 3 điểm nhỏ (dữ liệu mẫu, test dữ liệu mẫu, ghi chú 409, journal) đã xử lý.
