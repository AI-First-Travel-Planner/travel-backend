# 2026-12-16 · CI kiểm mọi tệp dữ liệu địa điểm, chặn dấu vết AI trong PR

## Quyết định

- Ghi nhận: Bình chốt 16/12/2026 "vậy làm cho backend đi, repo spec khỏi cần" → thêm test chạy `PlaceFileValidator` trên mọi tệp `data/places/*.json` trong CI backend; không thêm CI cho travel-spec. Treo hard rule #1 (không có TASK) theo `00-authority` §A; chỉ thêm test và khai báo input của task `test`, không đổi mã chạy.

## AC (EARS)

1. Khi CI chạy `./gradlew build`, hệ thống phải kiểm từng tệp `data/places/*.json` bằng `PlaceFileValidator` với danh mục mã điểm đến lấy từ các migration `INSERT INTO destination`.
2. Nếu một tệp có lỗi bộ kiểm hoặc không đọc được, test của tệp đó phải đỏ và báo tên tệp cùng danh sách lỗi.
3. Khi chỉ dữ liệu trong `data/places/` đổi, `./gradlew test` phải chạy lại test, không báo `UP-TO-DATE`.
4. Nếu không tìm thấy tệp dữ liệu hoặc danh mục thiếu một trong 6 mã V5, test phải đỏ.

## Lý do

PR #75 merge với CI xanh dù bộ kiểm từ chối 7/12 tệp, vì không test nào kiểm toàn bộ `data/places` (journal `2026-12-16-revert-places-pr75.md`).

## Việc đã làm

- `.github/workflows/no-ai-trace.yml`, `.github/scripts/no-ai-trace.sh`: job `no-ai-trace` trên PR, chặn tên nhánh có tên công cụ AI và dòng ghi công AI ở tiêu đề, thân PR, message commit (rule 10).

- `src/test/java/com/aitravelplanner/place/application/PlaceDataFilesTest.java`: một test động cho mỗi tệp.
- `build.gradle`: `inputs.dir('data/places')` cho task `test`.

## Bằng chứng

- `main` (`8cbb66c`): 7 test, xanh.
- Dữ liệu của PR #75 (`aa34827`): đỏ đúng 7 tệp `can_tho`, `ha_noi`, `hue`, `khanh_hoa`, `lao_cai`, `ninh_binh`, `quang_ninh`; 6 tệp hợp lệ còn lại xanh.
- Thêm tệp hỏng vào `data/places/` rồi chạy `./gradlew test` không `--rerun`: test chạy lại và đỏ.
