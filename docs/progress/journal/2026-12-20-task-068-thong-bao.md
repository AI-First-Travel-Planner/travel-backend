# 2026-12-20 · TASK-068 · Hộp thông báo trong app

## Quyết định
- Ghi nhận: Bình chốt 20/12/2026 trong thread backend → làm hộp thông báo trước, đẩy FCM sau; thông báo cộng đồng luôn vào hộp, công tắc chỉ cho đẩy; "làm gộp luôn đi" (gộp lượt thích ngay); "mấy phần còn lại tôi oke" (câu màn khoá cố định, máy nhận đẩy ở domain `notification`, giữ 90 ngày/200). Ghi vào `notification-api.md` §7 (CQ-NT-01…04), cùng PR spec CR-009. Không treo hard rule nào.

## Làm
- `V34__notification.sql`: `notification`, `notification_actor` (người làm, nhiều dòng khi gộp), trigger xoá thông báo cộng đồng hết người làm, `notification_settings`.
- Module `notification`: §2.1–2.4 hộp thông báo, §2.6 công tắc, việc dọn 90 ngày mỗi giờ.
- `community` phát `FollowCreated`, `PostLiked` (chỉ khi thêm dòng mới), `CommentCreated`; `planner` phát `PlanJobSucceeded` trong giao dịch lưu phương án. `NotificationRecorder` nghe sau commit, ghi trong giao dịch riêng, khoá advisory theo người nhận; lỗi chỉ log id.
- Đọc bỏ người làm bị chặn hai chiều; đích `available` qua `CommunityNotificationQueries`, `PlanOptionService.jobsWithPendingOptions`, `AccountService.exists`.

## Kết quả
- `NotificationIT` 13/13, `NotificationTextsTest` 2/2. `./gradlew build` xanh: 1226 test, 0 lỗi.
- Review: REQUEST CHANGES ⇒ đã sửa: tách commit `test` / `feat` / `docs`, thêm ca bài bỏ chia sẻ ⇒ `available = false`, sửa Javadoc `jobsWithPendingOptions`. Chưa có test riêng cho "chặn lúc tạo" và "người được trả lời không còn xem được bài": qua API, người bị chặn không thích, bình luận, theo dõi được, nên hai nhánh này chỉ là chặn phòng hờ.
- Chưa làm: §2.5 máy nhận đẩy, gửi FCM, giới hạn 60 lần/giờ (task sau).
