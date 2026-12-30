# 30/12/2026 — TASK-171: che nơi tự thêm ở La Cà, chuyến chia sẻ và khi xoá chuyến

Căn cứ: TASK-171 (CR-019 §5.5), `assistant-api.md` v0.4 §3.6, `community-api.md` v0.1.4 §2.9, 3.4, `trip-api.md` v0.4 §2.6; specs ghim `19e9e0f`.

## Đã làm
- La Cà: AI chỉ nhận nhãn "Nơi tự thêm" và khoảng giờ. Che ở một chỗ, `ReplyRunner.tripInput`.
- Nhờ dời, chuyển ngày, bỏ, thay nơi tự thêm thì trả `not_supported`, không nhắc tên. Nơi đó đứng yên khi nơi trước bị lùi giờ.
- Chuyến chia sẻ lọc nơi tự thêm trước rồi mới đếm, chủ chuyến xem cũng vậy.
- Bản chép đã lọc sẵn từ TASK-170, phiếu này thêm test giữ.
- Xoá chuyến: khoá chuyến, xoá kết quả lưu theo `Idempotency-Key` của chuyến, rồi xoá chuyến, trong một giao dịch. Dòng đang bị giao dịch khác khoá thì bỏ qua.
- Không sửa `prompts/`, không có migration.

## Test
- Viết test trước: 4 ca đơn vị đỏ khi chưa có code (3 ở `ChangeDraftTest`, 1 ở `AssistantEvalTest`).
- Sau khi có code, 1.199 test không cần Docker đạt, 0 lỗi, 0 bỏ qua.
- Toàn bộ test trên máy ảo Linux tại `e460ac4`, specs `19e9e0f`: 1.992 test đạt, 0 lỗi, 0 bỏ qua, gồm ca mới ở `AssistantIT`, `SharedTripViewIT`, `TripCopyIT`, `DeleteTripIT`. Các ca này chỉ chạy sau khi đã có code, nên chưa thấy đỏ trước.
- Không sửa giá trị mong đợi của test cũ, không sửa ca cũ trong `cases.json`.

## Cách hiểu ở chỗ phiếu chưa nói rõ
- `not_supported` cho nơi tự thêm xét trước mọi lý do khác, không chỉ trước `pinned`. Nơi tự thêm ở ngày đã qua cũng trả `not_supported`.
- Lần thêm nơi đã có dòng idempotency nhưng chưa vào giao dịch lúc chuyến bị xoá thì dòng đó mất theo, lần thêm nhận `409 COMMON_IDEMPOTENCY_IN_PROGRESS`. Gửi lại cùng key nhận `404`. Phiếu chưa nêu trường hợp này.
