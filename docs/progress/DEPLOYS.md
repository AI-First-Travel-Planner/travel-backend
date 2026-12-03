# DEPLOYS — afp-backend

> Ghi **trong lượt deploy** (ledger-first). Production cần gõ `CONFIRM PROD` (skill `deploy`).
> Staging: Railway, tự deploy khi merge `main` (TASK-022, `docs/deploy/staging-railway.md`). Mỗi lần deploy ghi một dòng: SHA, kết quả `/healthz` và newman.

| Ngày giờ | Môi trường | Version / SHA | Task / Bug | Người | Rollback về | Kết quả |
|---|---|---|---|---|---|---|
