# 30/12/2026 — TASK-180: ảnh Google Maps cho quán ăn, chỗ ở ở bản demo nội bộ

Căn cứ: TASK-180 (CR-020), `place-api.md` v0.8 §3.7; specs ghim `524bce4`.

## Đã làm
- V45: bảng riêng `place_external_photo`, tách khỏi `place_photo` để gỡ hết bằng một lệnh. CSDL chỉ nhận link `lh3.googleusercontent.com`, nguồn "Google Maps", có trang nguồn.
- Cờ `PLACES_EXTERNAL_PHOTOS`, mặc định tắt. Tắt thì không đọc bảng này, response như trước.
- Nơi đã có ảnh ở kho thì giữ ảnh ở kho. Điểm tham quan không dùng ảnh ngoài.
- Ảnh ngoài: `author` là "Google Maps", `license` và `licenseUrl` là `null`, `sourceUrl` là trang nơi đó trên Google Maps.

## Test
- Viết test trước (`b905f4c`), code sau (`f9683c1`). Không sửa giá trị mong đợi của test cũ nào.
- Toàn bộ test, sau khi ghép `main` có #174, #175: 1.964 test, 0 lỗi, 0 bỏ qua (chạy trên máy, vì GitHub Actions chưa chạy được).

## Lưu ý
- Chỉ dùng cho demo nội bộ. Trước khi cho người ngoài nhóm dùng: tắt cờ và xoá hết bảng (BRULE-ATP-50, CR-020).
- Google có thể đổi hoặc chặn link bất cứ lúc nào, khi đó thẻ không có ảnh.
- Merge không tự hiện ảnh: phải nạp dữ liệu và bật cờ trên staging.
