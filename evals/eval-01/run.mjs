// EVAL-01 (FR-BE-45): chạy bộ 20 chuyến mẫu qua API như App, tự kiểm AC-BE-45.4, xuất nội dung phương án cho người chấm.
// Chỉ dùng thư viện chuẩn Node (>= 18). Không ghi token ra file.
//
// Biến môi trường:
//   EVAL_BASE_URL              mặc định staging Railway
//   EVAL_TOKEN                 ID token Firebase, hoặc
//   EVAL_REFRESH_TOKEN + EVAL_FIREBASE_API_KEY   để tự làm mới token (lần chạy dài hơn 1 giờ)
// Tham số: --runs N (mặc định 1) · --trips EV01-01,EV01-05 (chạy thử vài chuyến) · --delete (xoá chuyến đi sau khi lấy kết quả)
//          --timeout giây chờ mỗi job (mặc định 180)
import { execSync } from 'node:child_process';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..', '..');
const args = process.argv.slice(2);
const arg = (name, def) => { const i = args.indexOf(name); return i < 0 ? def : args[i + 1]; };
const flag = (name) => args.includes(name);

const BASE = (process.env.EVAL_BASE_URL || 'https://travel-backend-staging-50a365ac.up.railway.app').replace(/\/$/, '');
const API = `${BASE}/api/app/v1`;
const RUNS = Number(arg('--runs', '1'));
const ONLY = arg('--trips', null)?.split(',');
const TIMEOUT_S = Number(arg('--timeout', '180'));
const DEST = { ha_noi: 1, da_nang: 2, hoi_an: 3, da_lat: 4, tp_hcm: 5, vung_tau: 6 };
const destId = (code) => `01900000-0000-7000-8000-00000000000${DEST[code]}`;
const destName = { ha_noi: 'Hà Nội', da_nang: 'Đà Nẵng', hoi_an: 'Hội An', da_lat: 'Đà Lạt', tp_hcm: 'TP.HCM', vung_tau: 'Vũng Tàu' };

// ---------- token ----------
let token = process.env.EVAL_TOKEN || null;
let tokenAt = token ? Date.now() : 0;
async function bearer() {
  const refresh = process.env.EVAL_REFRESH_TOKEN, key = process.env.EVAL_FIREBASE_API_KEY;
  if (refresh && key && (!token || Date.now() - tokenAt > 45 * 60 * 1000)) {
    const r = await fetch(`https://securetoken.googleapis.com/v1/token?key=${key}`, {
      method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ grant_type: 'refresh_token', refresh_token: refresh }),
    });
    if (!r.ok) throw new Error(`Làm mới token thất bại: HTTP ${r.status}`);
    token = (await r.json()).id_token; tokenAt = Date.now();
  }
  if (!token) throw new Error('Thiếu EVAL_TOKEN (hoặc EVAL_REFRESH_TOKEN + EVAL_FIREBASE_API_KEY)');
  return token;
}

async function api(method, path, body) {
  const headers = { Authorization: `Bearer ${await bearer()}`, 'Idempotency-Key': crypto.randomUUID() };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const r = await fetch(`${API}${path}`, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await r.text();
  let json; try { json = text ? JSON.parse(text) : {}; } catch { json = { success: false, error: { code: `HTTP_${r.status}` } }; }
  return { status: r.status, ...json };
}
const sleep = (ms) => new Promise((res) => setTimeout(res, ms));

// ---------- ngày giờ ----------
function todayVn() {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Ho_Chi_Minh' }).format(new Date()); // YYYY-MM-DD
}
function addDays(iso, n) {
  const d = new Date(`${iso}T00:00:00Z`); d.setUTCDate(d.getUTCDate() + n); return d.toISOString().slice(0, 10);
}
const isoDow = (iso) => ((new Date(`${iso}T00:00:00Z`).getUTCDay() + 6) % 7) + 1; // 1 = thứ Hai
const dowName = ['', 'Thứ Hai', 'Thứ Ba', 'Thứ Tư', 'Thứ Năm', 'Thứ Sáu', 'Thứ Bảy', 'Chủ nhật'];

// ---------- siêu dữ liệu lần chạy (AC-BE-45.6) ----------
function metadata() {
  const sh = (c) => { try { return execSync(c, { cwd: repo, encoding: 'utf8' }).trim(); } catch { return null; } };
  const model = readFileSync(join(repo, 'src/main/resources/application.yaml'), 'utf8').match(/model:\s*(\S+)/)?.[1] ?? null;
  const prompt = readFileSync(join(repo, 'src/main/java/com/aitravelplanner/integrations/ai/GeminiPlannerModel.java'), 'utf8')
    .match(/PROMPT\s*=\s*"([^"]+)"/)?.[1] ?? null;
  return {
    baseUrl: BASE,
    commitSha: sh('git rev-parse origin/main'),
    commitNote: 'origin/main lúc chạy; staging deploy từ main (docs/deploy/staging-railway.md). Đối chiếu bản đang chạy trên Railway nếu nghi lệch.',
    localHead: sh('git rev-parse HEAD'),
    promptVersion: prompt,
    model,
    tripSetVersion: tripSet.version,
  };
}

// ---------- kiểm tự động (AC-BE-45.4) ----------
// BRULE-ATP-17 (PlanRanker): không vượt trước vượt · không vượt ⇒ tổng đã biết cao trước · vượt ⇒ vượt ít trước
// · bằng nhau ⇒ ít khoản "chưa gồm" trước. Thứ tự sinh không lộ ra API nên hoà thì coi là đạt.
const rankKey = (c) => [c.isOverBudget ? 1 : 0, c.isOverBudget ? c.overBudgetVnd : -c.totalVnd, c.notIncluded.length];
const cmp = (a, b) => { for (let i = 0; i < a.length; i++) if (a[i] !== b[i]) return a[i] - b[i]; return 0; };
function checkRank1(options) {
  const valid = options.filter((o) => o.kind === 'valid');
  if (valid.length <= 1) return { ok: true, note: valid.length ? 'một phương án' : 'không có phương án valid' };
  const first = valid.find((o) => o.rank === 1);
  if (!first) return { ok: false, note: 'không có phương án rank 1' };
  const better = valid.filter((o) => o !== first && cmp(rankKey(o.costEstimate), rankKey(first.costEstimate)) < 0);
  return better.length
    ? { ok: false, note: `rank ${better.map((o) => o.rank).join(',')} đứng trước được theo BRULE-ATP-17` }
    : { ok: true, note: '' };
}

// ---------- nội dung cho người chấm ----------
const vnd = (v) => (v == null ? 'chưa biết' : `${Number(v).toLocaleString('vi-VN')} đ`);
function hoursOf(place, date) {
  const oh = place.openingHours;
  if (!oh || oh.status !== 'known' || !oh.weekly) return 'giờ mở cửa: chưa biết';
  if (oh.closedDates?.includes(date)) return 'giờ mở cửa: ĐÓNG ngày này (closedDates)';
  const d = oh.weekly.find((w) => w.dayOfWeek === isoDow(date));
  if (!d) return 'giờ mở cửa: không có dòng cho thứ này';
  if (d.isClosed) return `giờ mở cửa: ĐÓNG ${dowName[isoDow(date)]}`;
  return `giờ mở cửa ${dowName[isoDow(date)]}: ${d.periods.map((p) => `${p.open}–${p.close}`).join(', ')}`;
}
function placeLine(place, interests) {
  const tags = place.interestTags ?? [];
  const match = interests ? tags.filter((t) => interests.includes(t)) : [];
  const tagText = tags.length ? tags.map((t) => (match.includes(t) ? `**${t}**` : t)).join(', ') : '(không nhãn)';
  const rating = place.rating == null ? 'chưa có điểm' : `${place.rating}★ (${place.ratingCount ?? '?'} lượt)`;
  return `${place.name} · ${place.type} · sở thích: ${tagText} · ${rating}`;
}
function renderTrip(trip, input, result) {
  const L = [];
  L.push(`# ${trip.id} — ${trip.destinations.map((d) => destName[d]).join(' → ')}`, '');
  L.push(`Tình huống: ${trip.scenario}`, '');
  L.push(`- Ngày: ${input.startDate} → ${input.endDate} · giờ đi ${input.departureTime ?? 'trống'} · giờ về ${input.returnTime ?? 'trống'}`);
  L.push(`- Số khách: ${input.travelerCount ?? 'trống (tạm tính 1)'} · ngân sách ${vnd(input.budgetVnd)}`);
  L.push(`- Sở thích: ${input.interests?.join(', ') ?? 'KHÔNG CÓ — chấm "gợi ý phù hợp" theo độ phổ biến (BRULE-ATP-29)'}`);
  L.push(`- Nội thành: ${input.preferredTransport ?? 'trống'} · liên tỉnh: ${input.intercityTransport ?? 'trống'}`);
  L.push(`- Job: ${result.jobId ?? '—'} · ${result.status} ${result.failureCode ?? ''} · ${result.seconds ?? '?'} giây`, '');
  L.push('Sở thích khớp với chuyến được **in đậm**. Kiểm giờ: so giờ hoạt động với giờ mở cửa của đúng thứ trong tuần.', '');
  for (const o of result.options) {
    const c = o.costEstimate;
    L.push(`## Hạng ${o.rank} · ${o.kind === 'valid' ? 'phương án' : 'PHƯƠNG ÁN THAY THẾ'} · ID \`${o.id}\``, '');
    L.push(`- Số ngày lịch: ${o.days.length} (chuyến cần ${o.calendarDays})`);
    L.push(`- Chi phí đã biết ${vnd(c.totalVnd)} / ngân sách ${vnd(c.budgetVnd)}${c.isOverBudget ? ` · VƯỢT ${vnd(c.overBudgetVnd)}` : ''}${c.notIncluded.length ? ` · chưa gồm: ${c.notIncluded.join(', ')}` : ''}`);
    if (o.violations?.length) L.push(`- Vi phạm ghi nhận: ${o.violations.map((v) => v.type ?? v.code ?? JSON.stringify(v)).join(', ')}`);
    for (const d of o.days) {
      L.push('', `### Ngày ${d.dayIndex} · ${d.date} (${dowName[isoDow(d.date)]})${d.isIntercityTravelDay ? ' · ngày di chuyển liên tỉnh' : ''}`, '');
      for (const leg of d.legs.filter((l) => l.scope === 'intercity')) {
        L.push(`- Chặng liên tỉnh: ${leg.transportMode ?? 'chưa xác định'} · ${leg.duration?.minutes != null ? leg.duration.minutes + ' phút' : 'chưa có thời lượng'} · nguồn ${leg.source?.name ?? '—'}`);
      }
      if (!d.activities.length) L.push('- (không có hoạt động)');
      for (const a of d.activities) {
        const warn = a.warnings?.length ? ` · cảnh báo: ${a.warnings.map((w) => w.type ?? w.code ?? JSON.stringify(w)).join(', ')}` : '';
        L.push(`- ${a.startTime}–${a.endTime} ${placeLine(a.place, input.interests)} · ${hoursOf(a.place, d.date)}${warn}`);
      }
      if (d.diningOptions?.length) {
        L.push(`- Gợi ý ăn uống: ${d.diningOptions.map((x) => placeLine(x.place ?? x, input.interests)).join(' | ')}`);
      }
    }
    for (const l of o.lodgingOptions ?? []) {
      L.push('', `Gợi ý lưu trú: ${(l.choices ?? []).map((x) => placeLine(x.place ?? x, input.interests)).join(' | ')}`);
    }
    if (o.unscheduledSuggestions?.length) {
      L.push('', `Gợi ý chưa xếp giờ: ${o.unscheduledSuggestions.map((x) => (x.place ?? x).name).join(', ')}`);
    }
    L.push('');
  }
  if (!result.options.length) L.push('**Không có phương án.**');
  return L.join('\n') + '\n';
}

// ---------- chạy ----------
const tripSet = JSON.parse(readFileSync(join(here, 'trips.json'), 'utf8'));
const trips = tripSet.trips.filter((t) => !ONLY || ONLY.includes(t.id));

async function setupAccount() {
  const legal = await api('GET', '/account/legal');
  await api('POST', '/account/me', { consent: { accepted: true, termsVersion: legal.data?.termsVersion } }); // đã có ⇒ bỏ qua lỗi
  const p = await api('PUT', '/account/me/travel-profile', {}); // hồ sơ trống: chuyến không sở thích giữ không sở thích
  if (!p.success) throw new Error(`Không đặt được hồ sơ trống: ${p.error?.code}`);
}

async function runTrip(trip, d0) {
  const input = {
    destinationIds: trip.destinations.map(destId),
    startDate: addDays(d0, trip.startOffsetDays), endDate: addDays(d0, trip.endOffsetDays),
    budgetVnd: trip.budgetVnd, departureTime: trip.departureTime, returnTime: trip.returnTime,
    travelerCount: trip.travelerCount, interests: trip.interests,
    preferredTransport: trip.preferredTransport, intercityTransport: trip.intercityTransport,
  };
  const res = { tripId: null, jobId: null, status: 'not_started', failureCode: null, seconds: null, options: [] };
  const t = await api('POST', '/trip/trips', input);
  if (!t.success) { res.status = 'trip_rejected'; res.failureCode = t.error?.code; res.fieldErrors = t.error?.details?.fieldErrors; return { input, res }; }
  res.tripId = t.data.id;
  const started = Date.now();
  let job = await api('POST', `/planner/trips/${res.tripId}/plan-jobs`, {});
  if (!job.success) { res.status = 'job_rejected'; res.failureCode = job.error?.code; return { input, res }; }
  res.jobId = job.data.id;
  while (['queued', 'running'].includes(job.data?.status) && Date.now() - started < TIMEOUT_S * 1000) {
    await sleep(2000);
    const j = await api('GET', `/planner/plan-jobs/${res.jobId}`);
    if (j.success) job = j;
  }
  res.seconds = Math.round((Date.now() - started) / 100) / 10;
  res.status = job.data?.status ?? 'unknown';
  res.failureCode = job.data?.failure?.code ?? null;
  if (res.status === 'succeeded') {
    const o = await api('GET', `/planner/plan-jobs/${res.jobId}/options?limit=3&offset=0`);
    res.options = o.success ? o.data : [];
  }
  return { input, res };
}

async function main() {
  if (!trips.length) throw new Error('Không có chuyến nào khớp --trips');
  await setupAccount();
  const meta = metadata();
  const d0 = todayVn();
  for (let r = 1; r <= RUNS; r++) {
    const stamp = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Ho_Chi_Minh', dateStyle: 'short', timeStyle: 'short' }).format(new Date()).replace(/[-:]/g, '').replace(' ', '-'); // giờ VN
    const runId = `${stamp}-lan${r}`;
    const dir = join(here, 'runs', runId);
    mkdirSync(join(dir, 'raw'), { recursive: true });
    console.log(`\n== Lần ${r}/${RUNS} · ${runId} · D = ${d0}`);
    const rows = [];
    for (const trip of trips) {
      const { input, res } = await runTrip(trip, d0);
      const hasOption = res.options.length > 0;
      const rank1 = hasOption ? checkRank1(res.options) : { ok: false, note: 'không có phương án' };
      // Chặng xe nội thành không có tuyến thật: dấu hiệu Vietmap lỗi hoặc chạm trần trong ngày.
      // Đi bộ trên staging luôn là ước lượng (không dựng Valhalla) nên không tính.
      const intracity = res.options.flatMap((o) => o.days.flatMap((d) => d.legs.filter((l) => l.scope === 'intracity' && l.transportMode !== 'walking')));
      const legsMissing = intracity.filter((l) => l.duration?.minutes == null || l.routeStatus !== 'available').length;
      rows.push({ trip: trip.id, ...res, optionCount: res.options.length,
        kinds: res.options.map((o) => o.kind), optionIds: res.options.map((o) => o.id),
        hasOption, rank1Ok: rank1.ok, rank1Note: rank1.note, legsTotal: intracity.length, legsMissing });
      writeFileSync(join(dir, 'raw', `${trip.id}.json`), JSON.stringify({ input, result: res }, null, 2));
      writeFileSync(join(dir, `${trip.id}.md`), renderTrip(trip, input, res));
      if (flag('--delete') && res.tripId) await api('DELETE', `/trip/trips/${res.tripId}`);
      console.log(`${trip.id}  ${res.status.padEnd(14)} ${String(res.options.length)} PA  ${String(res.seconds ?? '-').padStart(5)}s  rank1 ${rank1.ok ? 'đạt' : 'KHÔNG ĐẠT'}  chặng xe thiếu tuyến ${legsMissing}/${intracity.length} ${res.failureCode ?? ''} ${rank1.note}`);
    }
    const n = rows.length;
    const withOption = rows.filter((x) => x.hasOption).length;
    const rank1Ok = rows.filter((x) => x.rank1Ok).length;
    const secs = rows.map((x) => x.seconds).filter((x) => x != null).sort((a, b) => a - b);
    const p95 = secs.length ? secs[Math.min(secs.length - 1, Math.ceil(secs.length * 0.95) - 1)] : null;
    const pass = withOption === n && rank1Ok === n;
    const legsTotal = rows.reduce((a, x) => a + x.legsTotal, 0), legsMissing = rows.reduce((a, x) => a + x.legsMissing, 0);
    const summary = { runId, runIndex: r, runDate: d0, ...meta, trips: n, withOption, rank1Ok, p95Seconds: p95, legsTotal, legsMissing,
      ac_be_45_4: pass ? 'đạt' : 'không đạt', fullSet: !ONLY, rows };
    writeFileSync(join(dir, 'summary.json'), JSON.stringify(summary, null, 2));
    const md = [
      `# EVAL-01 · ${runId}`, '',
      `- Ngày chạy (D): ${d0} · máy chủ ${meta.baseUrl}${ONLY ? ' · **CHẠY THỬ, không đủ 20 chuyến**' : ''}`,
      `- Commit: \`${meta.commitSha}\` (${meta.commitNote})`,
      `- Prompt: \`${meta.promptVersion}\` · mô hình: \`${meta.model}\` · bộ mẫu: ${meta.tripSetVersion}`, '',
      `**AC-BE-45.4: ${summary.ac_be_45_4}** — có ≥1 phương án ${withOption}/${n} · rank 1 đúng BRULE-ATP-17 ${rank1Ok}/${n} · p95 thời gian tạo ${p95 ?? '?'} giây (G-03 < 60)`,
      `Chặng xe nội thành không có tuyến Vietmap: ${legsMissing}/${legsTotal}${legsMissing ? ' — kiểm log Railway xem có chạm trần VIETMAP_DAILY_LIMIT không; người chấm sẽ thấy các chặng này' : ''}`, '',
      '| Chuyến | Trạng thái | Số PA hiện | Loại | Rank 1 | Giây | Chặng xe thiếu tuyến | Ghi chú |', '|---|---|---|---|---|---|---|---|',
      ...rows.map((x) => `| [${x.trip}](${x.trip}.md) | ${x.status} | ${x.optionCount} | ${x.kinds.join(', ')} | ${x.rank1Ok ? 'đạt' : 'không đạt'} | ${x.seconds ?? ''} | ${x.legsMissing}/${x.legsTotal} | ${[x.failureCode, x.rank1Note].filter(Boolean).join(' · ')} |`),
      '', '## ID phương án để dán vào phiếu chấm', '', '| Chuyến | Hạng | ID |', '|---|---|---|',
      ...rows.flatMap((x) => x.optionIds.map((id, i) => `| ${x.trip} | ${i + 1} | ${id} |`)), '',
    ].join('\n');
    writeFileSync(join(dir, 'report.md'), md);
    writeFileSync(join(dir, 'phieu-cham.tsv'),
      ['Mã chuyến\tHạng\tID phương án', ...rows.flatMap((x) => [1, 2, 3].map((k) => `${x.trip}\t${k}\t${x.optionIds[k - 1] ?? ''}`))].join('\n') + '\n');
    console.log(`AC-BE-45.4: ${summary.ac_be_45_4} (${withOption}/${n} có phương án, ${rank1Ok}/${n} rank 1 đúng) · báo cáo ${join(dir, 'report.md')}`);
  }
}

main().catch((e) => { console.error(e.message); process.exit(1); });
