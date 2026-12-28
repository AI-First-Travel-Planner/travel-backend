# 28/12/2026 — TASK-140: thứ tự phương án theo nhịp đi, `pace` qua API

**Trạng thái:** PR travel-backend 151, chồng trên PR 149 và 150. `clean build` trên bản đã ghép cả hai PR đó: 1668 test, xanh hết. Agent `reviewer` soát ngày 28/12/2026: đạt, chỉ yêu cầu cập nhật nhật ký này.

Căn cứ: CR-015 S3 (a), Sang duyệt 28/12/2026. App đã ACK CASC-E-038 ngày 28/12/2026 (Sang ghi ở travel-spec `5721c38`, `CASCADE-ALERTS.md`).

## Đã làm
- `PlanPipeline`: `rank` theo `packed`, `balanced`, `relaxed`, liên tục từ 1, không theo chi phí. Bỏ `PlanRanker`; `MAX_OPTIONS` chuyển sang `PaceSelector`.
- Bản chụp có thêm `pace`. Phương án thay thế và bản chụp cũ trả `"pace": null`; `rank` đã lưu giữ nguyên, không suy nhịp.
- Thông tin ngân sách (`isOverBudget`, `overBudgetVnd`, `isIncomplete`) không đổi.
- EVAL-01 tự kiểm nhịp: mỗi phương án một nhịp, `rank` đúng thứ tự, không ngày nào quá 4, 3, 2 điểm tham quan; báo cáo ghi tên nhịp cạnh hạng và số chuyến đủ ba nhịp. `summary.json` đổi `rank1Ok` thành `pacesOk`, thêm `threePaces`, `paces`.

## Test
- Mới: TC-01 → TC-06 và `evalPaceOrder_…`; tất cả đỏ trước khi có code.
- `run.mjs` thử với máy chủ giả trên máy, 8 kịch bản: báo đúng năm kiểu sai (sai thứ tự, trùng nhịp, quá số nơi, thiếu nhịp, `rank` không từ 1). Chưa chạy trên staging.
- Theo danh sách phiếu §10 đã duyệt: xoá `PlanRankerTest`; tập khoá trong `ListPlanOptionsIT.succeededJob_…` thêm `pace`.
- Ngoài danh sách §12: `PlanJobTestSupport.createTrip` thêm tham số số ngày.

## Test cũ đã sửa theo quyết định của Bình (hard rule #3)
Bình chốt 28/12/2026 15:51, chọn "Làm cả hai" trên thẻ, trong đó có câu "Test bản lưu phương án đòi 8 trường thay vì 7."

| Test | Cũ | Mới | Lý do |
|---|---|---|---|
| `PlanOptionSnapshotFactoryTest.snapshot_hasPlanOptionFieldsInContractShape` | Bản chụp có đúng 7 khoá | Thêm khoá `pace`, thành 8 | TC-03 yêu cầu lưu `pace` trong bản chụp; test này không có tên trong §10 |

15 test đỏ khác lúc đó là của TASK-144, nay đã sửa ở PR 150.

## Còn lại
- EVAL-01 chỉ kiểm trần của ngày thường, không kiểm trần của ngày ngắn; code vẫn áp trần đó.
- Merge sau TASK-138, 139, 144. Sau deploy: EVAL-01, đổi version `GET …/options` ở `registry.md`.
