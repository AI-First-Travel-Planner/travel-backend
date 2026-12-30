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
- Toàn bộ test trên máy ảo Linux tại `1b5ebfd`, specs `699e101`: 1.978 test đạt, 0 lỗi, 0 bỏ qua, gồm `RegenerateCustomPlaceIT`. Không chạy trên máy phát triển vì Docker ở đó không ổn định.

## Thử Gemini thật (Q1)
Bình cho thử tối đa 2 lần gọi, 30/12/2026. Đã gọi 1 lần, đạt.

- `gemini-3.5-flash-lite`, prompt v13, mất 3,0 giây, 7.969 token vào, 440 token ra.
- Chuyến Đà Nẵng 2 ngày, nơi có sẵn lấy từ `data/places/da_nang.json`, nơi tự thêm giả đặt như `eval-own-place.json`, ngày 2 lúc 18:00–19:30. Không tính tuyến.
- Kiểm chuỗi gửi đi ngay trước khi gọi: không có tên, địa chỉ, toạ độ, id của nơi tự thêm.
- Phản hồi đúng schema, 0 id bị loại, không trả nhãn "Nơi tự thêm" như một nơi.
- Ra đủ ba phương án, đều qua bộ kiểm và có nơi tự thêm đúng giờ. Ngày 2 có thêm 3, 2, 1 nơi, đúng số nơi cần chọn.
- Một lượt chỉ cho biết Gemini hiểu mục `retained` không có `placeId`, không phải số đo tỉ lệ đạt.

## Khác phiếu
- `GeminiPlannerModel`, `MockPlannerModel` không phải sửa: `placeId = null` đã chạy đúng. Lưới báo lỗi khi gặp id không có mã giữ nguyên.
- Sửa thêm ngoài §12: `Place`, `CustomPlaces`, `ItineraryService`, `UnscheduledSuggestions`, `PlanOptionSnapshotFactory`. Hàm đổi điểm đến theo ngày chuyển từ `CustomPlaces` sang `Place` để bản chụp phương án dùng chung; cách tính không đổi.
- Thêm một test ở `PlanOptionSnapshotFactoryTest`.

## Cách hiểu ở chỗ phiếu chưa nói rõ
- "Trước ở ngày Đà Nẵng" lấy theo điểm đến của ngày trong lịch cũ, không theo điểm đến lưu ở bảng. Hai giá trị khác nhau khi cùng một nơi nằm ở hai ngày.
- Lời gọi AI bổ sung nay chỉ còn một loại (không ra phương án nào, từ TASK-144), nên TC-06 kiểm loại đó.
