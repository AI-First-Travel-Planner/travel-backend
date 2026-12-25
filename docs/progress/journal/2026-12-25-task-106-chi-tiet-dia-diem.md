# 2026-12-25 · TASK-106 · API chi tiết địa điểm và nơi gần đó
- Việc đã làm: hai endpoint `place-api.md` v0.2 §2.2, §2.3; `address`, `category` trong `Place`; migration V38; tệp dữ liệu và bộ kiểm nhận địa chỉ, loại nơi, bài giới thiệu; Postman thêm 2 request.
- Quyết định nhỏ: khoảng cách tính trong mã trên danh sách địa điểm đang dùng, không truy vấn PostGIS. `PlaceSearchIT` thêm hai field vào tập field mong đợi theo contract v0.2.
- Còn lại: chưa nhập dữ liệu nên ba phần mới trả `null`. Nạp dữ liệu lên staging phải chờ xong hai lượt đo EVAL-01 của TASK-105.
- Bằng chứng DoD: `./gradlew build` xanh trên máy, 1499 test, 0 lỗi (CI hết phút tới 01/01/2027).
