# 2026-12-18 · TASK-048 chặn, bỏ chặn, danh sách đã chặn

## Quyết định

- Ghi nhận: Bình bảo "làm đi" sau khi TASK-047 merge (#85, spec #84) → làm TASK-048 (chain CH-046-community 3/20). Ghim `specs/` b79cc14.
- Theo dõi kiểm chặn **sau** `PairLock.lock`: người gọi đang chặn ⇒ `409 COMMUNITY_BLOCKED`; người kia chặn người gọi ⇒ `404 COMMUNITY_PROFILE_NOT_FOUND` (FR-T048-3).
- Bỏ theo dõi người đã chặn mình cũng ⇒ `404` (contract §2: bị chặn thì gọi thẳng theo id trả `*_NOT_FOUND`), để không lộ số người theo dõi của người chặn (/code-review).
- `GET /me/blocks` trả `data` là mảng + `pagination` ở envelope như các danh sách khác (`_conventions.md` §3, `TripController`); phiếu §5 viết `{ items, pagination }` là cách gọi tắt.
- `CommunityAccess.summaries(ids, viewer, excludeBlocked)` thêm cho các phiếu sau; danh sách đã chặn dùng bản không lọc.

## Việc đã làm

- V21 `community_block` (PK cặp, `CHECK` không tự chặn, index theo người bị chặn và theo người chặn + thời điểm), cascade hai phía theo `account`.
- `PUT`, `DELETE /community/blocks/{accountId}`, `GET /community/me/blocks`.
- Chặn xoá theo dõi hai chiều trong cùng giao dịch có `PairLock`.

## Rà giao dịch

- Chết giữa chừng: chèn chặn và xoá theo dõi trong một giao dịch; lỗi ⇒ không ghi gì.
- Chồng request: chặn và theo dõi cùng cặp tuần tự nhờ `PairLock` (TC-05, 50 vòng, không còn dòng theo dõi).
- Ghi lỗi: người kia xoá tài khoản giữa chừng ⇒ khoá ngoại ⇒ `404`, không `500`.

## Bằng chứng

- Test đỏ trước: f32b250, 1bcf9d9; code xanh: 277aa8c, b3a72e1.
- `./gradlew build` xanh: 1048 test, 0 lỗi (commit b3a72e1). Test cộng đồng 50/50.
- /code-review: 1 điểm quan trọng (bỏ theo dõi người đã chặn mình lộ số người theo dõi) đã sửa kèm test; 2 điểm nhỏ (journal, registry) xử lý ở journal này và PR travel-spec.
