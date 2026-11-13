# 2026-11-13 · TASK-008 · Danh mục địa điểm mẫu (mock-first) + tìm địa điểm
- Spec: `travel-spec` commit `aefd2f0` (phiếu TASK-008 FRS đầy đủ, task-review PASS + phiếu khung TASK-009 → 012), nhánh `backend/spec/task-002-003`.
- Nhánh code: `backend/feat/place-catalog`, cắt từ `backend/feat/trip-update` (TASK-007, PR #11 chưa merge) — xếp chồng.
- Ghi nhận (00-authority §E), người duyệt chọn cả bốn đề xuất lúc trình Bước 0 (13/11/2026). Không treo hard rule nào:
  1. Luồng tạo phương án (FL-07) vượt ngân sách một task ⇒ tách chain `CH-008-plan-generation` 5 task: 008 địa điểm mock + `GET /place/…/places` · 009 bộ xếp giờ + bộ kiểm · 010 chi phí + xếp hạng · 011 job `POST`/`GET plan-jobs` + pipeline + AI mock · 012 `GET options` + nối `trip`. Lý do: chưa có dữ liệu địa điểm nào; làm job trước thì job phải trả kết quả giả (rule 07).
  2. Nối `trip` ↔ `planner` (TASK-012): port đặt trong `trip` (`TripPlanningPort`), `planner` implement — không vòng phụ thuộc, gọi đồng bộ trong giao dịch.
  3. Xếp chồng nhánh lên `backend/feat/trip-update`.
  4. Tên địa điểm mock chung chung (`Điểm tham quan mẫu DD-SS`…), không dùng địa danh thật.
- Việc đã làm:
  - `integrations/places`: `PlaceSource` (interface) + `MockPlaceSource` tất định — 6 điểm đến × 10 địa điểm, id `…0000000e{DD}{SS}`, đặc điểm theo `place-api.md` §5, giá trị chốt ở phiếu §5.3; `PlaceSourceConfig` chọn theo `app.integration.places.mode` (`INTEGRATION_PLACES`, mặc định `mock`): `mock` + profile `prod` ⇒ không khởi động; `real` ⇒ không khởi động ("waiting for ADR-E04").
  - Module `place`: `Place` (domain, thiếu = `null` + `unknown`), `PlaceService.placesOf` (cửa cho planner ở TASK-011) + `search`; `PlaceController` `GET /api/app/v1/place/destinations/{destinationId}/places`; `PlaceResponse` đủ 15 field §3.1, `isClosed`/`isEstimate` đúng tên, giờ `HH:mm`.
  - Tham số nhận dạng chuỗi để mọi giá trị sai (kể cả `limit=abc`) ra `422 PLACE_QUERY_INVALID` + `fieldErrors` đủ mọi field sai; điểm đến kiểm trước (`404 PLACE_DESTINATION_NOT_FOUND`). `q` chuẩn hoá: chữ thường → `đ`→`d` → NFD bỏ dấu.
  - `ErrorCode` thêm `PLACE_DESTINATION_NOT_FOUND`, `PLACE_QUERY_INVALID` (nguyên văn contract §4). Không migration, không package mới.
  - `BLOCKERS.md` thêm B-05 (INT-02 chỉ mock). B-03 (dữ liệu mẫu thật 1 điểm đến) vẫn mở — mock không thay dữ liệu thật.
- Sửa ở test sau commit `test(TASK-008)` (`4bbf75b`): `MockPlaceSourceTest.neverZeroForUnknown_andAlwaysSourcedEstimates` dùng overload `isNotEqualTo(long)` của AssertJ, overload này đòi actual khác `null` nên hỏng với ca thiếu giá/thời lượng (đúng là `null`). Đổi sang so dạng `Object` với cùng giá trị `0` — không đổi giá trị kỳ vọng nào.
- Còn lại cho chain: TASK-009/010 (song song được) → TASK-011 → TASK-012; mỗi phiếu khung viết FRS đầy đủ + `/task-review` trước khi thi công. Đề xuất sửa ví dụ `place-api.md` §2.1 (`…e0101` gắn Hội An, trái mẫu id) ở bump contract kế.
- `registry.md`: dòng `GET /api/app/v1/place/destinations/{destinationId}/places` sang `mock` (chạy bằng dữ liệu mock) ở `travel-spec`, nhánh spec.
- Bằng chứng DoD: `./gradlew clean build` xanh — 31 suite, 219 test, 0 lỗi (Docker + Testcontainers PostGIS); test riêng TASK-008: `MockPlaceSourceTest` 11, `PlaceServiceTest` 10, `PlaceSearchIT` 7, `PlaceSourceConfigTest` 4.
- Review (`a15eeec..80e8ce7`): APPROVE. Xử lý:
  - Thêm log debug `destinationId` + `total` trong `PlaceService.search`, không log `q` (phiếu §6) — commit `feat(TASK-008)` kế tiếp; `./gradlew clean build` vẫn xanh 31 suite, 219 test.
  - Ghi nhận: lần sửa assert trong `MockPlaceSourceTest` nằm chung commit `feat(` thay vì commit `test(` riêng như tiền lệ TASK-007 — lần sau tách riêng.
  - Câu hỏi cho Backend TL (gắn B-04, rule 03): `integrations.places` dùng kiểu `place.domain.Place` ⇒ `place` ↔ `integrations` phụ thuộc hai chiều ở mức package (không vòng ở mức class, rule 03 không cấm). Đường khác: port + kiểu đặt trong `place`, adapter implement. Chốt trước khi có bản thật ADR-E04.
  - `PlaceServiceTest` dùng `MockPlaceSource` thật thay `PlaceSource` giả (phiếu §10) — kết quả tương đương.
- `registry.md` (travel-spec): dòng `GET /place/destinations/{destinationId}/places` `scaffold → mock` (code thật, dữ liệu cố định, nguồn thật chờ ADR-E04).
