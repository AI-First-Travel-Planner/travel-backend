# 2026-12-21 · TASK-071 · Xem trước lịch trình sắp lại cho bớt thời gian đi đường

## Quyết định
- Ghi nhận: Bình chốt 21/12/2026 trên thẻ quyết định "Sắp lại + Gần hơn, chưa Rẻ hơn" (CR-010 phương án A) → một mục tiêu `less_travel_time` cho cả "Gần hơn" và "Sắp lại điểm dừng", không treo hard rule nào. Ghi DECISIONS 21/12/2026 (chạm App).
- Bỏ tab "Ít tiền đi lại": chi phí chặng nội thành chưa tính (`Leg.cost` luôn `unknown`). "Gần hơn" chưa đổi quán vì quán là ba lựa chọn của ngày, không phải hoạt động.
- Không gọi AI: thứ tự và giờ là ràng buộc tất định (rule 07). Xem trước không lưu; App áp dụng và hoàn tác bằng `PUT …/activities`.
- Chốt ở TASK sau review: đoạn mới không được đến hoạt động được giữ kế tiếp muộn hơn max(giờ bắt đầu của nó, giờ đến theo lịch cũ) — tính cả phút chặng tới hoạt động đó.

## Làm
- `itinerary/domain/ItineraryReorder`: hàm thuần; đoạn giữa hai hoạt động được giữ (ghim hoặc sửa tay), thứ tự bằng `DayOrderOptimizer`, giữ thời lượng và khoảng chờ từng vị trí; nhận đoạn khi bớt phút, không chặng mới `unknown`, không qua nửa đêm, không muộn hơn max(21:00, giờ kết thúc muộn nhất cũ), không thêm loại cảnh báo `time_overlap`/`outside_opening_hours`.
- `ItineraryOptimizationService`: đọc qua `ItineraryService.get` (trong giao dịch), gọi tuyến bằng `JobRoutes` ngoài giao dịch, `409` + `currentVersion` khi lệch `version`. Log `tripId`, `outcome`, số ngày đổi, số lần gọi tuyến; không log toạ độ.
- `POST …/itinerary/optimizations` (`ApiPaths`, `ItineraryController`, `OptimizationRequest`, `OptimizationResponse`); không `@Idempotent` vì không đổi dữ liệu của chuyến đi (dịch vụ tuyến vẫn có thể ghi `route_cache`).

## Kết quả
- Lượt đầu: `ItineraryReorderTest` 13/13, `ItineraryOptimizationIT` 8/8.
- Review: REQUEST CHANGES ⇒ đã sửa: thêm journal, tách commit test trước feat, test biên (qua nửa đêm, lịch cũ chồng giờ, cùng địa điểm), luật đến muộn hoạt động được giữ.
- Chưa đo: số lượt gọi Vietmap khi người dùng bấm xem trước nhiều lần (chặng mới đi qua `route_cache` không hạn nên lần sau không gọi lại).

## Bổ sung sau review PR
- Review: sau khi áp dụng rồi hoàn tác, giờ về như cũ nhưng cờ `isManuallyEdited` vẫn `true`, nên hoạt động bị giữ khi tạo lại và bị bỏ qua ở lần tối ưu sau.
- Ghi nhận: Bình chốt thêm `isManuallyEdited` tuỳ chọn vào `PUT …/activities` để Hoàn tác trả cả cờ. Vắng ⇒ tự tính như cũ; có ⇒ lấy đúng giá trị; hoạt động mới bỏ qua cờ, luôn là sửa tay.
- Sai kiểu ⇒ `400 COMMON_BAD_REQUEST` (`StrictBoolean`, theo mẫu `StrictInteger`).
- Kết quả: `ActivityEditsTest` 20/20, `ItineraryOptimizationIT` 14/14, `gradlew test` toàn bộ 1287 test xanh.
- Review lượt 2: Bình chốt 21/12/2026 tách phần cờ của `PUT …/activities` thành TASK-072 (TC-12, TC-13); code không đổi, commit giữ nhãn TASK-071. Contract ghi rõ App chỉ gửi `isManuallyEdited` khi Hoàn tác, và Hoàn tác dùng `version` trả về từ lần Áp dụng.
