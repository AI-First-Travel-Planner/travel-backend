# 30/12/2026 — TASK-184: tự chạy tiếp bước xoá người dùng Firebase

Căn cứ: TASK-184, issue 173, `account-api.md` v1.2.1 §2.9; specs ghim `19e9e0f`.

Ghi nhận: Bình chọn đường A của issue ngày 30/12/2026. Sang đồng ý Q1 (giữ `uid` quá 30 ngày khi Firebase lỗi kéo dài) và Q2 (giới hạn chờ 5 giây, 10 giây cho mọi lời gọi Firebase), Bình báo lại 30/12/2026.

## Đã làm
- V46: bảng `identity_deletion` giữ `uid` tới khi Firebase xoá xong. `deletion_log` vẫn chỉ có dấu băm.
- Giao dịch xoá dữ liệu ghi hàng chờ. App gọi lại cho dòng kẹt cũ thì dòng đó cũng vào hàng chờ.
- `IdentityDeleter` chạy mỗi phút: lấy từng dòng, lỗi thì hẹn lại sau 1, 5, 30 phút rồi mỗi 6 giờ và dừng lượt. Không bỏ dòng.
- Chốt xong gồm ghi `idp_deleted_at` và xoá dòng chờ trong một giao dịch, dùng chung cho request và bộ xoá.
- Mọi lời gọi Firebase có giới hạn 5 giây kết nối, 10 giây đọc.

## Ba câu hỏi giao dịch
| Câu hỏi | Kết quả | Test |
|---|---|---|
| Chết giữa chừng | Dòng chờ còn, hết 5 phút giữ chỗ thì làm lại | `recordingFails_rowKept_finishedAfterLease`, `appNeverCallsAgain_deleterFinishes` |
| Chồng nhau | App nhận `200`, một dòng `deletion_log` | `appCallsWhileDeleterIsCallingIdp_bothSucceed`, `appCallsAfterDeleterFinished_…` |
| Ghi lỗi | Hoàn cả giao dịch xoá, chưa gọi Firebase | `enqueueFails_500_nothingDeleted_idpNotCalled` |

Ca app gọi lại đúng lúc bộ xoá chốt được chặn bằng khoá dòng `deletion_log`, chưa có test riêng.

## Test
- Bước đỏ tại `9b9e879` trên máy ảo Linux: 23 test của `IdentityConfigTest`, `IdentityDeleterIT`, `DeleteAccountIT`, 13 đỏ như dự kiến, 10 ca còn lại xanh.
- Sau khi có code, trên máy phát triển: 17 test không cần Docker đạt.
- Toàn bộ test trên máy ảo Linux tại `50faeb8`, có Postgres/PostGIS thật: 1.972 test đạt, 0 lỗi, 0 bỏ qua.
- Sau đó ghép `main` `992e13e` (V45 của TASK-180 đã vào `main`, nên giữ V46). Toàn bộ test sau khi ghép: chưa có kết quả.
- Không sửa giá trị mong đợi của test cũ nào.

## Khác phiếu
Không có.

## Còn lại
- Sau khi triển khai, đếm dòng kẹt cũ trên staging bằng lệnh ở phiếu §6.5.
- Thử trên Firebase thật rằng email dùng lại được sau khi xoá.
