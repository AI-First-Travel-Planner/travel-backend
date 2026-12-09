# EVAL-01 · 20261210-0420-lan1

- Ngày chạy (D): 2026-12-10 · máy chủ https://travel-backend-staging-50a365ac.up.railway.app
- Commit: `bfc9b4d3b3db43b8dc937965bfd2af4678ef1f47` (origin/main lúc chạy; staging deploy từ main (docs/deploy/staging-railway.md). Đối chiếu bản đang chạy trên Railway nếu nghi lệch.)
- Prompt: `plan-options.v5.md` · mô hình: `gemini-3.5-flash-lite` · bộ mẫu: 2026-12-10

**AC-BE-45.4: đạt** — có ≥1 phương án 20/20 · rank 1 đúng BRULE-ATP-17 20/20 · p95 thời gian tạo 9 giây (G-03 < 60)
Chặng xe nội thành không có tuyến Vietmap: 0/328

| Chuyến | Trạng thái | Số PA hiện | Loại | Rank 1 | Giây | Chặng xe thiếu tuyến | Ghi chú |
|---|---|---|---|---|---|---|---|
| [EV01-01](EV01-01.md) | succeeded | 3 | valid, valid, valid | đạt | 2.4 | 0/0 |  |
| [EV01-02](EV01-02.md) | succeeded | 3 | valid, valid, valid | đạt | 4.5 | 0/5 |  |
| [EV01-03](EV01-03.md) | succeeded | 1 | valid | đạt | 4.5 | 0/2 | một phương án |
| [EV01-04](EV01-04.md) | succeeded | 3 | valid, valid, valid | đạt | 6.6 | 0/21 |  |
| [EV01-05](EV01-05.md) | succeeded | 3 | valid, valid, valid | đạt | 4.5 | 0/15 |  |
| [EV01-06](EV01-06.md) | succeeded | 3 | valid, valid, valid | đạt | 4.6 | 0/0 |  |
| [EV01-07](EV01-07.md) | succeeded | 3 | valid, valid, valid | đạt | 7.5 | 0/21 |  |
| [EV01-08](EV01-08.md) | succeeded | 3 | valid, valid, valid | đạt | 4.6 | 0/6 |  |
| [EV01-09](EV01-09.md) | succeeded | 3 | valid, valid, valid | đạt | 6.7 | 0/27 |  |
| [EV01-10](EV01-10.md) | succeeded | 3 | valid, valid, valid | đạt | 4.5 | 0/15 |  |
| [EV01-11](EV01-11.md) | succeeded | 3 | valid, valid, valid | đạt | 4.5 | 0/7 |  |
| [EV01-12](EV01-12.md) | succeeded | 3 | valid, valid, valid | đạt | 4.5 | 0/10 |  |
| [EV01-13](EV01-13.md) | succeeded | 3 | valid, valid, valid | đạt | 4.5 | 0/17 |  |
| [EV01-14](EV01-14.md) | succeeded | 3 | valid, valid, valid | đạt | 4.5 | 0/12 |  |
| [EV01-15](EV01-15.md) | succeeded | 3 | valid, valid, valid | đạt | 6.8 | 0/0 |  |
| [EV01-16](EV01-16.md) | succeeded | 3 | valid, valid, valid | đạt | 6.7 | 0/20 |  |
| [EV01-17](EV01-17.md) | succeeded | 3 | valid, valid, valid | đạt | 9 | 0/35 |  |
| [EV01-18](EV01-18.md) | succeeded | 3 | valid, valid, valid | đạt | 6.6 | 0/24 |  |
| [EV01-19](EV01-19.md) | succeeded | 3 | valid, valid, valid | đạt | 11.4 | 0/53 |  |
| [EV01-20](EV01-20.md) | succeeded | 3 | valid, valid, valid | đạt | 6.8 | 0/38 |  |

## ID phương án để dán vào phiếu chấm

| Chuyến | Hạng | ID |
|---|---|---|
| EV01-01 | 1 | 01a25cad-bc52-7235-838c-f0d834e5ec7f |
| EV01-01 | 2 | 01a25cad-bc52-7236-97df-18767f0f7874 |
| EV01-01 | 3 | 01a25cad-bc52-7237-ac80-e926a271c960 |
| EV01-02 | 1 | 01a25cad-c9f7-7085-a24b-7a93b48cbd45 |
| EV01-02 | 2 | 01a25cad-c9f7-7086-a7f1-c751ea028536 |
| EV01-02 | 3 | 01a25cad-c9f7-7087-83aa-eccefc499de6 |
| EV01-03 | 1 | 01a25cad-dedb-73b5-941f-2eb614d73ee1 |
| EV01-04 | 1 | 01a25cad-fa37-74fc-a28f-24d10ed8a7e5 |
| EV01-04 | 2 | 01a25cad-fa37-74fd-8878-ce90da740791 |
| EV01-04 | 3 | 01a25cad-fa37-74fe-a39f-97c0fb2587ee |
| EV01-05 | 1 | 01a25cae-120e-70c9-89b1-166e0212d56c |
| EV01-05 | 2 | 01a25cae-120e-70ca-9638-1d56bd991172 |
| EV01-05 | 3 | 01a25cae-120e-70cb-a13c-097f657cd2f8 |
| EV01-06 | 1 | 01a25cae-21cc-760e-91e9-1e7fcafba2f7 |
| EV01-06 | 2 | 01a25cae-21cc-760f-88d6-bf31a2479f70 |
| EV01-06 | 3 | 01a25cae-21cc-7610-b3ad-413fc2186f59 |
| EV01-07 | 1 | 01a25cae-3d3a-75bd-b26b-3ffbc25f26c9 |
| EV01-07 | 2 | 01a25cae-3d3a-75be-8355-d3b12d130622 |
| EV01-07 | 3 | 01a25cae-3d3a-75bf-a9a1-ec9d6a10e21f |
| EV01-08 | 1 | 01a25cae-5321-71e5-b50f-6c63a63ab286 |
| EV01-08 | 2 | 01a25cae-5321-71e6-b6be-0ad23fd36cff |
| EV01-08 | 3 | 01a25cae-5321-71e7-b18c-48623177be19 |
| EV01-09 | 1 | 01a25cae-6fa3-71fd-b9b9-cb91062d9d08 |
| EV01-09 | 2 | 01a25cae-6fa3-71fe-8a1e-c04fd32e5205 |
| EV01-09 | 3 | 01a25cae-6fa3-71ff-ba19-2d96f70fc11b |
| EV01-10 | 1 | 01a25cae-8a2f-75bb-904c-a1b459701247 |
| EV01-10 | 2 | 01a25cae-8a2f-75bc-bf53-dd0c420b1517 |
| EV01-10 | 3 | 01a25cae-8a2f-75bd-8469-e9fcd832d67a |
| EV01-11 | 1 | 01a25cae-976c-7425-8a3d-bcc982215654 |
| EV01-11 | 2 | 01a25cae-976c-7426-913e-cd503c9888b8 |
| EV01-11 | 3 | 01a25cae-976c-7427-b5ca-a84d966ffa09 |
| EV01-12 | 1 | 01a25cae-aeb8-75dd-885b-dbb3711e6885 |
| EV01-12 | 2 | 01a25cae-aeb8-75de-b09a-1356b14956a7 |
| EV01-12 | 3 | 01a25cae-aeb8-75df-8510-7cb31d7748ca |
| EV01-13 | 1 | 01a25cae-c3f0-7177-8a33-9290f0d80301 |
| EV01-13 | 2 | 01a25cae-c3f0-7178-99b2-90a868b10512 |
| EV01-13 | 3 | 01a25cae-c3f0-7179-9061-42c6f1d090ad |
| EV01-14 | 1 | 01a25cae-d21f-7240-8862-840feae2a653 |
| EV01-14 | 2 | 01a25cae-d21f-7241-80e1-929b5567c777 |
| EV01-14 | 3 | 01a25cae-d21f-7242-8c66-a179d1bf8b26 |
| EV01-15 | 1 | 01a25cae-ef9b-718c-8ebd-c89ef10cbcac |
| EV01-15 | 2 | 01a25cae-ef9b-718d-9e8e-67aa1491624d |
| EV01-15 | 3 | 01a25cae-ef9b-718e-83b7-2526ea675d08 |
| EV01-16 | 1 | 01a25caf-0d2e-7690-88fc-80b40d832ea2 |
| EV01-16 | 2 | 01a25caf-0d2e-7691-a7c6-d9186e88930c |
| EV01-16 | 3 | 01a25caf-0d2e-7692-92d9-8bc712e6eac3 |
| EV01-17 | 1 | 01a25caf-3c92-7374-9577-366acecbf0c8 |
| EV01-17 | 2 | 01a25caf-3c92-7375-8765-95c265d2f2f3 |
| EV01-17 | 3 | 01a25caf-3c92-7376-884e-3a175c4c9782 |
| EV01-18 | 1 | 01a25caf-5a34-747a-bc6f-34e21684b71f |
| EV01-18 | 2 | 01a25caf-5a34-747b-91d6-f60c50e7e959 |
| EV01-18 | 3 | 01a25caf-5a34-747c-9f28-904192949d74 |
| EV01-19 | 1 | 01a25caf-8a00-7706-92d8-3376866ae8cd |
| EV01-19 | 2 | 01a25caf-8a00-7707-97da-4ba9a737802a |
| EV01-19 | 3 | 01a25caf-8a00-7708-9030-2ae14665f03f |
| EV01-20 | 1 | 01a25caf-a3cf-7539-8e5c-5f38e8c2e260 |
| EV01-20 | 2 | 01a25caf-a3cf-753a-92f4-fc7b933bdd45 |
| EV01-20 | 3 | 01a25caf-a3cf-753b-984e-c926a7edc6ac |

## Bản ghi máy chủ (generation_run, TASK-037)

- Commit đang chạy: `bfc9b4d3b3db43b8dc937965bfd2af4678ef1f47`
- Prompt: `v5` · mô hình: `gemini-3.5-flash-lite`
- Job có bản ghi: 20/20 · số lần gọi AI: 20 · lần lỗi: 0
- Chi tiết từng lần gọi: [generation-run.tsv](generation-run.tsv)
