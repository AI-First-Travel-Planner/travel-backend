# Sổ migration Flyway

> Mỗi version **một chủ**. Lấy số = thêm dòng vào bảng này **qua PR, trước khi code** (ghi kèm ở §12 của phiếu TASK). PR nào merge trước thì giữ số; PR sau đổi số rồi rebase.
> Kiểm tự động: `FlywayMigrationVersionsTest` (không cần Docker) + CI `./gradlew clean build` cho mọi PR.
> ⏳ Quy ước này chờ Backend TL chốt (đề xuất 16/11/2026 sau BUG-002). Đường khác đang cân nhắc: version theo thời gian (`V2026_11_16_1030__…`) từ V6 trở đi.

## Quy tắc
- File: `src/main/resources/db/migration/V{n}__{mô_tả_snake_case}.sql`, forward-only — **không sửa** file đã merge vào `main`; sai thì thêm version mới.
- Mỗi migration thuộc đúng một TASK/BUG và một module sở hữu (rule 03). Không tạo sẵn bảng cho task chưa viết phiếu.
- Đổi schema là quyết định kiến trúc (hard rule #6): bảng/cột mới phải có trong phiếu TASK §5b đã duyệt.
- Extension Postgres mới (vd `vector`) cần ADR + dòng `02-tech-stack.md` trước.
- Xoá/đổi một migration đã chạy ở máy dev ⇒ ghi rõ trong PR cách làm lại DB local (`docker compose down -v` → `up -d`).

## Bảng

| Version | File | TASK/BUG | Module | Người | Trạng thái |
|---|---|---|---|---|---|
| V1 | `V1__enable_postgis.sql` | khung (ADR-E02) | — | | trên `main` |
| V2 | `V2__account_consent.sql` | TASK-003 | account | | trên `main` |
| V3 | `V3__idempotency_key.sql` | TASK-003 | common | | trên `main` |
| V4 | `V4__travel_profile.sql` | TASK-004 | account | | trên `main` (`V4__enable_pgvector.sql` gỡ ở BUG-002) |
| V5 | `V5__trip.sql` | TASK-005 | trip | | PR #14 |
| V6 | `V6__plan_job.sql` | TASK-015 (tách từ TASK-011) | planner | Bình | trên `main` (PR #21) |
| V7 | `V7__idempotency_lease.sql` | BUG-003 | common | Bình | trên `main` (PR #22) |
| V8 | `V8__itinerary.sql` | TASK-016 | itinerary | Bình | trên `main` (PR #27) |
| V9 | `V9__account_deletion_sign_out.sql` | TASK-017 | account | Bình | PR TASK-017 |
| V10 | `V10__place.sql` | TASK-020 | place | Bình | trên `main` (PR #35) |
| V11 | `V11__plan_option_report.sql` | TASK-019 | planner | Bình | PR TASK-019 |
| V15 | `V15__intercity_leg.sql` | TASK-035 | routing, trip | Bình | PR TASK-035 |
| V16 | `V16__generation_run.sql` | TASK-037 | planner | Bình | PR TASK-037 |
| V34 | `V34__notification.sql` | TASK-068 | notification | Bình | PR TASK-068 |
| V35 | `V35__notification_push.sql` | TASK-069 | notification | Bình | PR TASK-069 |
| V36 | `V36__media.sql` | TASK-070 | media | Bình | PR TASK-070 |
| V37 | `V37__assistant.sql` | TASK-073 | assistant | Bình | PR TASK-073 |
| V41 | `V41__destination_photo.sql` | TASK-174 | trip | Bình | giữ chỗ |
| V42 | `V42__community_avatar.sql` | TASK-176 | community, media | Bình | PR TASK-176 |
| V43 | `V43__destination_coordinates.sql` | TASK-169 | trip | Bình | trên `main` (PR #168) |
| V44 | `V44__itinerary_custom_place.sql` | TASK-170 | itinerary | Bình | trên `main` (PR #175) |
| V45 | `V45__place_external_photo.sql` | TASK-180 | place | Bình | PR TASK-180 |
| V46 | `V46__identity_deletion.sql` | TASK-184 | account | Bình | trên `main` (PR #179) |
| V47 | `V47__community_check_in.sql` | TASK-187, 188 | community | Bình | trên `main` (PR #186) |
| V48 | `V48__chat.sql` | TASK-193, 194 | chat | Bình | trên `main` (PR #187) |
| V49 | `V49__itinerary_activity_note_budget.sql` | TASK-189 | itinerary | Bình | trên `main` (PR #193) |
| V50 | `V50__itinerary_activity_backup.sql` | TASK-191 | itinerary | Bình | trên `main` (PR #193) |
| V51 | `V51__assistant_trip_draft.sql` | TASK-205 | assistant | Bình | trên `main` (PR #194) |
| V52, V53 | — | — | — | — | bỏ trống, không dùng: V54 lên trước |
| V54 | `V54__assistant_trip_conversation.sql` | TASK-206 | assistant | Bình | trên `main` (PR #196) |
| V55 | `V55__notification_messages_setting.sql` | TASK-203 | notification | Bình | trên `main` (PR #198) |
| V56 | `V56__notification_chat_message.sql` | TASK-204 | notification | Bình | trên `main` (PR #198) |
| V57 | `V57__trip_member.sql` | TASK-212 | trip, collab | Bình | giữ chỗ |
| V58 | `V58__chat_trip_group.sql` | TASK-214 | chat | Bình | giữ chỗ |
| V59 | `V59__tour.sql` | TASK-218 | tour | Bình | giữ chỗ |
| V60 | `V60__expense.sql` | TASK-219 | expense, trip | Bình | giữ chỗ |
| V61 | `V61__check_in_trip.sql` | TASK-220 | community, expense | Bình | giữ chỗ |

Trạng thái: `giữ chỗ` → `PR #n` → `trên main`.
