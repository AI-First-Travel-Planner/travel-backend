<!-- Tiêu đề: (backend) feat(TASK-NNN): … — travel-spec docs/specflow/TRACEABILITY.md §4 -->

## Spec

- TASK: `afp-backend/docs/specs/tasks/TASK-NNN.md` — submodule `specs/` ghim ở commit `<sha>`
- Feature / FR: F-GDn-xx · FR-BE-xx
- Contract (nếu có): `api-contracts/<file>.md` vX.Y

## Thay đổi

<sơ đồ nhỏ, cây file hoặc pseudocode — chỉ thứ cần để hiểu>

## Bằng chứng

- [ ] `test(TASK-NNN)` đỏ trước, `feat(TASK-NNN)` xanh sau — <link commit / log>
- [ ] CI xanh (build + test)
- [ ] Chỉ đụng file trong §12 của TASK
- Coverage: toàn hệ __% (ngưỡng ≥70%) · logic lõi __% (ngưỡng ≥85% — bộ kiểm ràng buộc, bộ xếp giờ, tính chi phí)

## Review

- Agent `reviewer`: APPROVE / REQUEST CHANGES — <dán kết luận 9 mục>
- [ ] Chạm module critical (đăng nhập · xoá tài khoản · Data safety · bộ kiểm ràng buộc · adapter AI · tính chi phí FL-13) → Sang đọc kỹ toàn bộ diff (không lướt) trước khi merge
- Người duyệt: @Sang-Dev-IT
- [ ] PR do Sang mở (⚖️ kiêm vai: người viết = người duyệt) → dán kết luận agent phản biện

## Cần anh/chị nhìn

<đúng một câu>
