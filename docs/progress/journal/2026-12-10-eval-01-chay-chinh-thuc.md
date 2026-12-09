# 2026-12-10 · EVAL-01 · Chạy nghiệm thu 3 lần

- Staging, commit `bfc9b4d`, prompt `v5`, mô hình `gemini-3.5-flash-lite`, bộ mẫu 2026-12-10 (`evals/eval-01/trips.json`).
- Cả 3 lần đạt AC-BE-45.4: 20/20 chuyến có phương án, 20/20 rank 1 đúng BRULE-ATP-17; 20/20 job có bản ghi `generation_run`, 0 lần gọi AI lỗi.

| Lần | Thư mục | p95 (giây) | Chặng xe thiếu tuyến |
|---|---|---|---|
| 1 | `evals/eval-01/runs/20261210-0411-lan1` | 11,1 | 0/325 |
| 2 | `evals/eval-01/runs/20261210-0420-lan1` | 9,0 | 0/328 |
| 3 | `evals/eval-01/runs/20261210-0424-lan1` | 8,9 | 62/336 (EV01-19, EV01-20; chạm `VIETMAP_DAILY_LIMIT`) |

- Chấm lần 1 (OQ-BE-09, Bình chốt 09/12/2026): người chấm Sang, BichLa, Bình; hạn phiếu 10/12. Kết quả chấm ghi sau.
- Không commit `runs/*/raw/` và `summary.json` (JSON đầy đủ, ~12 MB/lần; giữ trong bản nén ngoài repo); mục "Bản ghi máy chủ" trong 3 `report.md` dựng lại từ `generation-run.tsv` do script đọc CSDL ghi sai bảng mã lần đầu (chỉ đổi hiển thị, số liệu giữ nguyên).
