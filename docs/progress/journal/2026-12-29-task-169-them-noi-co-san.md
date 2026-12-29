# 29/12/2026 — TASK-169: thêm nơi có sẵn vào lịch, mục "Chưa xếp giờ", toạ độ điểm đến

Căn cứ: TASK-169 (CR-019), `itinerary-api.md` v0.20, `trip-api.md`; specs ghim `09c33e1`. Rà phiếu: PASS.

## Đã làm
- `POST …/itinerary/activities` với `source = catalog`: có giờ và biết thời lượng thì vào ngày đã chọn, còn lại vào "Chưa xếp giờ" với lý do `user_added`. Nơi đã có dòng thì vẫn một dòng.
- Ghi lịch và chốt `Idempotency-Key` trong một giao dịch. Chặng của ngày vừa thêm tính sau khi commit, ngoài khoá.
- `DELETE …/itinerary/unscheduled-suggestions/{suggestionId}?version=`.
- Chọn phương án mới: giữ các dòng `user_added` theo §6.4. Phép gộp là hàm thuần `UnscheduledSuggestions.merge`.
- `id` của dòng điền lúc đọc, ở cả lịch đã lưu và phương án; không sửa dữ liệu cũ.
- V43: `destination.lat`, `destination.lng`, sáu dòng kèm nguồn. `GET /trip/destinations` trả `coordinates`.
- Ba mã lỗi mới. Hai request Postman mới.

## Test
- Viết test trước: 33 lượt test tích hợp, 32 đỏ khi chưa có code. Ca còn lại (nơi thuộc điểm đến đã bỏ) xanh từ đầu vì trước đây mọi dòng cũ đều bị bỏ.
- Sửa hai phép so trong chính test mới trước khi viết xong: so cả nội dung trả về thì lệch vì `costEstimate.calculatedAt` tính lại mỗi lần đọc; đổi thành so `version`, ngày, mục "Chưa xếp giờ".
- Không sửa giá trị mong đợi của test cũ nào.
- Toàn bộ test trên máy, sau khi ghép `main` có TASK-174: 1.895 test, 0 lỗi, 0 bỏ qua.

## Cách hiểu ở chỗ phiếu chưa nói rõ
- Nhiều trường sai thì trả đủ các lỗi cùng lúc, như `PUT`.
- Thời lượng lấy từ dữ liệu của nơi mà làm quá 23:59 thì cũng báo `ITINERARY_ACTIVITY_CROSSES_MIDNIGHT`.
- Trường sai kiểu (ví dụ `durationMinutes` là chuỗi) trả `422 COMMON_VALIDATION_FAILED` tại trường đó.
- Dòng `user_added` có nơi không còn trong dữ liệu thì bỏ khi chọn phương án mới. Nơi đã ẩn thì giữ.
- `PlanOptionService` tự điền `id`, không gọi sang `itinerary`, để hai module không phụ thuộc vòng.

## Còn lại
- V42 dành cho TASK-176, chưa có trên `main`. Phiếu này merge sau TASK-176; nếu merge trước thì phải đổi số, vì Flyway không chạy file số nhỏ hơn khi số lớn hơn đã áp.
- Sau lượt test trên đã ghép thêm `main` có TASK-173. Chưa chạy lại toàn bộ test.
- Chưa chạy Postman với máy chủ thật.
- `registry.md` ở travel-spec: `POST …/activities` ghi "đã làm một phần (`catalog`)" tới khi TASK-172 xong, `DELETE` ghi đã làm.
