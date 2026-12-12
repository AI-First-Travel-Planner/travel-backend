# EVAL-01 · 20261212-1443-lan1

- Ngày chạy (D): 2026-12-12 · máy chủ https://travel-backend-staging-50a365ac.up.railway.app
- Commit: `2fb756c267003b431f04dd855d151731926d4f6c` (origin/main lúc chạy; staging deploy từ main (docs/deploy/staging-railway.md). Đối chiếu bản đang chạy trên Railway nếu nghi lệch.)
- Prompt: `plan-options.v6.md` · mô hình: `gemini-3.5-flash-lite` · bộ mẫu: 2026-12-10

**AC-BE-45.4: đạt** — có ≥1 phương án 20/20 · rank 1 đúng BRULE-ATP-17 20/20 · p95 thời gian tạo 8.8 giây (G-03 < 60)
Chặng xe nội thành không có tuyến Vietmap: 0/331

| Chuyến | Trạng thái | Số PA hiện | Loại | Rank 1 | Giây | Chặng xe thiếu tuyến | Ghi chú |
|---|---|---|---|---|---|---|---|
| [EV01-01](EV01-01.md) | succeeded | 3 | valid, valid, valid | đạt | 4.5 | 0/0 |  |
| [EV01-02](EV01-02.md) | succeeded | 3 | valid, valid, valid | đạt | 4.4 | 0/11 |  |
| [EV01-03](EV01-03.md) | succeeded | 3 | valid, valid, valid | đạt | 7.1 | 0/13 |  |
| [EV01-04](EV01-04.md) | succeeded | 3 | valid, valid, valid | đạt | 6.5 | 0/24 |  |
| [EV01-05](EV01-05.md) | succeeded | 3 | valid, valid, valid | đạt | 6.6 | 0/30 |  |
| [EV01-06](EV01-06.md) | succeeded | 3 | valid, valid, valid | đạt | 4.4 | 0/0 |  |
| [EV01-07](EV01-07.md) | succeeded | 3 | valid, valid, valid | đạt | 8.8 | 0/27 |  |
| [EV01-08](EV01-08.md) | succeeded | 3 | valid, valid, valid | đạt | 6.5 | 0/12 |  |
| [EV01-09](EV01-09.md) | succeeded | 3 | valid, valid, valid | đạt | 6.5 | 0/18 |  |
| [EV01-10](EV01-10.md) | succeeded | 3 | valid, valid, valid | đạt | 4.4 | 0/15 |  |
| [EV01-11](EV01-11.md) | succeeded | 3 | valid, valid, valid | đạt | 4.3 | 0/5 |  |
| [EV01-12](EV01-12.md) | succeeded | 3 | valid, valid, valid | đạt | 6.5 | 0/19 |  |
| [EV01-13](EV01-13.md) | succeeded | 3 | valid, valid, valid | đạt | 4.4 | 0/18 |  |
| [EV01-14](EV01-14.md) | succeeded | 3 | valid, valid, valid | đạt | 6.6 | 0/21 |  |
| [EV01-15](EV01-15.md) | succeeded | 3 | valid, valid, valid | đạt | 6.5 | 0/0 |  |
| [EV01-16](EV01-16.md) | succeeded | 3 | valid, valid, valid | đạt | 6.4 | 0/27 |  |
| [EV01-17](EV01-17.md) | succeeded | 1 | valid | đạt | 8.6 | 0/7 | một phương án |
| [EV01-18](EV01-18.md) | succeeded | 3 | valid, valid, valid | đạt | 8.8 | 0/31 |  |
| [EV01-19](EV01-19.md) | succeeded | 3 | valid, valid, valid | đạt | 10.8 | 0/39 |  |
| [EV01-20](EV01-20.md) | succeeded | 3 | valid, valid, valid | đạt | 7.3 | 0/14 |  |

## ID phương án để dán vào phiếu chấm

| Chuyến | Hạng | ID |
|---|---|---|
| EV01-01 | 1 | 01a26934-e33b-73e1-9219-cb3d74949639 |
| EV01-01 | 2 | 01a26934-e33b-73e2-82a5-85543e8ce764 |
| EV01-01 | 3 | 01a26934-e33b-73e3-87ad-bdae6b02343a |
| EV01-02 | 1 | 01a26934-fd30-736f-a926-6f1bb9689e84 |
| EV01-02 | 2 | 01a26934-fd30-7370-90db-821b06b7f638 |
| EV01-02 | 3 | 01a26934-fd30-7371-9055-b2e21346de8c |
| EV01-03 | 1 | 01a26935-139f-753d-a88a-20ddf81e0b09 |
| EV01-03 | 2 | 01a26935-139f-753e-9de4-6c3a95ace805 |
| EV01-03 | 3 | 01a26935-139f-753f-95a7-a33ac1b86d00 |
| EV01-04 | 1 | 01a26935-3133-702b-9978-ae98d526fd73 |
| EV01-04 | 2 | 01a26935-3134-70e8-998a-3d75db1269f9 |
| EV01-04 | 3 | 01a26935-3134-70e9-9f0f-88d35f1a4c39 |
| EV01-05 | 1 | 01a26935-4ecd-708e-8ec2-05242f77b28a |
| EV01-05 | 2 | 01a26935-4ecd-708f-ad92-c2d9967725cd |
| EV01-05 | 3 | 01a26935-4ecd-7090-a9d6-192bba2339d2 |
| EV01-06 | 1 | 01a26935-5ff7-729a-a33d-10085e2370bf |
| EV01-06 | 2 | 01a26935-5ff7-729b-bdb2-29ad74cbda7e |
| EV01-06 | 3 | 01a26935-5ff7-729c-a917-7410ed49ed6a |
| EV01-07 | 1 | 01a26935-81e7-767e-8c3a-1f52dfdc01b4 |
| EV01-07 | 2 | 01a26935-81e7-767f-a203-1045f4898e3a |
| EV01-07 | 3 | 01a26935-81e7-7680-b964-6fdb9adcfa74 |
| EV01-08 | 1 | 01a26935-9d7a-73e6-9764-a3d2eaf431b0 |
| EV01-08 | 2 | 01a26935-9d7a-73e7-b038-b67103075f4d |
| EV01-08 | 3 | 01a26935-9d7a-73e8-b131-25e507e821d5 |
| EV01-09 | 1 | 01a26935-bde9-727d-859f-1c9f74dc1409 |
| EV01-09 | 2 | 01a26935-bde9-727e-a905-790afd6f5b22 |
| EV01-09 | 3 | 01a26935-bde9-727f-b13d-505baa30f2b0 |
| EV01-10 | 1 | 01a26935-d045-7094-af48-b556916008e6 |
| EV01-10 | 2 | 01a26935-d045-7095-9a2b-69e1398ebf7b |
| EV01-10 | 3 | 01a26935-d045-7096-8513-116714a43fd4 |
| EV01-11 | 1 | 01a26935-e149-7151-b982-ede616cdf870 |
| EV01-11 | 2 | 01a26935-e149-7152-b5bd-6de5f779aa41 |
| EV01-11 | 3 | 01a26935-e149-7153-ba3f-d725b054e859 |
| EV01-12 | 1 | 01a26935-fcb0-7430-8def-45173ab89199 |
| EV01-12 | 2 | 01a26935-fcb0-7431-b99c-73ffbd232878 |
| EV01-12 | 3 | 01a26935-fcb0-7432-8d4e-d63f1de36dd9 |
| EV01-13 | 1 | 01a26936-1336-7010-8792-be2eeb5c1fd5 |
| EV01-13 | 2 | 01a26936-1336-7011-a370-2323f9fed83c |
| EV01-13 | 3 | 01a26936-1336-7012-bd5a-c50ee5fb497c |
| EV01-14 | 1 | 01a26936-2b23-768f-a223-cccd047a3f66 |
| EV01-14 | 2 | 01a26936-2b23-7690-a706-9d0602db073e |
| EV01-14 | 3 | 01a26936-2b23-7691-8af1-4b6265931838 |
| EV01-15 | 1 | 01a26936-48b3-7193-aca3-81d68bf56a64 |
| EV01-15 | 2 | 01a26936-48b3-7194-841a-fdaa576366da |
| EV01-15 | 3 | 01a26936-48b3-7195-81b0-c76d6532e2cf |
| EV01-16 | 1 | 01a26936-6252-71a8-9916-63a27af01c58 |
| EV01-16 | 2 | 01a26936-6252-71a9-9be7-7b3c6997d360 |
| EV01-16 | 3 | 01a26936-6252-71aa-b2cf-96e3c96f2ade |
| EV01-17 | 1 | 01a26936-8261-735d-bdf8-0926f9e3028e |
| EV01-18 | 1 | 01a26936-a5c2-728d-8d20-a4033e36e799 |
| EV01-18 | 2 | 01a26936-a5c2-728e-b618-aded60050188 |
| EV01-18 | 3 | 01a26936-a5c2-728f-8314-4f5187e1c321 |
| EV01-19 | 1 | 01a26936-d4d7-71c8-9808-c10258f8c9c0 |
| EV01-19 | 2 | 01a26936-d4d7-71c9-bee2-652f4717f352 |
| EV01-19 | 3 | 01a26936-d4d7-71ca-a747-ad851fed06c4 |
| EV01-20 | 1 | 01a26936-eeab-701a-b4d5-71384e0d01bf |
| EV01-20 | 2 | 01a26936-eeab-701b-bb3c-1c723deffe99 |
| EV01-20 | 3 | 01a26936-eeab-701c-8fbb-fff10206dad7 |

## Bản ghi máy chủ (generation_run, TASK-037)

- Commit đang chạy: `2fb756c267003b431f04dd855d151731926d4f6c`
- Prompt: `v6` · mô hình: `gemini-3.5-flash-lite`
- Job có bản ghi: 20/20 · số lần gọi AI: 20 · lần lỗi: 0
- Chi tiết từng lần gọi: [generation-run.tsv](generation-run.tsv)
