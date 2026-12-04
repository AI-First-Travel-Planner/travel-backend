# DEPLOYS — afp-backend

> Ghi **trong lượt deploy** (ledger-first). Production cần gõ `CONFIRM PROD` (skill `deploy`).
> Staging: Railway, tự deploy khi merge `main` (TASK-022, `docs/deploy/staging-railway.md`). Mỗi lần deploy ghi một dòng: SHA, kết quả `/healthz` và newman.

| Ngày giờ | Môi trường | Version / SHA | Task / Bug | Người | Rollback về | Kết quả |
|---|---|---|---|---|---|---|
| 2026-12-03 17:47 ICT (bắt đầu deploy) | staging (Railway) | [`8198c5e`](https://github.com/AI-First-Travel-Planner/travel-backend/commit/8198c5e602e48a5804a3041b24c6a7f8d4e8cf06) | TASK-022 / PR #34 | Bình | — (lần deploy đầu) | **ĐẠT AC-T022-4 và AC-T022-5.** GitHub `main` tự deploy, [deployment](https://railway.com/project/f4de3a4e-07f6-467c-b29c-ab830aac4f5b/service/8d058706-22a6-4ff3-b122-018936e83641?environmentId=1c185c9e-92a7-4fe0-9a64-613edee231ce&id=051404bf-1fe1-4a6b-8837-d6640ec85f1d#deploy) Active sau khi healthcheck qua. Flyway áp thành công 9 migration. [HTTPS `/healthz`](https://travel-backend-staging-50a365ac.up.railway.app/healthz) `200`. `GET /api/app/v1/account/me` trả `401` khi thiếu token và khi dùng token mock. Newman với Firebase thật (`ai-planner-g14`) qua 21 request, 38 kiểm tra, 0 lỗi. SP-01 qua 8 lượt gọi, 11 kiểm tra, 0 lỗi. Backend ở Southeast Asia (`asia-southeast1-eqsg3a`), gói Trial. |
