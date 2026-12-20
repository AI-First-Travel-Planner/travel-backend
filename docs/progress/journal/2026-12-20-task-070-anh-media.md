# 2026-12-20 · TASK-070 · Tải ảnh dùng chung (module `media`)

## Quyết định
- Ghi nhận: Bình chốt thứ tự RD 20/12/2026 (ảnh → thông báo → tối ưu lịch trình → trợ lý AI); thông báo đã xong ⇒ làm ảnh theo `media-api.md` v0.1.1, ADR-E11. Không treo hard rule nào.
- Theo Bình chốt 19/12/2026 trong ADR-E11: gọi Cloudinary bằng `RestClient`, tự ký (mục 8 đường 1); nhận kết quả kiểm bằng hỏi lại theo lịch (mục 9 đường 1); demo dùng kiểm nội dung giả.
- Chốt ở TASK (contract §5 giao cho TASK): ảnh mẫu từ chối khi dùng kho thật = bản lưu đúng 7 × 7 px; kho giả coi tệp mở đầu bằng `MOCKREJECT` là ảnh 7 × 7 px.
- Chữ ký tải lên không lưu ở đâu (§3.4), kể cả bản ghi idempotency: thêm `@Idempotent(codec = …)`; §2.1 lưu body không có `signature`, phát lại thì ký lại từ chính tham số đã lưu.
- Kho nhận chữ ký tới 1 giờ ⇒ mọi lần xếp xoá ở kho có mốc xoá lại cuối = lúc tạo ảnh + 65 phút, phòng app tải lại bằng chữ ký cũ sau khi ảnh đã bị xoá.
- Chưa có contract gắn ảnh: "đối tượng giữ ảnh" hỏi qua giao diện `MediaHolders`, chưa có hiện thực ⇒ mọi ảnh "không được giữ", dọn sau 24 giờ.

## Làm
- `V36__media.sql`: `media` (CHECK theo enum §3.3, `store_public_id` tách khỏi `id`), `media_store_deletion` (không FK, có `final_sweep_at`).
- `integrations/media`: `MediaStorage`; `CloudinaryMediaStorage` (ký SHA-256, Admin API đọc tài nguyên + `image_metadata`, `destroy` kèm `invalidate=true`, URL ký 8 ký tự); `MockMediaStorage` + đường nhận tệp giả `/mock/media/upload` (kiểm chữ ký, 1 giờ, 10 MB, tổng 200 MB, không ghi đè) và `/mock/media/files/{token}`; `MediaModeration` `mock|cloudinary`; `MediaIntegrationConfig` (prod không chạy bản giả).
- Module `media`: §2.1–2.4; kiểm kho ngoài giao dịch, đổi trạng thái có điều kiện; tối đa 60 lượt §2.1/giờ (khoá giao dịch theo tài khoản); `MediaModerationPoller` (mỗi giây, quá 60 giây ⇒ `moderation_timeout`); `MediaStoreDeleter` (mỗi phút, lùi 1, 5, 30 phút, 6 giờ, bỏ sau 7 ngày); `MediaCleanupJob` (mỗi giờ, 24 giờ).
- Idempotency: `IdempotencyInterceptor.doNotStoreResult()` cho `409 MEDIA_UPLOAD_MISSING` (§2.2 quy tắc 6); `IdempotentBodyCodec`.
- Xoá tài khoản: `AccountDeletionParticipant`; media chép mã ảnh vào hàng chờ xoá trước khi FK cascade xoá bản ghi.
- `ErrorCode` 8 mã `MEDIA_*`, `ApiPaths`, `SecurityConfig` (mở `/mock/media/**`), `application.yaml`, `.env.example` (`INTEGRATION_MEDIA`, `INTEGRATION_MEDIA_MODERATION`, `CLOUDINARY_URL`, `MEDIA_FOLDER`), rule 02, 03, `MIGRATIONS.md`.

## Kết quả
- `MediaIT` 15/15, `CloudinarySigningTest` 3/3. `./gradlew test` xanh: 1254 test, 0 lỗi.
- Review: REQUEST CHANGES ⇒ đã sửa: xoá lại ở kho sau 65 phút (ảnh tải lại bằng chữ ký cũ), khoá đếm 60 lượt/giờ, `forStorage` lỗi thì không lưu, tệp quá cỡ multipart ⇒ 400, `Clock` cho `destroy`.
- Thử với Cloudinary thật (backend local, kiểm nội dung giả): chữ ký tải lên SHA-256 được nhận; URL xem ký SHA-256 32 ký tự bị `401` ⇒ đổi sang 8 ký tự, `url` và `thumbUrl` trả `200`. Không đổi cài đặt tài khoản. GPS không còn trong ảnh tải về; ảnh 7 × 7 px `moderation_failed`; `complete` khi chưa có tệp `409`, tải lên rồi gọi lại cùng khoá `200`; xoá ảnh ⇒ URL cũ `404` sau khoảng 43 giây.
- Thử ảnh HEIC thật (CQ-ME-01): 1 ảnh HEIC chụp từ iPhone, có GPS ⇒ lưu JPEG, không còn GPS/EXIF, `url`, `thumbUrl` trả `200`; xoá ⇒ `404` sau khoảng 1 phút.
- Chưa kiểm: kiểm nội dung thật (CQ-ME-05).
