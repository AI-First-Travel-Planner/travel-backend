# Nạp dữ liệu

[← Về README](../../README.md)

Các lệnh nạp chạy một lượt rồi thoát; mã 0 là đạt. Tệp sai thì không ghi gì. Chữ tiếng Việt hiện sai trong PowerShell: chạy `$env:JAVA_TOOL_OPTIONS="-Dstdout.encoding=UTF-8"` và `chcp 65001` trước lệnh.

## Địa điểm (`data/places/<code>.json`)

```powershell
.\gradlew.bat bootRun --args="--app.places.command=validate --app.places.file=data/places/ha_noi.json --server.port=0"
```

Thay `validate` bằng `load` để ghi. Chỉ chạy `load` lúc máy chủ không có người dùng. `load` từ chối nếu tệp bỏ địa điểm đang nằm trong lịch trình đã lưu hoặc phương án chờ chọn.

## Ảnh địa điểm (`data/places/photos/<code>.json`)

```powershell
.\gradlew.bat bootRun --args="--app.places.command=validate-photos --app.places.file=data/places/photos/ha_noi.json --server.port=0"
```

Thay `validate-photos` bằng `load-photos` để tải ảnh lên kho rồi ghi CSDL. Chạy sau khi nạp địa điểm, cần `INTEGRATION_MEDIA=cloudinary`, `CLOUDINARY_URL` và `MEDIA_FOLDER` đúng môi trường. Lỗi giữa chừng thì chạy lại, ảnh đã tải được dùng tiếp.

## Ảnh điểm đến (`data/destinations/photos.json`)

```powershell
.\gradlew.bat bootRun --args="--app.destination-photos.command=validate --app.destination-photos.file=data/destinations/photos.json --server.port=0"
```

Một tệp cho cả 6 điểm đến, tối đa 4 ảnh mỗi nơi, ảnh đầu là ảnh đại diện. Thay `validate` bằng `load` để tải ảnh lên kho rồi ghi CSDL; cần các biến kho ảnh như ảnh địa điểm. Ảnh phải ngang và rộng từ 1.200 px. Nơi không có trong tệp sẽ mất ảnh cũ. Không chạy hai lệnh `load` cùng lúc trên một môi trường.

## Bảng chặng liên tỉnh (`data/intercity/intercity-legs.json`)

Thời gian máy bay, tàu, xe khách giữa 6 điểm đến, dùng cho gợi ý thứ tự điểm đến và chặng liên tỉnh trong lịch trình.

```powershell
.\gradlew.bat bootRun --args="--app.intercity.command=validate --app.intercity.file=data/intercity/intercity-legs.json --server.port=0"
```

Thay `validate` bằng `load` để ghi (thay toàn bộ bảng). Khi `INTEGRATION_ROUTES` khác `mock`, lệnh `load` tính thêm dòng ô tô bằng Vietmap (tối đa 30 lượt gọi).
