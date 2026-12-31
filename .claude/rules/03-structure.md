# Structure Rules — afp-backend

> Cây thư mục mã nguồn chi tiết điền sau ADR-E02. Các ranh giới dưới đây **không phụ thuộc stack**.
> ⏳ Bảng module là **đề xuất lúc dựng scaffold (23/10)** — Backend TL xác nhận hoặc sửa khi audit harness ở nhóm Nền; sau đó đổi = ADR-BE.

## Ranh giới domain (module)

| Module | Sở hữu | Feature |
|---|---|---|
| `account` | Người dùng, đăng nhập, hồ sơ, xoá tài khoản | FL-01, 02, 03 |
| `trip` | Chuyến đi, danh mục điểm đến, phân tích yêu cầu | FL-04, 05, 06 |
| `planner` | Sinh ứng viên (gọi AI), **bộ kiểm ràng buộc tất định**, xếp hạng, phương án thay thế, tạo lại | FL-07, 08, 14, 20 |
| `costing` | Ước tính chi phí, dự phòng, phần vượt ngân sách | FL-13 |
| `place` | Dữ liệu địa điểm 6 điểm đến, giờ mở cửa, thời lượng, giá, liên kết nhà cung cấp | FL-10, 11, 12, 30, 35 |
| `routing` | Tuyến, thời gian, khoảng cách, thứ tự điểm đến | FL-09, 17, 18 |
| `itinerary` | Lưu, mở lại, chỉnh sửa thủ công | FL-15, 16 |
| `web` | Trang xoá tài khoản + chính sách quyền riêng tư | FL-03, 34 |
| `media` | Ảnh dùng chung: chữ ký tải thẳng lên kho, kiểm lại, kiểm nội dung, trạng thái, xoá ở kho (CR-008, ADR-E11, TASK-070). Module khác chỉ giữ `mediaId`, báo đang giữ qua `MediaHolders`, bắt đầu và thôi giữ qua `MediaService.attach`, `release` (TASK-176) | FR-NN-87 (RD) |
| `assistant` | Trợ lý La Cà: hỏi đáp, đề xuất sửa lịch (không tự sửa), cuộc trò chuyện giữ tạm trong phiên, lượt mỗi ngày (CR-011, TASK-073) | FR-ATP-31 |
| `community` | Hồ sơ, theo dõi, chặn, ẩn, báo cáo, chia sẻ chuyến, bài check-in, bảng tin, thích, bình luận, mục đã lưu, đánh giá địa điểm (CR-007, TASK-046 → 065, 187, 188). Vị trí người dùng chỉ dùng trong lời gọi, không lưu, không log. Module khác hỏi qua `CommunityNotificationQueries`, `CommunityChatQueries` | FR-BE-49 → 65 |
| `collab` | Đi cùng nhau: lời mời, mã tham gia, yêu cầu vào chuyến (CR-027, TASK-212). Thành viên và vai trò do module `trip` giữ; mọi module hỏi quyền ở `TripService`, không tự so `account_id`. Không log tên người, mã | FR-BE-68, 69 |
| `chat` | Nhắn riêng hai người: cuộc, tin, bù tin theo `syncSeq`, thu hồi, tim, tìm, gửi nhiều người (CR-023, TASK-193, 194). Mọi lần ghi tin khoá dòng cuộc trước; không log chữ của tin. Nhóm chat của chuyến đi theo thành viên chuyến qua `TripMemberEvents` (CR-027, TASK-214) | FR-BE-67, 69 |
| `realtime` | Vé một lần và WebSocket phát thay đổi của nhắn riêng khi App đang mở (CR-026, ADR-E14, TASK-202). Vé và kết nối chỉ ở bộ nhớ, một replica. Chỉ phát sau commit; dữ liệu lấy qua `ChatService`; không log vé, URI hay khung | FR-KP-73 |
| `tour` | Tour quanh điểm đến: danh sách, chi tiết, bộ tour mẫu (CR-028, TASK-218). Chỉ đọc; ảnh mượn của địa điểm qua `PlacePhotoQueries` | FR-BE-70 |
| `expense` | Chi tiêu của chuyến: ghi, sửa, xoá khoản chi, tổng hợp, ngưỡng ngân sách (CR-029, TASK-219). Lần ghi nào cũng khoá dòng chuyến qua `TripService.lockForEdit`; không log mô tả, số tiền | FR-BE-71 |
| `integrations` | Adapter duy nhất tới dịch vụ ngoài (AI, dữ liệu, bản đồ, email, kho ảnh) | — |

## Luật lớp (bắt buộc)

1. **Chỉ `integrations/` gọi dịch vụ ngoài.** Module nghiệp vụ gọi qua interface; mỗi adapter có bản thật + bản mock (ADR-E07).
2. **Logic quyết định là hàm thuần**: kiểm ràng buộc lịch, tính chi phí, xếp hạng — không I/O, test được bằng dữ liệu cố định.
3. **AI chỉ chọn từ dữ liệu đã cấp.** Đầu ra AI luôn qua bộ kiểm ràng buộc trước khi tới người dùng; địa điểm không có trong dữ liệu ⇒ loại.
4. Module không đọc thẳng bảng của module khác — gọi qua service của module đó.
5. Controller/handler không chứa nghiệp vụ; chỉ map request ↔ DTO và gọi service.
6. Đường dẫn API theo `afp-ecosystem/api-contracts/_conventions.md` §2; không hardcode chuỗi path rải rác — gom một chỗ.

## Thư mục ngoài mã nguồn

```
afp-backend/
├── specs/afp-backend/docs/specs/{PRD.md, architecture.md, TEST_PLAN.md, tasks/}
├── docs/progress/{BLOCKERS.md, DEPLOYS.md, bugs/, journal/}
├── prompts/        prompt có version — đổi = commit spec(prompt)
├── evals/          bộ đánh giá AI, gồm bộ 20 chuyến FL-33
├── spikes/         thử nghiệm có nhãn, không merge vào mã chính
├── scripts/        hook-*.sh
└── sprints/
```
