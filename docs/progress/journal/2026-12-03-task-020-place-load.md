# 2026-12-03 · TASK-020 · Bảng địa điểm và lệnh `validate` / `load`

- Spec: FRS TASK-020 + ADR-E04 `Accepted` + `data-model.md` §4.1 (travel-spec PR #33, merge `eb50a1d`); submodule `specs/` ghim `eb50a1d`.
- Nhánh: `backend/feat/task-020-place-load`, cắt từ `main` (`3976b0a`). Độc lập với nhánh TASK-022 (chưa merge).
- Quyết định có sẵn trong phiếu (Bình chốt 03/12/2026): `load` từ chối khi bỏ địa điểm đang dùng (OQ-BE-12 tạm); `url`, người nhập, người xác minh chỉ nằm trong tệp JSON; chưa tạo `place_field_source`.
- Việc đã làm:
  - `V10__place.sql`: `place`, `place_opening_period`, `place_closed_date` đúng §5b (CHECK, GiST `location`, `(destination_id, type)`), không seed, không FK `itinerary_activity.place_id`.
  - `PlaceFile` đọc tệp (trường lạ, sai kiểu, JSON hỏng ⇒ lỗi kèm đường dẫn JSON); `PlaceFileValidator` hàm thuần, liệt kê mọi lỗi và tính độ phủ.
  - `PlaceLoadService`: kiểm trước, rồi một giao dịch có khoá tư vấn theo điểm đến; giữ `id` theo `sourceRef`; từ chối `sourceRef` của điểm đến khác; hỏi `PlaceUsagePort` trước khi xoá.
  - `PlaceUsagePort` (module `place`): `ItineraryPlaceUsage` đọc `itinerary_activity.place_id`; `PlanOptionPlaceUsage` đọc `plan_option.snapshot` (hoạt động các ngày và gợi ý chưa xếp được).
  - `PlaceStore` dùng `JdbcTemplate` (theo mẫu `AccountSessionStore`), không thêm entity JPA.
  - `PlaceDataCommand`: `ApplicationRunner` ưu tiên cao nhất, in kết quả rồi `System.exit` trước `ApplicationReadyEvent` ⇒ `PlanJobRecovery.recover`, `MockAccountSeeder` không chạy. Mã thoát: 0 đạt, 1 lỗi, 2 sai tham số.
- Cách hiểu đã chọn (phiếu không nói rõ):
  - "Cùng tên trong 50 m": so tên bỏ khoảng trắng hai đầu, không phân biệt hoa thường; báo lỗi ở địa điểm đứng sau.
  - Phương án chờ chọn tính cả `unscheduledSuggestions`, vì bản chụp đó cũng dẫn tới địa điểm.
  - Ngày đóng cửa cả ngày lưu một dòng `is_closed = true`.
  - Độ phủ "% có đánh giá" luôn 0: tệp chưa có trường đánh giá (ADR-E04 để `NULL`).
- Thêm ngoài §12: không.
- Sự cố khi viết test: bản đầu của `PlaceDataCommandIT` truyền cấu hình CSDL bằng `properties()` (ưu tiên thấp hơn `.env`) nên một lượt `validate` chạy vào CSDL dev local và Flyway áp `V10` ở đó (bảng `place` rỗng, không có dữ liệu). Đã sửa test sang tham số dòng lệnh. CSDL dev giữ `V10`; nhánh `main` vẫn khởi động được vì Flyway bỏ qua migration tương lai.
- Bằng chứng: `PlaceFileValidatorTest` 23, `PlaceLoadIT` 8, `PlaceDataCommandIT` 1 xanh; chạy tay `bootRun` lệnh `validate` với tệp mẫu ⇒ in độ phủ, thoát 0. `./gradlew clean build` xanh: 65 suite, 501 test, 0 lỗi, 0 bỏ qua.
