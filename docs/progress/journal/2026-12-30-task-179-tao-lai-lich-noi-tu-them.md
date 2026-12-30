# 30/12/2026 — TASK-179: tạo lại lịch khi có nơi người dùng tự thêm

Căn cứ: TASK-179 (CR-019), `itinerary-api.md` v0.20 §2.1, §3.11, `place-api.md` v0.7 §3.8; specs ghim `699e101`.

## Đã làm
- Nơi tự thêm đang cố định hoặc đã sửa tay còn nguyên nơi, ngày, giờ ở mọi phương án.
- `PlanPipeline` tách hai bảng: bảng để chọn chỉ có nơi có sẵn, bảng để tra có thêm nơi tự thêm. Danh sách ứng viên, quán ăn, chỗ ở, nơi thay thế chỉ lấy từ bảng thứ nhất.
- Mục `retained` của nơi tự thêm gửi AI chỉ có ngày, giờ, `placeId = null`, `label = "Nơi tự thêm"`. Không có nơi tự thêm thì dữ liệu gửi AI không đổi một ký tự.
- Chia ngày: theo nơi có sẵn trước, rồi thử giữ điểm đến cũ của từng ngày có nơi tự thêm, theo thứ tự ngày; không chia được thì bỏ ràng buộc đó.
- `destinationId` của nơi tự thêm trong phương án là điểm đến của ngày sau khi chia.
- Không cảnh báo thiếu giờ mở cửa cho nơi tự thêm; nơi loại ăn uống không thay cho quán của bữa trưa.

## Test
- Viết test trước: 14 test của phiếu đỏ khi chưa có code, lý do đều là `PLANNER_NO_OPTION`. Một test giống từng ký tự lấy chuỗi mong đợi từ kết quả chạy trước khi sửa `PlanPipeline`.
- Không sửa giá trị mong đợi của test cũ nào.
- Thử làm hỏng hai chỗ (quán bữa trưa, danh sách quán): hai test tương ứng đỏ.
- 1.180 test không cần Docker đạt, 0 lỗi, 0 bỏ qua.
- Chưa chạy: các test cần Docker, gồm `RegenerateCustomPlaceIT` mới viết. Máy phát triển không chạy Docker được.
- Không gọi Gemini thật.

## Khác phiếu
- `GeminiPlannerModel`, `MockPlannerModel` không phải sửa: `placeId = null` đã chạy đúng. Lưới báo lỗi khi gặp id không có mã giữ nguyên.
- Sửa thêm ngoài §12: `Place`, `CustomPlaces`, `ItineraryService`, `UnscheduledSuggestions`, `PlanOptionSnapshotFactory`. Hàm đổi điểm đến theo ngày chuyển từ `CustomPlaces` sang `Place` để bản chụp phương án dùng chung; cách tính không đổi.
- Thêm một test ở `PlanOptionSnapshotFactoryTest`.

## Cách hiểu ở chỗ phiếu chưa nói rõ
- "Trước ở ngày Đà Nẵng" lấy theo điểm đến của ngày trong lịch cũ, không theo điểm đến lưu ở bảng. Hai giá trị khác nhau khi cùng một nơi nằm ở hai ngày.
- Lời gọi AI bổ sung nay chỉ còn một loại (không ra phương án nào, từ TASK-144), nên TC-06 kiểm loại đó.

## Còn lại
- Q1: thử một lượt bằng Gemini thật trước khi merge, có tốn phí, chờ Bình quyết.
