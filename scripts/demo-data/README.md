# Bộ dữ liệu mẫu cho bản demo

Người, chuyến đi, lời kể, bình luận, lượt thích và **đánh giá sao đều là dữ liệu mẫu, không phải ý kiến của khách thật** về địa điểm có thật. Đánh giá chỉ gắn với điểm tham quan, không gắn với quán ăn hay khách sạn, không chê nơi nào. Nhận ra tài khoản mẫu bằng tiền tố id `0190da7a-`.

| Tệp | Việc |
|---|---|
| `content.py` | Chữ: người, chuyến đi, check-in, bình luận, đánh giá |
| `places-with-photo.txt` | `source_ref` của nơi đang có ảnh kèm giấy phép |
| `generate.py` | Sinh `load.sql` (cùng đầu vào thì ra cùng một tệp) từ các tệp `load-*.sql` và `data/places` |
| `load.sql` | Nạp. Tệp sinh ra, đừng sửa tay |
| `remove.sql` | Gỡ |

```
python scripts/demo-data/generate.py
psql "<kết nối>" -v ghi=0 -f scripts/demo-data/load.sql      # thử, không ghi
psql "<kết nối>" -v ghi=1 -f scripts/demo-data/load.sql      # ghi
psql "<kết nối>" -v ghi=0 -f scripts/demo-data/remove.sql    # xem sẽ gỡ gì
psql "<kết nối>" -v ghi=1 -f scripts/demo-data/remove.sql    # gỡ
```

- Mọi dòng có id bắt đầu bằng `0190da7a-`, hoặc thuộc về tài khoản có id như vậy. Nạp lại không sinh thêm dòng.
- Mỗi lệnh là một giao dịch. Thiếu nơi, thiếu ảnh, trùng username với người thật, hay sai thứ tự thời gian thì huỷ cả lượt.
- Tài khoản mẫu không có trên Firebase nên không đăng nhập được, không có thiết bị nên không nhận thông báo đẩy.
- **Gỡ mặc định không xoá dòng nào của người thật.** Tài khoản mẫu đã được người thật thích, bình luận, lưu, theo dõi, nhắn tin thì được giữ và liệt kê. Muốn gỡ hết, kèm các tương tác đó: thêm `-v ca_dau_vet=1`.
- Ảnh check-in dùng lại ảnh của chính nơi đó trong `place_photo` (Wikimedia Commons, CC hoặc public domain), cuối bài có tên tác giả và giấy phép. `media` và `place_photo` trỏ cùng một ảnh trong kho: **đừng thay hay xoá ảnh địa điểm khi bộ mẫu còn trong CSDL**.
- Lịch trình không gọi AI hay dịch vụ bản đồ. Chặng nội thành để "Chưa có dữ liệu tuyến".
