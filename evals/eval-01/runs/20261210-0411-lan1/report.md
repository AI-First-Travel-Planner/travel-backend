# EVAL-01 · 20261210-0411-lan1

- Ngày chạy (D): 2026-12-10 · máy chủ https://travel-backend-staging-50a365ac.up.railway.app
- Commit: `bfc9b4d3b3db43b8dc937965bfd2af4678ef1f47` (origin/main lúc chạy; staging deploy từ main (docs/deploy/staging-railway.md). Đối chiếu bản đang chạy trên Railway nếu nghi lệch.)
- Prompt: `plan-options.v5.md` · mô hình: `gemini-3.5-flash-lite` · bộ mẫu: 2026-12-10

**AC-BE-45.4: đạt** — có ≥1 phương án 20/20 · rank 1 đúng BRULE-ATP-17 20/20 · p95 thời gian tạo 11.1 giây (G-03 < 60)
Chặng xe nội thành không có tuyến Vietmap: 0/325

| Chuyến | Trạng thái | Số PA hiện | Loại | Rank 1 | Giây | Chặng xe thiếu tuyến | Ghi chú |
|---|---|---|---|---|---|---|---|
| [EV01-01](EV01-01.md) | succeeded | 3 | valid, valid, valid | đạt | 4.8 | 0/0 |  |
| [EV01-02](EV01-02.md) | succeeded | 3 | valid, valid, valid | đạt | 4.7 | 0/13 |  |
| [EV01-03](EV01-03.md) | succeeded | 1 | valid | đạt | 4.6 | 0/2 | một phương án |
| [EV01-04](EV01-04.md) | succeeded | 3 | valid, valid, valid | đạt | 6.8 | 0/21 |  |
| [EV01-05](EV01-05.md) | succeeded | 3 | valid, valid, valid | đạt | 7.1 | 0/40 |  |
| [EV01-06](EV01-06.md) | succeeded | 3 | valid, valid, valid | đạt | 4.8 | 0/0 |  |
| [EV01-07](EV01-07.md) | succeeded | 3 | valid, valid, valid | đạt | 6.8 | 0/18 |  |
| [EV01-08](EV01-08.md) | succeeded | 2 | valid, valid | đạt | 4.7 | 0/7 |  |
| [EV01-09](EV01-09.md) | succeeded | 3 | valid, valid, valid | đạt | 6.7 | 0/26 |  |
| [EV01-10](EV01-10.md) | succeeded | 3 | valid, valid, valid | đạt | 4.6 | 0/6 |  |
| [EV01-11](EV01-11.md) | succeeded | 3 | valid, valid, valid | đạt | 4.5 | 0/4 |  |
| [EV01-12](EV01-12.md) | succeeded | 3 | valid, valid, valid | đạt | 6.7 | 0/18 |  |
| [EV01-13](EV01-13.md) | succeeded | 3 | valid, valid, valid | đạt | 7.1 | 0/17 |  |
| [EV01-14](EV01-14.md) | succeeded | 3 | valid, valid, valid | đạt | 4.7 | 0/15 |  |
| [EV01-15](EV01-15.md) | succeeded | 3 | valid, valid, valid | đạt | 6.8 | 0/0 |  |
| [EV01-16](EV01-16.md) | succeeded | 3 | valid, valid, valid | đạt | 6.8 | 0/17 |  |
| [EV01-17](EV01-17.md) | succeeded | 3 | valid, valid, valid | đạt | 9 | 0/21 |  |
| [EV01-18](EV01-18.md) | succeeded | 3 | valid, valid, valid | đạt | 11.1 | 0/38 |  |
| [EV01-19](EV01-19.md) | succeeded | 3 | valid, valid, valid | đạt | 11.2 | 0/33 |  |
| [EV01-20](EV01-20.md) | succeeded | 3 | valid, valid, valid | đạt | 8.8 | 0/29 |  |

## ID phương án để dán vào phiếu chấm

| Chuyến | Hạng | ID |
|---|---|---|
| EV01-01 | 1 | 01a25ca5-d39b-72fd-b9a6-ee126ca703dc |
| EV01-01 | 2 | 01a25ca5-d39b-72fe-8169-ea4d0d7e9a71 |
| EV01-01 | 3 | 01a25ca5-d39b-72ff-a6a0-15da13ad57f8 |
| EV01-02 | 1 | 01a25ca5-ebc4-7708-9e34-d019bc363fb0 |
| EV01-02 | 2 | 01a25ca5-ebc4-7709-aa77-a342030e75ca |
| EV01-02 | 3 | 01a25ca5-ebc4-770a-b826-8b65e5414487 |
| EV01-03 | 1 | 01a25ca5-ff55-75cd-9031-40ad97131225 |
| EV01-04 | 1 | 01a25ca6-1ad1-7365-a7e2-ebdbc40fa9d5 |
| EV01-04 | 2 | 01a25ca6-1ad1-7366-91f8-007b3839b311 |
| EV01-04 | 3 | 01a25ca6-1ad1-7367-b05d-49dbbe6bbd7e |
| EV01-05 | 1 | 01a25ca6-3c4d-7723-8ddb-37ea8bdf65cc |
| EV01-05 | 2 | 01a25ca6-3c4d-7724-bd27-c767b4649536 |
| EV01-05 | 3 | 01a25ca6-3c4d-7725-ae39-f046f56ee44c |
| EV01-06 | 1 | 01a25ca6-4945-7166-9b34-de4f2bcc568f |
| EV01-06 | 2 | 01a25ca6-4945-7167-b4a8-8b339f4dbe28 |
| EV01-06 | 3 | 01a25ca6-4945-7168-a9c8-7192b5d389dc |
| EV01-07 | 1 | 01a25ca6-65c4-764f-b6b7-6b4f3def7c49 |
| EV01-07 | 2 | 01a25ca6-65c4-7650-abbf-88002acdd216 |
| EV01-07 | 3 | 01a25ca6-65c4-7651-a5b2-da5eaf16a140 |
| EV01-08 | 1 | 01a25ca6-7f24-72a0-b543-e84ec837376f |
| EV01-08 | 2 | 01a25ca6-7f24-72a1-acb1-f68e0dc15d9d |
| EV01-09 | 1 | 01a25ca6-9bad-7562-a138-edc18393f773 |
| EV01-09 | 2 | 01a25ca6-9bad-7563-b16e-eb1059b455fe |
| EV01-09 | 3 | 01a25ca6-9bad-7564-b798-759971c2e395 |
| EV01-10 | 1 | 01a25ca6-b18a-7527-97fb-2f893aefe293 |
| EV01-10 | 2 | 01a25ca6-b18a-7528-9e87-476dcc225ffe |
| EV01-10 | 3 | 01a25ca6-b18a-7529-a253-b0b2e95ebcfb |
| EV01-11 | 1 | 01a25ca6-c110-7367-bf87-f72b8221cd0f |
| EV01-11 | 2 | 01a25ca6-c110-7368-bf37-08495f2636ad |
| EV01-11 | 3 | 01a25ca6-c110-7369-8cad-2de8f675ae56 |
| EV01-12 | 1 | 01a25ca6-e22d-747b-8f5a-719d5f119f86 |
| EV01-12 | 2 | 01a25ca6-e22d-747c-82f1-262556230637 |
| EV01-12 | 3 | 01a25ca6-e22d-747d-bd3b-0e3bf10b856e |
| EV01-13 | 1 | 01a25ca6-fa3b-75f0-8e2f-b9ed5af08dd9 |
| EV01-13 | 2 | 01a25ca6-fa3b-75f1-82bf-4300288b2dc9 |
| EV01-13 | 3 | 01a25ca6-fa3b-75f2-a540-84e66eeb355d |
| EV01-14 | 1 | 01a25ca7-14f0-7307-8d83-3755ddb7999c |
| EV01-14 | 2 | 01a25ca7-14f0-7308-a7b8-1e65e3d3e1d7 |
| EV01-14 | 3 | 01a25ca7-14f0-7309-941a-563fe4b1b62f |
| EV01-15 | 1 | 01a25ca7-329c-7137-ab8a-2e4a783a0993 |
| EV01-15 | 2 | 01a25ca7-329c-7138-bbc9-18e44acfc04a |
| EV01-15 | 3 | 01a25ca7-329c-7139-9a36-3085bbdb39be |
| EV01-16 | 1 | 01a25ca7-4a77-709c-ad03-536ce32e9526 |
| EV01-16 | 2 | 01a25ca7-4a77-709d-9f3f-43d80864c965 |
| EV01-16 | 3 | 01a25ca7-4a77-709e-8741-49fc17c7a05a |
| EV01-17 | 1 | 01a25ca7-7094-73a0-ba93-33b19e15fc82 |
| EV01-17 | 2 | 01a25ca7-7094-73a1-9526-3aa9456670d9 |
| EV01-17 | 3 | 01a25ca7-7094-73a2-a0a7-055de7b371ed |
| EV01-18 | 1 | 01a25ca7-9cfb-7182-8ebd-d5dee977e1b4 |
| EV01-18 | 2 | 01a25ca7-9cfb-7183-8f04-349f34fc3b00 |
| EV01-18 | 3 | 01a25ca7-9cfb-7184-9239-9877d9adf7e7 |
| EV01-19 | 1 | 01a25ca7-cab9-708a-9980-04404f64d3be |
| EV01-19 | 2 | 01a25ca7-cab9-708b-aef6-cfebdc8082a8 |
| EV01-19 | 3 | 01a25ca7-cab9-708c-b605-c7269097af7e |
| EV01-20 | 1 | 01a25ca7-f00a-70ba-9a16-18fbc606613c |
| EV01-20 | 2 | 01a25ca7-f00a-70bb-ae73-adbc7d830c3d |
| EV01-20 | 3 | 01a25ca7-f00a-70bc-9cce-649aecb60119 |

## Bản ghi máy chủ (generation_run, TASK-037)

- Commit đang chạy: `bfc9b4d3b3db43b8dc937965bfd2af4678ef1f47`
- Prompt: `v5` · mô hình: `gemini-3.5-flash-lite`
- Job có bản ghi: 20/20 · số lần gọi AI: 20 · lần lỗi: 0
- Chi tiết từng lần gọi: [generation-run.tsv](generation-run.tsv)
