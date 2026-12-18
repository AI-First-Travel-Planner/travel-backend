# 2026-12-18 · TASK-060 chép chuyến được chia sẻ

## Quyết định

- Ghi nhận: Bình chốt 18/12/2026 (thẻ 17:01): làm liền TASK-059 → 065, nhánh xếp chồng, PR riêng (xem journal TASK-059). Nhánh này xếp trên `backend/feat/task-059-post-likes`. `specs/` giữ ghim 77ca122 của TASK-059 (không có commit spec mới).
- `travelerCount` vắng ⇒ lấy của chuyến gốc (⏳ §11 phiếu, giữ như phiếu tạm chọn).
- `endDate` không phải trường request: tính `startDate + số ngày − 1`; lỗi của `endDate` từ bộ kiểm chuyến bị bỏ khỏi `fieldErrors` (sai `startDate` đã có lỗi riêng).
- Thứ tự kiểm theo FR-T060-1: xem được (`404`) → chuyến của mình (`422`) → đã chép (`200`, bỏ qua body) → nguồn còn lịch (`409`) → tạo chuyến.
- Hai lần chép song song khác key (§6): dùng `pg_advisory_xact_lock` theo cặp (người chép, chuyến chia sẻ) thay cho bắt lỗi khoá chính rồi đọc lại — Postgres không đọc tiếp được trong giao dịch đã lỗi; lần sau chờ lần trước commit rồi thấy bản ghi, trả `200`.
- Chặng nội thành tính bằng `ItineraryLegRecalculator` **sau** khi giao dịch chép (kèm bản ghi idempotency) commit, ngoài giao dịch; lỗi tính chặng chỉ ghi log, lịch không có chặng như khi sửa tay lỗi tuyến (TASK-033). Chặng liên tỉnh không chép (bộ tính chỉ ghi chặng nội thành).
- `sharedTripId` sai dạng ⇒ `404 COMMUNITY_SHARED_TRIP_NOT_FOUND` (như `GET /shared-trips/{id}`).
- Ngoài §12: `TripCopyLegFailureIT` (test ca lỗi tính chặng), `SharedTripQueryService` (đọc `copiedTripId` theo lô).

## Việc đã làm

- `V28__community_trip_copy.sql`: PK `(account_id, shared_trip_id)`, `UNIQUE (trip_id)`, khoá ngoại `ON DELETE CASCADE` về tài khoản, chuyến chia sẻ, chuyến.
- `POST /community/shared-trips/{sharedTripId}/copies`: `TripCopyController` (`@Idempotent`, `201`/`200`), `TripCopyService`, `TripCopyRepository`, `TripCopyRequest`.
- `ItineraryCopier` (module `itinerary`): ghi lịch `version = 1`, `source_option_kind = valid`, `source_option_id = sharedTripId`, gợi ý, lưu trú, ăn uống rỗng, hoạt động không cố định.
- Mã lỗi `COMMUNITY_COPY_NO_ITINERARY` (409), `COMMUNITY_COPY_OWN_TRIP` (422). `SharedTripMapper` điền `copiedTripId`.

## Rà giao dịch

- Chết giữa chừng: tạo chuyến, chép lịch, bản ghi chép và bản ghi idempotency trong một giao dịch; chết trước commit ⇒ không còn gì; chết sau commit, trước khi tính chặng ⇒ chuyến có lịch, thiếu chặng (sửa tay hoặc chép lại không tính lại; nêu trong PR).
- Chồng request: cùng key ⇒ trả lại kết quả cũ; khác key ⇒ khoá theo cặp, lần sau trả `200` chuyến của lần trước.
- Ghi lỗi: lỗi bộ kiểm chuyến ⇒ rollback, không có chuyến; lỗi tính chặng ⇒ không rollback (test `TripCopyLegFailureIT`).

## Bằng chứng

- Test đỏ trước: 361e916; code xanh sau: commit `feat(TASK-060)` đầu.
- /code-review medium: 2 điểm quan trọng cùng gốc (tính chặng trong giao dịch chép: lỗi CSDL trong bộ tính chặng đánh dấu rollback cả lần chép; gọi dịch vụ tuyến khi đang giữ khoá). Test fa5461a (đỏ: `500`), sửa ở commit `feat(TASK-060)` thứ hai.
- `./gradlew build` xanh: 1151 test, 0 lỗi; `TripCopyIT` 9/9 (TC-01 → TC-10, TC-01 và TC-02 chung một ca), `TripCopyLegFailureIT` 1/1.

## Review cả PR #97 (18/12/2026)

- Ghi nhận: Bình chốt 18/12/2026 ("oke làm đi"): chạy /code-review high trên toàn bộ PR #97, sửa trên nhánh đó, mỗi lỗi một test tái hiện.
- Chặng liên tỉnh không theo bản chép: bộ tính lại chỉ dựng chặng nội thành ⇒ chuyến nhiều thành phố chép xong thiếu chặng liên tỉnh, chi phí thiếu mà không báo chưa đủ. Sửa: `ItineraryCopier` chép chặng liên tỉnh của chuyến gốc theo thứ tự ngày (id mới, giữ phương tiện, thời gian, chi phí, nguồn). Test 12446ec (`TripCopyIT.copy_carriesIntercityLegs`, đỏ), sửa a6f123d.
- Nơi đã ngừng dùng đi theo bản chép: bài chia sẻ đọc cả nơi ngừng dùng ⇒ sửa tay lịch đã chép bị `PLACE_NOT_ALLOWED`. Sửa: bỏ hoạt động ở nơi không còn trong dữ liệu đang dùng (`PlaceService.activePlaces`), giữ các hoạt động khác, giữ số ngày. Chọn bỏ hoạt động thay vì từ chối cả lần chép; nêu trong PR để Sang xác nhận. Test 12446ec (`TripCopyRetiredPlaceIT`, đỏ), sửa a6f123d.
- `./gradlew build` xanh: 1183 test, 0 lỗi.
