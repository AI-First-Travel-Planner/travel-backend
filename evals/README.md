# evals/

Bộ đánh giá AI của afp-backend (rule 07).

| Eval | Loại | Chạy | Nơi |
|---|---|---|---|
| EVAL-02 | Tất định — mọi phương án `valid` qua bộ kiểm không vi phạm; hoạt động không bắt đầu trước mốc buổi (TASK-039); thứ tự trong buổi theo quãng đường ngắn nhất (TASK-040); các phương án khác nhau từ 3 địa điểm khi lần gọi thêm làm được (TASK-041); khoảng trống từ 2 giờ được lấp khi có địa điểm dự phòng vừa (TASK-042); ba phương án đầy bằng nhau được chia thành ba nhịp đi, không ngày nào quá 4, 3, 2 nơi (TASK-138) | `./gradlew test --tests 'com.aitravelplanner.planner.application.PlanPipelineEvalTest'` (cũng chạy trong `./gradlew test`, CI) | `src/test/.../PlanPipelineEvalTest.java` |
| EVAL-03 | Tất định — ID ngoài danh sách ứng viên bị loại, có lý do | như trên | như trên |
| EVAL-04 | Tất định — chuyến Hà Nội 2 ngày trên `data/places/ha_noi.json`: 3 nơi ở, mỗi ngày 3 nơi ăn của Hà Nội, hai ngày không trùng quán (TASK-028); 6 điểm đến trên `data/places/*.json` (đủ toạ độ, giờ mở cửa), mỗi điểm đến 3 ngày: cà phê không ở hạng 1 khi còn quán ăn mở giờ ăn, tối đa 1 cà phê khi đủ quán ăn, quán đóng giờ ăn không đứng trên quán mở, quán chuỗi không đứng trên quán khác khi ngang nhau; quán ăn gần nhất đóng cửa giờ ăn thì không ở hạng 1 (TASK-043) | `./gradlew test --tests 'com.aitravelplanner.planner.domain.StayChoicesEvalTest'` (cũng chạy trong `./gradlew test`, CI) | `src/test/.../StayChoicesEvalTest.java` |
| EVAL-05 | Tất định — Trợ lý La Cà: nơi lạ bị bỏ khỏi gợi ý; đề xuất sửa lịch dùng nơi lạ, chồng giờ, ngoài giờ mở cửa hay chạm hoạt động cố định thành `unsupported` (TASK-073) | `./gradlew test --tests 'com.aitravelplanner.assistant.application.AssistantEvalTest'` (cũng chạy trong `./gradlew test`, CI) | `src/test/.../AssistantEvalTest.java` |
| EVAL-01 | Người chấm — bộ 20 chuyến mẫu FL-33 (FR-BE-45; chạy lại sau khi đổi prompt, lần gần nhất theo `plan-options.v13.md` ngày 28/12/2026): script tạo chuyến và phương án qua API như App, tự kiểm AC-BE-45.4 (có phương án; mỗi phương án một nhịp, `rank` theo nhịp, không ngày nào quá 4, 3, 2 điểm tham quan), xuất nội dung từng phương án cho người chấm | `EVAL_TOKEN=<ID token> node evals/eval-01/run.mjs --runs 3` (máy chủ mặc định staging; `EVAL_BASE_URL` để đổi; `--trips EV01-01,EV01-15` chạy thử) | `eval-01/trips.json` (bộ mẫu, chờ Sang chốt — AC-BE-45.7), `eval-01/runs/<mã lần chạy>/` (report.md, EV01-NN.md, phieu-cham.tsv, raw/) |
| EVAL-05 (Gemini thật) | Gọi Gemini thật — câu lệnh La Cà: giờ đề xuất theo luật giờ đi, không tự đoán giờ đến nơi (TASK-178). Chạy khi đổi câu lệnh hoặc mô hình của La Cà | `./gradlew evalAssistant` (cần biến môi trường `GEMINI_API_KEY`, không cần Docker); `-Pcases=LC-01,LC-10`, `-Prepeats=5`, `-PmaxCalls=60` | `fixtures/assistant/live-cases.json` (11 tình huống), `src/test/.../AssistantModelLiveEval.java` |
| EVAL-06 | Gọi Gemini thật — chấm đầu ra AI từng lần gọi, trước khi pipeline sửa hay bù (TASK-116). Chạy khi đổi prompt, schema hoặc mô hình | `./gradlew evalAi` (cần Docker và biến môi trường `GEMINI_API_KEY`); `-Pcases=EV06-01,EV06-21` chạy vài tình huống, `-Prepeats=2`, `-Pparallel=4`, `-PmaxCalls=100` (trần cứng số lần gọi AI) | `eval-06/cases.json` (30 tình huống), `eval-06/runs/<thời gian>-<version prompt>/` (report.md, summary.json, calls.jsonl, plans.jsonl, places.json), `src/test/.../PlannerModelLiveEval.java` |

## EVAL-05 phần Gemini thật

- Phần tất định không đọc câu lệnh, nên xanh không có nghĩa là câu lệnh tốt. Đổi câu lệnh La Cà thì chạy thêm phần này.
- Tốn tiền, dùng chung khoá với staging: kiểm số dư Gemini và hỏi Bình trước mỗi đợt. Một lượt đủ là 11 tình huống × 5 lần = 55 lần gọi. Trần cả đợt là 180, tính cả lần chạy lại; `-PmaxCalls` là trần của một lượt nên phải tự cộng các lượt.
- Ngưỡng ở TASK-178 §10, chỉ chặn khi chạy đủ 11 tình huống × 5 lần. Riêng "nhóm G không kém bản trước quá 1 lần" thì so hai báo cáo bằng mắt.
- Lỗi mạng (`io …`, `http 408`, `429`, `5xx`) chạy lại một lần, vẫn lỗi thì không tính vào số đo. Đầu ra không đọc được thì tính là trượt. `http 4xx` khác (sai khoá, hết tiền) thì dừng cả lượt.
- LC-08, LC-10 chấm bằng mẫu chữ, nên báo cáo in cả câu đạt để đọc lại bằng mắt. Ca dời giờ mà thời lượng bị đổi thì vẫn tính theo giờ bắt đầu như §10, và có ghi chú.
- Báo cáo chỉ in ra màn hình; chép kết quả vào đây và mô tả PR.

**Mốc câu lệnh v1** — 29/12/2026, `gemini-3.5-flash-lite`, 55 lần gọi, 195.170 token vào, 6.123 token ra, không lỗi mạng:

| Nhóm | Tình huống | v1 | Ngưỡng |
|---|---|---|---|
| N — xếp trước giờ đi | LC-01 5/5 · LC-02 5/5 · LC-03 5/5 | 15/15 | đạt |
| G — giữ giới hạn cũ | LC-04 0/5 · LC-05 0/5 · LC-06 5/5 · LC-07 5/5 | 10/20 | trượt |
| H — trả lời giờ đi | LC-08 5/5 | 5/5 | đạt |
| Q — giờ đã qua | LC-09 0/5 | 0/5 | trượt |
| T — giờ đến nơi | LC-10 0/5 · LC-11 5/5 | 5/10 | trượt |

- Cả đợt v1 là 59 lần gọi: 1 lần thử đường truyền, 55 lần đo, 3 lần xem nguyên nhân bên dưới.
- LC-04, LC-05, LC-09 đều bị máy chủ từ chối `no_valid_schedule`. Gọi lại mỗi tình huống 1 lần thì cả ba xếp nơi cần 120 phút vào 15:30–17:30 trong khi nơi đó đóng cửa 17:00: AI không trừ thời lượng ra khỏi giờ đóng cửa, không liên quan giờ đi.
- LC-10: AI không đoán giờ đến và có gợi ý, nhưng không hỏi lại giờ dự kiến tới.

**Câu lệnh v2, lượt 1, chưa đạt ngưỡng** — 29/12/2026, commit `c36dd8a`, cùng mô hình, 55 lần gọi, 209.145 token vào, 6.132 token ra, không lỗi mạng:

| Nhóm | Tình huống | v1 | v2 | Ngưỡng nhóm |
|---|---|---|---|---|
| N | LC-01 5/5 · LC-02 5/5 · LC-03 5/5 | 15/15 | 15/15 | đạt |
| G | LC-04 5/5 · LC-05 **3/5** · LC-06 5/5 · LC-07 5/5 | 10/20 | 18/20 | đạt, nhưng LC-05 dưới 4/5 |
| H | LC-08 5/5 | 5/5 | 5/5 | đạt |
| Q | LC-09 **1/5** | 0/5 | 1/5 | trượt |
| T | LC-10 **3/5** · LC-11 5/5 | 5/10 | 8/10 | đạt, nhưng LC-10 dưới 4/5 |

- Cả 6 lần trượt của LC-05, LC-09 vẫn là nơi cần 120 phút xếp 15:30–17:30, đóng cửa 17:00: AI cộng đúng thời lượng nhưng không so với giờ đóng cửa. 15:00–17:00 thì vừa.
- Hai lần trượt của LC-10: nói chưa tính được giờ đến nhưng quên hỏi lại.
- Bộ chấm sửa sau khi đo v1. Báo cáo v1 chỉ lưu câu trượt: 5 câu LC-10 vẫn trượt theo cách chấm mới; câu đạt của LC-08 không lưu nên không chấm lại được. Các tình huống khác chấm như cũ.

**Câu lệnh v2, lượt 2, ĐẠT mọi ngưỡng** — 29/12/2026, commit `ad7d486`, cùng mô hình, 55 lần gọi, 209.970 token vào, 6.175 token ra, không lỗi mạng. Khác lượt 1: máy chủ lùi giờ nơi thêm mới cho kịp giờ đóng cửa (§6.4), câu lệnh bắt buộc hỏi "Bạn dự kiến mấy giờ tới?". Không đổi bộ chấm và ngưỡng.

| Nhóm | Tình huống | v1 | v2 lượt 1 | v2 lượt 2 |
|---|---|---|---|---|
| N | LC-01, 02, 03 đều 5/5 | 15/15 | 15/15 | 15/15 |
| G | LC-04 5/5 · LC-05 5/5 · LC-06 4/5 · LC-07 5/5 | 10/20 | 18/20 | 19/20 |
| H | LC-08 5/5 | 5/5 | 5/5 | 5/5 |
| Q | LC-09 5/5 | 0/5 | 1/5 | 5/5 |
| T | LC-10 5/5 · LC-11 5/5 | 5/10 | 8/10 | 10/10 |

- Máy chủ phải lùi giờ 6 lần: cả 5 lần LC-09 (15:30 → 15:00) và 1 lần LC-04 (15:15 → 15:00). Riêng AI thì LC-09 vẫn xếp quá giờ đóng cửa cả 5 lần.
- LC-06 trượt 1 lần: "bắt đầu sớm hơn" mà AI dời sớm 120 phút thay vì 60. Đề xuất vẫn hợp lệ.
- Đã đọc lại 5 câu LC-10: câu nào cũng hỏi lại giờ tới, không đoán giờ đến.
- Cả đợt đã gọi 169 trên trần 180.

## EVAL-05, phần hỏi chung

`./gradlew evalAssistantChat` (BUG-015): 7 tình huống LH-01 → LH-07 của cuộc không gắn chuyến và 10 cuộc trò chuyện TL-01 → TL-10 (TASK-205), mỗi ca 5 lần, khoảng 150 lần gọi Gemini, chưa tới một phút, cần `GEMINI_API_KEY`. Đạt khi mỗi ca ít nhất 4/5. Đổi câu lệnh `assistant-chat` thì chạy lệnh này; đổi `assistant` thì chạy `evalAssistant`. Kết quả v2, v3 của câu lệnh cũ: `docs/progress/bugs/BUG-015.md`.

**`assistant-chat.v1` (TASK-205), 31/12/2026, `gemini-3.5-flash-lite`:** hai lượt liên tiếp trên bản cuối đều 85/85. Bốn lượt chỉnh câu lệnh trước đó trượt ở LH-07 (0/5, không hỏi lại giờ tới) và LH-03 (3/5, rồi 0/5: người dùng chỉ nói "10h sáng" mà hỏi giờ tới); một lượt giữa chừng đạt hết. LH-02, LH-05, LH-06 đổi điều kiện từ "chỉ sang màn Lên lịch với AI" sang "gom được Vũng Tàu 3 ngày", vì hành vi mong muốn đổi theo CR-024.

## EVAL-06

- Không chạy trong `./gradlew test`, `./gradlew build`, CI: tốn tiền và dùng chung khoá với staging. Kiểm số dư Gemini trước khi chạy.
- Chặn ở lịch cuối cùng, bù danh mục tắt, khi chạy đủ 30 tình huống (TASK-139 §10): đủ ba nhịp ≥ 90%, cặp dùng lại quá nửa ≤ 25%, phương án có địa điểm lặp ≤ 5%, không ngày nào vượt trần; thiếu quá 3 lượt thì chưa kết luận.
- Chặn ở hai chỉ số của câu trả lời thô, không tính lỗi mạng: `well_formed` ≥ 98% (đọc được, đủ 3 phương án, đủ ngày) và `ids_valid` tối đa 1 lần gọi trượt trong một lượt (TASK-117). Các chỉ số khác để so sánh, vì pipeline đã sửa được các lỗi đó. Cách tính từng chỉ số: TASK-116 §6.
- Từ TASK-117, `extra_ok` trượt cả khi địa điểm dự phòng có mã không nằm trong ứng viên, vì pipeline bỏ địa điểm đó. Số `extra_ok` của các lượt trước (kể cả mốc v9 bên dưới) theo cách tính cũ, không so thẳng với lượt mới.
- So hai lượt: `node evals/eval-06/compare.mjs <lượt cũ> <lượt mới>`. Gemini không tất định, lệch ít giữa hai lượt chưa nói lên điều gì.
- Từ TASK-139 có `pace_ok` (đúng số địa điểm theo ba nhịp đi) và `options_differ` tính theo "không cặp nào dùng lại quá nửa địa điểm". Số `options_differ` của các bảng v9, v11 bên dưới theo cách cũ (khác nhau ít nhất 3 địa điểm), không so thẳng với lượt mới.
- `-PmaxCalls=N`: lượt nào có thể làm vượt N lần gọi thì không chạy và không tính vào số đo.
- Từ TASK-144, lịch cuối cùng có thêm hai chỉ số chỉ theo dõi, không chặn: `interest_match` (nơi khớp ít nhất một sở thích, không tính nơi giữ lại) và `days_end_by_15` (ngày có hoạt động mà hoạt động cuối xong lúc 15:00 hoặc sớm hơn). Bốn chỉ số cũ của các lượt trước TASK-144 tính với code chưa thay địa điểm trùng; muốn so thì chấm lại bằng `-Preplay`.
- Từ TASK-139, mỗi lượt còn chấm **lịch cuối cùng** sau pipeline, bù danh mục tắt và bật, trên cùng đầu ra AI: đủ ba nhịp, cặp dùng lại quá nửa, phương án có địa điểm lặp, ngày vượt trần của nhịp.
- `./gradlew evalAi -Preplay=<lượt>[,<lượt>]`: chấm lại lịch cuối cùng của lượt đã lưu, **không gọi AI**, không cần khoá. Lượt phải có `places.json` (từ TASK-139 tự ghi).
- Lượt gặp lỗi mạng (`io …`, `http 408`, `429`, `5xx`) được chạy lại một lần; vẫn lỗi thì không chấm lịch cuối cùng.
- Gặp nhiều `http 429` thì giảm `-Pparallel` rồi chạy lại.

**Mốc prompt v9** — lượt `20261227-010428-v9`, commit `23becf8`, `gemini-3.5-flash-lite`, 30 tình huống × 2 lần, 94 lần gọi, 140 giây:

| Chỉ số | Mọi lần gọi | Lần gọi một | Lần gọi hai |
|---|---|---|---|
| `well_formed` | 92/94 (97,9%) | 58/60 | 34/34 |
| `ids_valid` | 43/94 (45,7%) | 26/60 | 17/34 |
| `right_place` | 87/92 (94,6%) | 54/58 | 33/34 |
| `no_retained` | 4/6 (66,7%) | 2/4 | 2/2 |
| `no_repeat` | 66/92 (71,7%) | 41/58 | 25/34 |
| `no_empty_day` | 91/92 (98,9%) | 58/58 | 33/34 |
| `extra_ok` | 52/92 (56,5%) | 31/58 | 21/34 |
| `options_differ` | 36/92 (39,1%) | 24/58 | 12/34 |
| Độ trễ p50 / p95 | 5,2 / 11,1 giây | 5,1 / 11,1 giây | 5,3 / 11,6 giây |
| Token vào / ra | 2.792.625 / 287.816 | 1.789.318 / 179.423 | 1.003.307 / 108.393 |

Mốc này **không đạt** ngưỡng `well_formed` 98%: cả 2 lần gọi của `EV06-23` (chuyến 14 ngày) bị Gemini từ chối `http 400 INVALID_ARGUMENT`; 92 lần gọi còn lại đều đạt.

**Prompt v11 so với v9 (TASK-117, mã địa điểm ngắn)** — gộp hai lượt đủ 30 tình huống × 2 lần của mỗi bản, ngày 27/12/2026. v9: `20261227-010428-v9` (`23becf8`), `20261227-015547-v9` (`7e08d23`, đã sửa BUG-013). v11: `20261227-152225-v11`, `20261227-152410-v11` (`0f31cf1`).

| Chỉ số | v9 | v11 | Chênh (điểm) | Điều kiện TASK-117 §10 |
|---|---|---|---|---|
| `well_formed` | 185/187 (98,9%) | 189/189 (100%) | +1,1 | đạt |
| `ids_valid` | 101/187 (54,0%) | 189/189 (100%) | +46,0 | đạt |
| `right_place` | 175/185 (94,6%) | 189/189 (100%) | +5,4 | đạt |
| `no_retained` | 11/13 (84,6%) | 12/13 (92,3%) | +7,7 | không đặt |
| `no_repeat` | 141/185 (76,2%) | 148/189 (78,3%) | +2,1 | đạt |
| `no_empty_day` | 183/185 (98,9%) | 189/189 (100%) | +1,1 | đạt |
| `extra_ok`, cách tính cũ (TASK-116 §6) | 100/185 (54,1%) | 81/189 (42,9%) | −11,2 | **không đạt** (kém quá 5 điểm) |
| `extra_ok`, cách tính mới | 75/185 (40,5%) | 81/189 (42,9%) | +2,3 | đạt |
| `options_differ` | 73/185 (39,5%) | 77/189 (40,7%) | +1,3 | đạt |
| Độ trễ p95 | 11,4 giây | 4,1 giây | | đạt |
| Token vào / ra mỗi lần gọi | 29.681 / 3.184 | 21.756 / 785 | | đạt |

- Cách tính `extra_ok` được sửa sau khi đã có kết quả đo. Cách cũ không trừ địa điểm dự phòng sai mã, nên v9 (nhiều mã sai) được tính cao hơn số địa điểm pipeline dùng được. Số theo cách mới tính lại từ `calls.jsonl` của cùng bốn lượt trên.
- v10 (chỉ đổi sang mã ngắn) không đạt: `extra_ok` 36,8%, `no_repeat` 67,6% sau hai lượt, vì ở lần gọi hai AI chép lại nhiều địa điểm trong `previousOptions`. v11 thêm câu dặn tránh việc đó.

**Prompt v12 so với v11 (TASK-139, ba nhịp đi)** — ngày 28/12/2026, lượt `20261228-031630-v12`. Đặt trần 88 lần gọi nên chỉ chạy được 50 trong 60 lượt (lần lặp 2 thiếu `EV06-21` → `EV06-30`). v11 là hai lượt ngày 27/12 ở bảng trên, **chấm lại bằng bộ chỉ số mới** từ `calls.jsonl`, không gọi lại AI.

| Chỉ số | v11 | v12 | Chênh (điểm) | Điều kiện TASK-139 §10 |
|---|---|---|---|---|
| `well_formed` | 189/189 (100%) | 85/87 (97,7%) | −2,3 | **không đạt**; cả 2 lần trượt là lỗi mạng `ConnectException` |
| `ids_valid`, số lần trượt | 0 | 2 | | **không đạt**; cùng 2 lỗi mạng trên |
| `pace_ok`, lần gọi một | 0/116 (0%) | 11/49 (22,4%) | +22,4 | **không đạt** (cần từ 80%) |
| `options_differ` | 19/175 (10,9%) | 39/83 (47,0%) | +36,1 | đạt |
| `right_place` | 189/189 (100%) | 84/85 (98,8%) | −1,2 | đạt |
| `no_retained` | 12/13 (92,3%) | 3/4 (75,0%) | −17,3 | **không đạt**, chỉ có 4 lần gọi được tính |
| `no_repeat` | 148/189 (78,3%) | 52/85 (61,2%) | −17,1 | **không đạt** |
| `no_empty_day` | 189/189 (100%) | 85/85 (100%) | 0 | đạt |
| `extra_ok` | 81/189 (42,9%) | 31/85 (36,5%) | −6,4 | **không đạt** (kém quá 5 điểm) |
| Độ trễ p95 | 4,1 giây | 3,6 giây | −13,6% | đạt |

- v12 **chưa đạt điều kiện merge**. Theo §10 phải chạy thêm lượt cho các chỉ số kém quá 5 điểm; chưa chạy vì hết hạn mức 100 lần gọi.
- Số địa điểm trung bình mỗi ngày của phương án 1, 2, 3 ở lần gọi một: v11 là 3,86 / 3,86 / 3,85; v12 là 3,61 / 3,28 / 2,37.
- Nguyên nhân chính của `pace_ok`: mô hình đọc `targetPlaces` `[4, 3, 2]` thành số của ngày 1, 2, 3 thay vì của phương án 1, 2, 3 (nhiều lượt 3 ngày trả `[4,3,2] [3,3,2] [2,2,2]`), và phương án 2 chép số địa điểm của phương án 1.

**Lượt thử prompt v13** (`targetPlaces` ghi theo tên phương án) — ngày 28/12/2026, lượt `20261228-041830-v13`, 10 tình huống × 1 lần, 17 lần gọi. Ở lần gọi một: `pace_ok` 3/10 (v12 trên cùng tình huống 2/20), `no_repeat` 8/10 (7/20), `extra_ok` 4/10 (5/20), `options_differ` 3/10 (9/20). Tiêu chí chốt trước là `pace_ok` từ 60% mới đo đủ, nên **dừng, chưa đo đủ 60 lượt**. Lỗi còn lại chủ yếu là phương án 2 chép số địa điểm của phương án 1.

**Đo đủ prompt v13 (TASK-139)** — ngày 28/12/2026, lượt `20261228-052243-v13`, commit `644ab02`, 30 tình huống × 2 lần, 98 lần gọi, không lỗi mạng. v11 là hai lượt ngày 27/12 chấm lại qua cùng pipeline. **Không đạt điều kiện merge.**

| Lịch cuối cùng, bù danh mục tắt | Ngưỡng | v11 | v13, đủ 60 lượt | |
|---|---|---|---|---|
| Đủ ba nhịp, trên lượt đủ dữ liệu | ≥ 90% | 101/116 (87,1%) | 52/58 (89,7%) | không đạt, thiếu 1 lượt |
| Cặp dùng lại quá nửa | ≤ 25% | 198/305 (64,9%) | 46/160 (28,8%) | **không đạt** |
| Phương án có địa điểm lặp | ≤ 5% | 23/338 (6,8%) | 10/173 (5,8%) | **không đạt** |
| Ngày vượt trần của nhịp | 0 | 0/1214 | 0/637 | đạt |

| Câu trả lời thô | Yêu cầu | v11 | v13 | |
|---|---|---|---|---|
| `well_formed`, `ids_valid` | ≥ 98%; tối đa 1 lần trượt | 189/189 | 98/98 | đạt |
| `right_place` | Không kém v11 quá 5 điểm | 189/189 (100%) | 92/98 (93,9%) | **không đạt** (−6,1) |
| `no_empty_day` | Không kém v11 quá 5 điểm | 100% | 98/98 (100%) | đạt |
| Độ trễ p95 một lần gọi | Không cao hơn v11 quá 10% | 4,1 giây | 4,1 giây | đạt |
| `pace_ok`, lần gọi một | chỉ ghi | 0/116 | 26/58 (44,8%) | |
| `no_repeat` · `extra_ok` · `options_differ` | chỉ ghi | 78,3% · 42,9% · 10,9% | 79,6% · 40,8% · 43,6% | |
| Lượt gọi AI lần hai | chỉ ghi | 104/120 (86,7%) | 38/60 (63,3%) | |

Khi **bật** bù danh mục: đủ ba nhịp 56/58 (96,6%, đạt), cặp dùng lại quá nửa 43/164 (26,2%, cần ≤ 25%), phương án lặp 5/177 (2,8%, cần ≤ 2%), vượt trần 0. Cũng chưa đạt.

**Chấm lại v13 với code thay địa điểm trùng (TASK-144)** — ngày 28/12/2026, cùng đầu ra AI đã lưu, không gọi AI. Bù danh mục tắt: đủ ba nhịp 55/58 (94,8%), cặp dùng lại quá nửa 5/162 (3,1%), phương án lặp 4/176 (2,3%), vượt trần 0: **đạt bốn ngưỡng lịch cuối cùng**. Gọi AI lần hai 11/60 lượt. `right_place` trên các lần gọi còn lại là 67/71 (94,4%), kém v11 5,6 điểm, **còn trượt** khi vẫn gọi AI lần hai.

**Bỏ lần gọi AI thứ hai vì thiếu nhịp (TASK-144 Q3 (a), Sang duyệt, Bình báo lại 28/12/2026)** — chấm lại cùng đầu ra, chỉ dùng câu trả lời đầu. **Đạt mọi điều kiện merge đã đo:**

| Bù danh mục tắt | Ngưỡng | v13 |
|---|---|---|
| Đủ ba nhịp | ≥ 90% | 54/58 (93,1%) |
| Cặp dùng lại quá nửa | ≤ 25% | 5/160 (3,1%) |
| Phương án có địa điểm lặp | ≤ 5% | 4/175 (2,3%) |
| Ngày vượt trần của nhịp | 0 | 0/651 |
| `right_place`, lần gọi đầu | Không kém v11 (120/120) quá 5 điểm | 59/60 (98,3%) |
| `well_formed`, `ids_valid`, lần gọi đầu | ≥ 98%; tối đa 1 lần trượt | 60/60 |
| `no_empty_day`, lần gọi đầu | Không kém v11 (120/120) quá 5 điểm | 60/60 |
| Lượt gọi AI lần hai | chỉ ghi | 0/60 |

Pipeline vẫn gọi lại một lần khi lỗi mạng, sai schema, hoặc đầu ra không xếp được phương án nào; 60 lượt này không có lượt nào như vậy.

## fixtures/

Đầu ra AI cố định theo schema `PlannerResponse` (`TASK-011` §5.2), dùng thay lời gọi AI trong eval.

- `planner/eval-foreign-id.json` — chuyến 2 ngày Đà Nẵng (địa điểm mock TASK-008), có ID lạ và cờ hợp lệ AI tự báo.
- `planner/eval-regenerate.json` — chuyến tạo lại 2 ngày Đà Nẵng, giữ lại `…0e0201` ngày 1 09:00–09:45; đầu ra làm đúng prompt v5 (không chọn lại địa điểm giữ lại, 3 phương án khác nhau). TASK-024.
- `planner/eval-slots.json` — chuyến 2 ngày Đà Nẵng, có địa điểm ở cả ba buổi; mọi phương án hợp lệ, hoạt động buổi chiều bắt đầu từ 12:00, buổi tối từ 17:00 (mốc buổi là cận dưới, AC-BE-23.8). Case `evalSlots_…` trong `PlanPipelineEvalTest`. TASK-039.
- `planner/eval-order.json` — chuyến 1 ngày Đà Nẵng, 4 điểm buổi sáng theo thứ tự vòng vèo; phương án hợp lệ, đi theo thứ tự ngắn nhất (giữ điểm đầu AI chọn), tổng quãng đường đường chim bay nhỏ hơn thứ tự AI (AC-BE-23.9). Case `evalOrder_…` trong `PlanPipelineEvalTest`. TASK-040.
- `planner/eval-diversity.json` — chuyến 1 ngày Đà Nẵng, hai đầu ra AI (`calls`): lần 1 ba phương án cùng bộ địa điểm; pipeline gọi AI một lần, code thay nơi trùng, không cặp nào dùng lại quá nửa, 100% qua bộ kiểm (AC-BE-22.8, 23.15). Lần 2 không được dùng (TASK-144). Case `evalDiversity_…` trong `PlanPipelineEvalTest`. TASK-041.
- `planner/eval-gaps.json` — chuyến 2 ngày Đà Nẵng, Hội An, mỗi ngày trống 180 phút trước 12:00 và có `extra` vừa giờ; kết quả không còn khoảng trống từ 120 phút, 100% qua bộ kiểm (AC-BE-23.10). Case `evalGaps_…` trong `PlanPipelineEvalTest`. TASK-042.
- `planner/eval-day-end.json` — chuyến 2 ngày Đà Nẵng, Hội An, mỗi ngày hết lịch lúc 13:30 và có `extra` vừa giờ; kết quả không ngày nào hết lịch trước 15:00, 100% qua bộ kiểm (AC-BE-23.11). Case `evalDayEnd_…` trong `PlanPipelineEvalTest`. TASK-104.
- `planner/eval-repeat.json` — chuyến 3 ngày Đà Nẵng, AI chọn cùng một địa điểm cho cả 3 ngày; kết quả không địa điểm nào lặp, ngày nào cũng có hoạt động, 100% qua bộ kiểm. Case `evalRepeat_…` trong `PlanPipelineEvalTest`. BUG-012.
- `planner/eval-catalog.json` — chuyến 2 ngày Đà Nẵng, Hội An, địa điểm dự phòng AI đều trùng địa điểm đã chọn; kết quả mỗi ngày được bù 2 địa điểm chưa dùng trong danh mục, không ngày nào hết lịch trước 15:00, 100% qua bộ kiểm (AC-BE-23.12). Case `evalCatalog_…` trong `PlanPipelineEvalTest`. TASK-105.
- `planner/eval-pace.json` — chuyến 3 ngày Đà Nẵng, ba phương án đều 4 nơi mỗi ngày; kết quả ba phương án mang ba nhịp `packed`, `balanced`, `relaxed`, không ngày nào quá 4, 3, 2 nơi, 100% qua bộ kiểm. 30 nơi `…0e0211` → `…0e0240` do test tự khai, không thuộc dữ liệu mẫu. Case `evalPace_…` trong `PlanPipelineEvalTest`. TASK-138.
- `planner/eval-pace-order.json` — chuyến 2 ngày Đà Nẵng, AI trả phương án thưa trước, dày sau, phương án dày vượt ngân sách (10.000.000 đ); kết quả `rank` 1, 2, 3 là `packed`, `balanced`, `relaxed`, 100% qua bộ kiểm (AC-BE-32.10, 32.11). 18 nơi có giá vé `…0e0211` → `…0e0228` do test tự khai. Case `evalPaceOrder_…` trong `PlanPipelineEvalTest`. TASK-140.
- `planner/eval-own-place.json` — chuyến tạo lại 2 ngày Đà Nẵng, giữ một nơi người dùng tự thêm ở ngày 2 18:00–19:30, hai đầu ra AI (`calls`): lần 1 để trống ngày 1 nên pipeline gọi lần hai; lần 2 trả nhãn "Nơi tự thêm" như một mã địa điểm. Không yêu cầu nào gửi AI có tên, địa chỉ, toạ độ, id của nơi đó; nhãn bị loại như ID lạ; phương án vẫn có nơi đó, 100% qua bộ kiểm (AC-AI-02.8). Hai case `evalOwnPlace_…` trong `PlanPipelineEvalTest`. TASK-179.
- `assistant/cases.json` — đầu ra AI cố định của Trợ lý La Cà cho một chuyến 2 ngày Đà Nẵng, mỗi case ghi kết quả mong đợi. TASK-073.

Thêm fixture: một file một kịch bản, ghi mục đích ở `_comment`, dùng ID của `MockPlaceSource` (`01900000-0000-7000-8000-0000000e{DD}{SS}`).

**EVAL-01 sau khi nạp cả bộ địa điểm** — ngày 29/12/2026, staging commit `6b07bdf` (chưa có TASK-159, TASK-160), prompt v13, đủ 20 chuyến. Lượt `20261229-0131-lan1` (EV01-01 → 14), `20261229-0135-lan1` (EV01-15 → 20), riêng EV01-17 lấy lượt chạy lại `20261229-0149-lan1` vì lượt trước thiếu 24/30 tuyến do Vietmap trả `ERROR_UNKNOWN`. Mốc so là 20 chuyến ngày 28/12/2026, trước khi nạp. **AC-BE-45.4: đạt**, 20/20 đủ ba nhịp.

| Chỉ số | Trước khi nạp | Sau khi nạp |
|---|---|---|
| Hoạt động khớp sở thích | 286/558 | 431/556 |
| Phương án vượt ngân sách | 26/60 | 8/60 |
| Cặp phương án dùng chung quá nửa địa điểm | 2/60 | 4/60 |
| Ngày hết trước 15:00 | 105/198 | 117/198 |
| Ngày hết trước 17:00 | 138/198 | 151/198 |
| Ngày có khoảng trống từ 2 giờ | 99/198 | 104/198 |
| Chặng xe thiếu tuyến | 0 | 0 |
