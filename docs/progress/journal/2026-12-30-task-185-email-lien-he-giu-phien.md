# 30/12/2026 — TASK-185: đổi email liên hệ mà vẫn giữ phiên đăng nhập

Căn cứ: TASK-185, CR-021, issue 172, `account-api.md` v1.3 §2.13–2.15; specs ghim `f195a5d`.

Ghi nhận: Bình chốt Q1, Q2 và cho sửa năm test cũ ngày 30/12/2026. PR phiếu và contract (travel-spec 257) do Bình merge cùng ngày.

## Đã làm
- `PUT`, `DELETE /account/me/contact-email` trả `{ customToken, verificationEmailSent, account }`, kể cả khi không có gì để đổi.
- Thư xác minh gửi bằng phiên mở từ `customToken` mới. Gửi lỗi vẫn `200`, `verificationEmailSent = false`.
- Lỗi khi Firebase đã đổi hoặc có thể đã đổi email: đổi Firebase về email cũ, luôn trả `503`.
- Gọi lại thì so email ở Firebase với CSDL, lệch thì sửa Firebase. §2.15 không nhận "đã xác minh" khi hai email khác nhau.
- `customToken` mang thời điểm cấp (`ct_iat`). Phiên mở bằng token cấp trước lần đặt lại mật khẩu nhận `401 AUTH_SESSION_REVOKED`.

## Ba câu hỏi giao dịch
| Câu hỏi | Kết quả | Test |
|---|---|---|
| Chết giữa chừng | Lần gọi sau sửa Firebase theo CSDL | `t185_tc07_…`, `t185_tc08_…` |
| Chồng nhau | Khoá dòng `account`; đổi về email cũ khi còn giữ khoá | Chưa có test riêng |
| Ghi lỗi | Đổi Firebase về email cũ, `503` | `t185_tc05_…`, `t185_tc06_…` |

Nếu lỗi đúng lúc commit thì việc đổi về chạy sau khi đã nhả khoá. Lần gọi lại sửa được ca này.

## Test
- Bước đỏ `dc22322`, trên máy phát triển: 19 test không cần Docker, 5 đỏ như dự kiến.
- Sau khi có code, trên máy phát triển: 35 test của gói `integrations.identity` đạt.
- Bước đỏ `dc22322` trên máy ảo Linux: 70 test của `ContactEmailIT`, `PhoneAccountIT` và hai lớp không cần Docker, 21 đỏ như dự kiến, gồm đúng năm test cũ được phép đổi.
- Toàn bộ test trên máy ảo tại `39e45f4`: 2.027 test, 1 đỏ (`t185_tc04_…`), không có test cũ nào đỏ. Địa chỉ giả lập `mail-down@example.com` trùng tài khoản seed nên nhận `409` đúng luật. Đã đổi sang `contact-mail-down@example.com`. Chạy lại toàn bộ sau khi sửa: chưa có kết quả.
- Đổi giá trị mong đợi của năm test cũ trong `ContactEmailIT`: `tc01`, `tc02`, `tc03`, `tc08`, `tc09`, đúng bảng ở phiếu §10.

## Khác phiếu
Địa chỉ giả lập gửi thư lỗi là `contact-mail-down@example.com`; phiếu TC-04 và `account-api.md` v1.3 §5 còn ghi `mail-down@example.com`, cần PR spec sửa theo.

## Còn lại
Thử trên staging với Firebase thật (phiếu §10): `ct_iat` còn sau khi làm mới phiên (A1), phiên sau khi bấm liên kết xác minh, thư tới hộp thư thật, hai máy cùng tài khoản.
