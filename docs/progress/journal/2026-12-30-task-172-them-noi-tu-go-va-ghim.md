# 30/12/2026 — TASK-172: thêm nơi tự gõ tên, nơi ghim trên bản đồ; hoàn tác

Căn cứ: TASK-172 (CR-019 §5.8), `itinerary-api.md` v0.20 §2.8, 2.11, 3.14, `place-api.md` v0.7 §3.8; specs ghim `19e9e0f`.

## Đã làm
- `POST …/activities` nhận thêm `source = manual`, `pinned`. Nơi mới và hoạt động ghi cùng giao dịch, kèm kết quả theo `Idempotency-Key`.
- Kiểm tên, địa chỉ, toạ độ ở `CustomPlaceInput`: đếm độ dài theo mã Unicode, khoảng trắng không ngắt cũng là trống, từ chối ký tự rỗng. Lỗi không nhắc lại giá trị.
- Dòng "Chưa xếp giờ" của nơi tự thêm chỉ lưu id.
- `PUT …/activities` nhận nơi tự thêm của chính chuyến, kể cả đã bỏ khỏi lịch. Id đọc sau khi giữ khoá chuyến. `meals`, `lodgingOptions` vẫn không nhận.
- `toString` của body, của dữ liệu đã đọc không in tên, địa chỉ, toạ độ.
- Postman: thêm một request ghim nơi.
- Không có migration, không sửa `prompts/`.

## Test
- Viết test trước. Lượt đầu không biên dịch được vì chưa có `CustomPlaceInput` và mã lỗi mới, nên chưa thấy từng ca đỏ riêng.
- Sau khi có code, 1.257 test không cần Docker đạt, 0 lỗi, 0 bỏ qua.
- Toàn bộ test trên máy ảo Linux tại `c80f22f`, specs `19e9e0f`: 2.063 test đạt, 0 lỗi, 0 bỏ qua, gồm `ItineraryAddCustomIT` và `ItineraryAddIT`. Chưa chạy bộ Postman.
- Sửa một ca của test cũ: `ItineraryAddIT.tc05_malformedBody_commonValidation`, `source` từ `manual` thành `tour`, vẫn mong `422`. Lý do: `manual` nay hợp lệ, phiếu §10 đã báo trước. Bình chốt 30/12/2026, treo hard rule #3 cho riêng ca này. Không sửa giá trị mong đợi nào khác.

## Khác phiếu
- Sửa thêm `ItineraryCustomPlaceEntity` (ngoài §12): cần hàm tạo dòng mới.
- Không phải sửa `ItineraryController`: dữ liệu đi qua `NewPlace` như cũ.

## Cách hiểu ở chỗ phiếu chưa nói rõ
- Thiếu tên, tên hoặc địa chỉ không phải chuỗi: `ITINERARY_CUSTOM_PLACE_INVALID` tại trường đó, như tên trống. Thiếu `custom`, sai `kind` mới là `COMMON_VALIDATION_FAILED`.
- Nửa cặp thay thế Unicode bị từ chối như ký tự rỗng, vì CSDL không lưu được.
- `manual` kèm `coordinates` là `{}` cũng sai, vì khác `null`.
- Địa chỉ rỗng hoặc chỉ có dấu cách thì nhận và giữ nguyên.

## Còn lại
- Q1 (giới hạn số nơi mỗi chuyến) chưa làm, theo đề xuất của phiếu.
- `registry.md` chuyển `POST …/activities` thành đã làm sau khi merge (A1).
