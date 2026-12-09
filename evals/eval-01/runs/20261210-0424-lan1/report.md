# EVAL-01 · 20261210-0424-lan1

- Ngày chạy (D): 2026-12-10 · máy chủ https://travel-backend-staging-50a365ac.up.railway.app
- Commit: `bfc9b4d3b3db43b8dc937965bfd2af4678ef1f47` (origin/main lúc chạy; staging deploy từ main (docs/deploy/staging-railway.md). Đối chiếu bản đang chạy trên Railway nếu nghi lệch.)
- Prompt: `plan-options.v5.md` · mô hình: `gemini-3.5-flash-lite` · bộ mẫu: 2026-12-10

**AC-BE-45.4: đạt** — có ≥1 phương án 20/20 · rank 1 đúng BRULE-ATP-17 20/20 · p95 thời gian tạo 8.9 giây (G-03 < 60)
Chặng xe nội thành không có tuyến Vietmap: 62/336 — kiểm log Railway xem có chạm trần VIETMAP_DAILY_LIMIT không; người chấm sẽ thấy các chặng này

| Chuyến | Trạng thái | Số PA hiện | Loại | Rank 1 | Giây | Chặng xe thiếu tuyến | Ghi chú |
|---|---|---|---|---|---|---|---|
| [EV01-01](EV01-01.md) | succeeded | 3 | valid, valid, valid | đạt | 2.4 | 0/0 |  |
| [EV01-02](EV01-02.md) | succeeded | 2 | valid, valid | đạt | 6.6 | 0/8 |  |
| [EV01-03](EV01-03.md) | succeeded | 2 | valid, valid | đạt | 4.4 | 0/4 |  |
| [EV01-04](EV01-04.md) | succeeded | 3 | valid, valid, valid | đạt | 8.9 | 0/27 |  |
| [EV01-05](EV01-05.md) | succeeded | 3 | valid, valid, valid | đạt | 6.8 | 0/21 |  |
| [EV01-06](EV01-06.md) | succeeded | 3 | valid, valid, valid | đạt | 4.6 | 0/0 |  |
| [EV01-07](EV01-07.md) | succeeded | 3 | valid, valid, valid | đạt | 6.9 | 0/14 |  |
| [EV01-08](EV01-08.md) | succeeded | 3 | valid, valid, valid | đạt | 4.7 | 0/12 |  |
| [EV01-09](EV01-09.md) | succeeded | 3 | valid, valid, valid | đạt | 6.8 | 0/27 |  |
| [EV01-10](EV01-10.md) | succeeded | 3 | valid, valid, valid | đạt | 4.6 | 0/18 |  |
| [EV01-11](EV01-11.md) | succeeded | 3 | valid, valid, valid | đạt | 4.4 | 0/3 |  |
| [EV01-12](EV01-12.md) | succeeded | 2 | valid, valid | đạt | 4.4 | 0/2 |  |
| [EV01-13](EV01-13.md) | succeeded | 3 | valid, valid, valid | đạt | 4.6 | 0/14 |  |
| [EV01-14](EV01-14.md) | succeeded | 3 | valid, valid, valid | đạt | 4.5 | 0/15 |  |
| [EV01-15](EV01-15.md) | succeeded | 3 | valid, valid, valid | đạt | 6.8 | 0/0 |  |
| [EV01-16](EV01-16.md) | succeeded | 3 | valid, valid, valid | đạt | 4.5 | 0/20 |  |
| [EV01-17](EV01-17.md) | succeeded | 3 | valid, valid, valid | đạt | 8.8 | 0/37 |  |
| [EV01-18](EV01-18.md) | succeeded | 3 | valid, valid, valid | đạt | 8.9 | 0/37 |  |
| [EV01-19](EV01-19.md) | succeeded | 3 | valid, valid, valid | đạt | 8.7 | 35/45 |  |
| [EV01-20](EV01-20.md) | succeeded | 3 | valid, valid, valid | đạt | 6.8 | 27/32 |  |

## ID phương án để dán vào phiếu chấm

| Chuyến | Hạng | ID |
|---|---|---|
| EV01-01 | 1 | 01a25cb1-99c7-76f7-80b2-f2bda954cd40 |
| EV01-01 | 2 | 01a25cb1-99c7-76f8-b42c-86ca47027308 |
| EV01-01 | 3 | 01a25cb1-99c7-76f9-9e08-2d6e609c02c8 |
| EV01-02 | 1 | 01a25cb1-ae0b-7016-adc1-59fdfe607924 |
| EV01-02 | 2 | 01a25cb1-ae0b-7017-9389-bd814bdbe553 |
| EV01-03 | 1 | 01a25cb1-c5d4-77c5-a0bc-1c5fd0e1c7f1 |
| EV01-03 | 2 | 01a25cb1-c5d4-77c6-b2f8-38559b6af133 |
| EV01-04 | 1 | 01a25cb1-e5c6-7089-8198-fe74229503dc |
| EV01-04 | 2 | 01a25cb1-e5c6-708a-b403-d4a08ae66679 |
| EV01-04 | 3 | 01a25cb1-e5c6-708b-b3d5-cf31b0c4fce5 |
| EV01-05 | 1 | 01a25cb2-0460-709a-95f7-43f83f92eada |
| EV01-05 | 2 | 01a25cb2-0460-709b-b9d5-c0fadffb89f8 |
| EV01-05 | 3 | 01a25cb2-0460-709c-a528-5888f86d1a59 |
| EV01-06 | 1 | 01a25cb2-1742-73d4-b470-abe06669c020 |
| EV01-06 | 2 | 01a25cb2-1742-73d5-9ae1-0bf0e0a02064 |
| EV01-06 | 3 | 01a25cb2-1742-73d6-8e60-83b451ef0d17 |
| EV01-07 | 1 | 01a25cb2-3396-76f1-85c5-5c179ff681f3 |
| EV01-07 | 2 | 01a25cb2-3396-76f2-a2cf-5235f8a1636f |
| EV01-07 | 3 | 01a25cb2-3396-76f3-be3c-a84d18764300 |
| EV01-08 | 1 | 01a25cb2-4e64-71a6-b776-29cb043723ba |
| EV01-08 | 2 | 01a25cb2-4e64-71a7-a59a-068a28edea18 |
| EV01-08 | 3 | 01a25cb2-4e64-71a8-a374-383cd86adb2c |
| EV01-09 | 1 | 01a25cb2-660d-7481-8af8-ce9acbe9de41 |
| EV01-09 | 2 | 01a25cb2-660d-7482-9b0d-9bd89b6694ae |
| EV01-09 | 3 | 01a25cb2-660d-7483-a772-aadd6fc8bbd2 |
| EV01-10 | 1 | 01a25cb2-8095-7524-94a7-4cbc2877f43e |
| EV01-10 | 2 | 01a25cb2-8095-7525-8515-081bd541ffda |
| EV01-10 | 3 | 01a25cb2-8095-7526-b976-ecd0f97b8c88 |
| EV01-11 | 1 | 01a25cb2-8db3-740e-adc1-9a60b7ed28cb |
| EV01-11 | 2 | 01a25cb2-8db3-740f-acd3-a340521a21b7 |
| EV01-11 | 3 | 01a25cb2-8db3-7410-a552-650932e2b9cc |
| EV01-12 | 1 | 01a25cb2-a536-739c-adc7-ac3ded0e291b |
| EV01-12 | 2 | 01a25cb2-a536-739d-a5e4-060b70e28fcd |
| EV01-13 | 1 | 01a25cb2-b7e7-7051-bef0-3ff670055f03 |
| EV01-13 | 2 | 01a25cb2-b7e7-7052-a6da-6f35bd01b497 |
| EV01-13 | 3 | 01a25cb2-b7e7-7053-b484-3e28ec4e6629 |
| EV01-14 | 1 | 01a25cb2-cde3-73bc-8320-edcc3965fd10 |
| EV01-14 | 2 | 01a25cb2-cde3-73bd-9893-dda2c7312e13 |
| EV01-14 | 3 | 01a25cb2-cde3-73be-b336-9bca207c8ca3 |
| EV01-15 | 1 | 01a25cb2-e41a-7029-997a-5cac7db9d45f |
| EV01-15 | 2 | 01a25cb2-e41a-702a-9cbe-9032cb54a571 |
| EV01-15 | 3 | 01a25cb2-e41a-702b-ade5-8a5da19aa71c |
| EV01-16 | 1 | 01a25cb2-ff47-71f0-b5f7-8038c5ee67c2 |
| EV01-16 | 2 | 01a25cb2-ff47-71f1-9fea-9e336299858b |
| EV01-16 | 3 | 01a25cb2-ff47-71f2-919f-10a1abf5623d |
| EV01-17 | 1 | 01a25cb3-2128-7707-bd53-bcfdd18087b6 |
| EV01-17 | 2 | 01a25cb3-2128-7708-bec3-125cab94fc18 |
| EV01-17 | 3 | 01a25cb3-2128-7709-a26b-8c2d0cec1f89 |
| EV01-18 | 1 | 01a25cb3-4301-7609-9e9b-bf898b95392f |
| EV01-18 | 2 | 01a25cb3-4301-760a-84d6-f8b9087988bb |
| EV01-18 | 3 | 01a25cb3-4301-760b-a7aa-8ca3e55be23e |
| EV01-19 | 1 | 01a25cb3-67af-7213-a8bb-bc2bec25923c |
| EV01-19 | 2 | 01a25cb3-67af-7214-b54e-2114d8b7c08e |
| EV01-19 | 3 | 01a25cb3-67af-7215-bc0c-737ec43bcfac |
| EV01-20 | 1 | 01a25cb3-81a9-7222-a77d-9a0c981e9c6e |
| EV01-20 | 2 | 01a25cb3-81a9-7223-8237-d041c234ed97 |
| EV01-20 | 3 | 01a25cb3-81a9-7224-b74e-fa62f8ae6046 |

## Bản ghi máy chủ (generation_run, TASK-037)

- Commit đang chạy: `bfc9b4d3b3db43b8dc937965bfd2af4678ef1f47`
- Prompt: `v5` · mô hình: `gemini-3.5-flash-lite`
- Job có bản ghi: 20/20 · số lần gọi AI: 20 · lần lỗi: 0
- Chi tiết từng lần gọi: [generation-run.tsv](generation-run.tsv)
