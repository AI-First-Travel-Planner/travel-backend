# 2026-12-18 · TASK-050 xem hồ sơ người khác

## Quyết định

- Ghi nhận: Bình bảo "oke làm đi" sau khi TASK-049 merge (#87, spec #86) → làm TASK-050 (chain CH-046-community 5/20). Ghim `specs/` 367cccb.
- **Type B, TC-01:** phiếu ghi `mock:user-b` xem `mock:user-a` ⇒ `isFollowedBy = true`. Theo contract §3.1, `isFollowedBy` là "người này đang theo dõi bạn"; dữ liệu §5 là `mock:user-b` theo dõi `mock:user-a`, nên từ phía user-b: `isFollowing = true`, `isFollowedBy = false`. Test viết theo contract, phiếu TC-01 sửa ở PR travel-spec đi kèm (registry TASK-050). `isFollowedBy = true` được kiểm ở chiều ngược lại (user-a xem user-b), khớp TC-02.
- Tra theo tên sai định dạng ⇒ `404` (contract §2.1 chỉ có `404`), không `422`.
- Hồ sơ rút gọn khi mình đã chặn: giữ `profileVisibility` thật của người kia; `bio`, số đếm `null`, các cờ khác `false`.
- Người gọi là chính họ (theo id hay tên) ⇒ như `GET /me/profile`.
- `CommunityProfileRepository.relation` đọc thẳng ba bảng theo dõi, chặn, ẩn trong một truy vấn (FR-T050-4); ghi chú phải sửa cùng khi đổi nghĩa chặn (/code-review).

## Việc đã làm

- `GET /community/profiles/{accountId}`, `GET /community/profiles/by-username/{username}`.
- `ProfileResponse.of(ProfileView)`.

## Rà giao dịch

- Chỉ đọc, một giao dịch; không ghi.

## Bằng chứng

- Test đỏ trước: 80f4fb2; code xanh: 7846a4f.
- `./gradlew build` xanh: 1068 test, 0 lỗi (commit 7846a4f). Test cộng đồng 70/70.
- /code-review: 3 điểm nhỏ (TC-01 lệch phiếu, journal, truy vấn quan hệ trùng luật chặn) xử lý ở journal này, ghi chú code và PR travel-spec.
