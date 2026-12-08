# 08/12/2026 — Chốt nghiệp vụ backend (OQ-BE, CQ-IT)

## Thẩm quyền
- Ghi nhận: Bình nêu 08/12/2026 "giờ tôi được quyền quyết định nghiệp vụ backend rồi" → thêm §A vào phạm vi của Bình trong `.claude/rules/00-authority.md`, treo hard rule #1, #3 theo §A khi Bình chốt. Sang xác nhận khi duyệt PR.

## Quyết định (Bình chốt 08/12/2026; câu 1: "câu 1 tôi chốt luôn không cần chờ")
1. **OQ-BE-10** — code chọn top 3: lưu trú theo điểm đến, ăn uống theo ngày; xếp theo mức khớp sở thích, rồi đánh giá nếu có nguồn hợp lệ; thiếu dữ liệu ⇒ thứ tự ổn định theo `sourceRef`, hiện trường thiếu; dưới 3 ứng viên ⇒ trả số thực có. Lệch ADR-E03 mục 1.3 ⇒ ghi bổ sung ADR + `DECISIONS.md`. Mở khoá TASK-028. Lưu ý: dữ liệu Hà Nội hiện 6 lưu trú + 12 ăn uống, chưa có đánh giá, thẻ sở thích ⇒ thực tế xếp theo `sourceRef` tới khi bổ sung.
2. **OQ-BE-03** — đệm 15 phút (`app.planner.unknown-leg-buffer-minutes`), chặng vẫn `unknown`.
3. **OQ-BE-06** — tiêu chí ngày liên tỉnh giữ như code (`ScheduledPlan`).
4. **OQ-BE-08** — xe máy/ô tô cá nhân thiếu giá ⇒ "chưa gồm: gửi xe"; phương án khác `not_applicable`.
5. **OQ-BE-12** — giữ bản ghi và `id` khi còn được tham chiếu, ẩn khỏi tìm kiếm và ứng viên mới. Cần phiếu riêng trước khi nạp 5 điểm đến còn lại (`load` hiện từ chối cả lượt).
6. **CQ-IT-06** — đường (a): dừng tạo lại trước khi gọi AI, job `failed` `PLANNER_NO_OPTION`, giữ lịch trình cũ (như TASK-023).
7. **CQ-IT-02** — chặn giờ bắt đầu bằng giờ kết thúc (`endTime > startTime`, `422`).
8. **Gemini `429`** — giữ dừng job, không thử lại (TASK-018); xem lại nếu log staging cho thấy `429` lặp.

## Ghi vết
- Spec: nhánh `backend/spec/chot-oq-backend-0812` (PRD §10b, AC-BE-27.5, 28.6, 35.7, 38.4; `itinerary-api.md` v0.5, CASC-E-012; ADR-E03 bổ sung; DECISIONS).
- Code không đổi: câu 2, 3, 4, 6, 7, 8 khớp hành vi hiện có; câu 1 làm ở TASK-028; câu 5 cần phiếu mới.
