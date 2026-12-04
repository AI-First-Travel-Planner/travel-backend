# 2026-12-03 · TASK-021 · Máy chủ đọc địa điểm từ CSDL và nạp thử Hà Nội

- Spec: FRS TASK-021 (travel-spec `eb50a1d`, cùng ghim với TASK-020).
- Nhánh: `backend/feat/task-021-db-place-source`, cắt từ nhánh TASK-020 (`bd3e953`, PR #35 chưa merge) vì TASK-020 `blocks` phiếu này.
- Việc đã làm:
  - `DbPlaceSource` (module `place`) hiện thực `PlaceSource`: ba câu truy vấn cho một điểm đến (`place`, giờ mở cửa, ngày đóng cửa), không phụ thuộc số địa điểm. Cột `NULL` ⇒ `null` + `unknown`; `weekly = null` khi giờ `unknown`; `dishes = null` với loại khác `dining`; `isEstimate = true`; toạ độ làm tròn 6 chữ số.
  - `PlaceSourceConfig`: `real` ⇒ `DbPlaceSource` (lấy `PlaceStore` qua `ObjectProvider`); `mock` mặc định, `mock` + `prod` và giá trị lạ vẫn không khởi động.
  - `PlaceStore` thêm `placesOf`, `periodsOf`, `closedDatesOf`.
  - `scripts/osm-places.py` (chỉ thư viện chuẩn Python) sinh `data/places/ha_noi.json` từ `SPIKE-013/osm-ha-noi-30.csv`: khung nội thành 20.99,105.78 – 21.08,105.89, nguồn `OpenStreetMap` mốc `2026-12-01T20:58:13Z`, `website` chỉ nhận `https`, `opening_hours` chỉ nhận dạng "dải ngày + dải giờ" (ngày không nêu ⇒ đóng cửa).
  - Rule 02 (dòng dữ liệu địa điểm), `CLAUDE.md` (E04 đã `Accepted`).
- Lệch §12: không sửa `src/test/resources/places/ha_noi-sample.json` — `PlaceFileValidatorTest` của TASK-020 khoá độ phủ của tệp này (thời lượng 50%), đổi tệp là đổi giá trị kỳ vọng (hard rule #3). Eval thêm thời lượng cho Hồ Hoàn Kiếm ngay trong test.
- Thứ tự TDD: test và code viết cùng lượt, test xanh ngay lần chạy đầu; chưa có lần chạy đỏ. Commit vẫn tách `test(` trước `feat(`.
- Bằng chứng:
  - `DbPlaceSourceIT` 5, `PlaceSearchRealIT` 5, `PlaceSourceConfigTest` 5, `PlanPipelineRealPlacesEvalTest` 1 xanh; test TASK-008, TASK-020 vẫn xanh.
  - Chạy tay (AC-T021-6), CSDL dev local:
    - `python -X utf8 scripts/osm-places.py specs/afp-backend/spikes/SPIKE-013/osm-ha-noi-30.csv data/places/ha_noi.json` ⇒ 30 địa điểm, 7 có giờ mở cửa.
    - `validate` ⇒ đạt, thoát 0. `load` ⇒ thêm 30, thoát 0.
    - Báo cáo độ phủ:
      ```
      Địa điểm: 30 (tham quan 12, lưu trú 6, ăn uống 12)
      Có giờ mở cửa: 23.3% (7/30)
      Tham quan có thời lượng: 0.0% (0/12)
      Có giá: 0.0% (0/30)
      Có đánh giá: 0.0% (0/30)
      Tham quan, ăn uống có nhãn: 0.0% (0/24)
      Ca qua đêm: 0
      Thiếu nhãn (24): Nhà 48 phố Hàng Ngang, В.И. Ленину, Đền Bà Kiệu, Đền Hai Bà Trưng, Phố đường tàu Hà Nội, Cầu Thê Húc, Nhà thờ Lớn, Công viên Thủ Lệ, Lăng Chủ tịch Hồ Chí Minh, Bảo tàng Hồ Chí Minh, Phủ Chủ Tịch, Nhà hát Lớn, TAYTA Coffee, AHA Cafe, Skyline Coffee, Ofukuro, Thích nhất mỳ, Bún Ốc Chuối Đậu, Highlands Coffee, Cafe Bánh Mỳ, Nhà Hàng Garden House 2, Sushila, KPub, Cà Phê Cosa Nostra
      ```
    - Đường chạy thông, nhưng dữ liệu chưa demo được: 0 điểm tham quan có thời lượng ⇒ không xếp giờ được (BRULE-ATP-19). Cần nhập tay thời lượng, giá, nhãn (ADR-E04 bước 4, 6).
  - Chữ tiếng Việt in đúng khi đặt `JAVA_TOOL_OPTIONS=-Dstdout.encoding=UTF-8` (cách ghi ở README của TASK-020).
- `./gradlew clean build` xanh: 68 suite, 513 test, 0 lỗi, 0 bỏ qua.
