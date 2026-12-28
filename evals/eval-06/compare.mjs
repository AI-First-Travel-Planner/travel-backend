// EVAL-06 (TASK-116): so hai lượt chạy. node evals/eval-06/compare.mjs <lượt cũ> <lượt mới>
// Mỗi lượt là tên thư mục trong evals/eval-06/runs/ hoặc đường dẫn tới thư mục đó.
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const runs = join(dirname(fileURLToPath(import.meta.url)), 'runs');
const args = process.argv.slice(2);
if (args.length !== 2) {
  console.error('Cách dùng: node evals/eval-06/compare.mjs <lượt cũ> <lượt mới>');
  process.exit(2);
}

function load(name) {
  const dir = [join(runs, name), name].find((d) => existsSync(join(d, 'summary.json')));
  if (!dir) {
    console.error(`Không thấy summary.json của lượt ${name}`);
    process.exit(2);
  }
  const calls = readFileSync(join(dir, 'calls.jsonl'), 'utf8').split('\n').filter(Boolean).map((l) => JSON.parse(l));
  const summary = JSON.parse(readFileSync(join(dir, 'summary.json'), 'utf8'));
  // Lượt trước TASK-139 chưa chấm lịch cuối cùng: chạy ./gradlew evalAi -Preplay=<lượt> để có outcomes.json
  const replayed = join(dir, 'outcomes.json');
  const outcomes = existsSync(replayed) ? JSON.parse(readFileSync(replayed, 'utf8')) : summary.outcomes;
  return { summary, calls, outcomes };
}

const [oldRun, newRun] = args.map(load);
const a = oldRun.summary.calls.all, b = newRun.summary.calls.all;

if (String(oldRun.summary.cases) !== String(newRun.summary.cases) || oldRun.summary.repeats !== newRun.summary.repeats) {
  console.log('LƯU Ý: hai lượt khác tình huống hoặc khác số lần lặp, số đo không so trực tiếp được.\n');
}
if (Boolean(a.metrics.pace_ok) !== Boolean(b.metrics.pace_ok)) {
  console.log('LƯU Ý: một lượt chạy trước TASK-139, options_differ của hai lượt tính theo hai cách, không so trực tiếp được.\n');
}
for (const [label, r] of [['Cũ ', oldRun], ['Mới', newRun]]) {
  const s = r.summary;
  console.log(`${label}: ${s.run} · prompt ${s.promptVersion} · ${s.model} · commit ${s.commit.slice(0, 7)}${s.uncommittedChanges ? ' (có sửa đổi chưa commit)' : ''}`);
}

const pct = (m) => (m.total ? (100 * m.passed) / m.total : null);
const signed = (n, unit) => `${n > 0 ? '+' : ''}${n.toFixed(1)}${unit}`;
console.log('\n| Chỉ số | Cũ | Mới | Chênh |\n|---|---|---|---|');
console.log(`| Số lần gọi | ${a.total} | ${b.total} | |`);
console.log(`| Lần gọi lỗi | ${a.errors} | ${b.errors} | |`);
const none = { passed: 0, total: 0 };
const show = (m) => (m.total ? `${m.passed}/${m.total} (${pct(m).toFixed(1)}%)` : '—');
const metricRow = (label, x, y) =>
  console.log(`| ${label} | ${show(x)} | ${show(y)} | ${x.total && y.total ? signed(pct(y) - pct(x), ' điểm') : ''} |`);
for (const key of Object.keys(b.metrics)) metricRow(key, a.metrics[key] ?? none, b.metrics[key]);
// Ngưỡng 80% của pace_ok tính trên lần gọi một (TASK-139 §10); lượt trước TASK-139 không có chỉ số này
const paceFirst = (r) => r.summary.calls.first.metrics.pace_ok ?? none;
metricRow('pace_ok, lần gọi một', paceFirst(oldRun), paceFirst(newRun));
// Token chia theo lần gọi: hai lượt có thể khác số lần gọi hai
const perCall = (key) => (r) => (r.total ? Math.round(r[key] / r.total) : null);
for (const [label, value] of [
  ['Độ trễ p50 (ms)', (r) => r.latencyMsP50], ['Độ trễ p95 (ms)', (r) => r.latencyMsP95],
  ['Token vào mỗi lần gọi', perCall('tokensIn')], ['Token ra mỗi lần gọi', perCall('tokensOut')],
  ['Token suy luận mỗi lần gọi', perCall('tokensThought')],
]) {
  const x = value(a), y = value(b);
  console.log(`| ${label} | ${x ?? '—'} | ${y ?? '—'} | ${x && y != null ? signed((100 * (y - x)) / x, '%') : ''} |`);
}

if (oldRun.outcomes || newRun.outcomes) {
  console.log('\n| Lịch cuối cùng | Cũ, bù tắt | Mới, bù tắt | Cũ, bù bật | Mới, bù bật |\n|---|---|---|---|---|');
  const cell = (r, fill, key) => {
    const m = r.outcomes?.[fill].metrics[key];
    return m ? show({ passed: m.count, total: m.total }) : '—';
  };
  for (const [key, label] of [['all_paces', 'Đủ ba nhịp'], ['reusing_pairs', 'Cặp dùng lại quá nửa'],
    ['repeating_options', 'Phương án có địa điểm lặp'], ['days_over_target', 'Ngày vượt trần của nhịp'],
    ['interest_match', 'Nơi khớp sở thích (theo dõi)'], ['days_end_by_15', 'Ngày hết lịch lúc 15:00 hoặc sớm hơn (theo dõi)']]) {
    console.log(`| ${label} | ${cell(oldRun, 'fillOff', key)} | ${cell(newRun, 'fillOff', key)} | ${cell(oldRun, 'fillOn', key)} | ${cell(newRun, 'fillOn', key)} |`);
  }
  const second = (r) => (r.outcomes ? `${r.outcomes.secondCallRuns}/${r.outcomes.fillOff.runs}` : '—');
  console.log(`\nLượt gọi AI lần hai: cũ ${second(oldRun)}, mới ${second(newRun)}`);
}

/** Tình huống → chỉ số trượt ở ít nhất một lần gọi. */
function failures(calls) {
  const out = new Map();
  for (const c of calls) {
    if (!out.has(c.caseId)) out.set(c.caseId, new Set());
    for (const [metric, passed] of Object.entries(c.metrics)) if (!passed) out.get(c.caseId).add(metric);
  }
  return out;
}
const before = failures(oldRun.calls), after = failures(newRun.calls);
function changes(title, from, to) {
  const lines = [];
  for (const [id, metrics] of to) {
    if (!from.has(id)) continue;
    const changed = [...metrics].filter((m) => !from.get(id).has(m));
    if (changed.length) lines.push(`- ${id}: ${changed.join(', ')}`);
  }
  console.log(`\n${title}: ${lines.length} tình huống${lines.length ? '\n' + lines.sort().join('\n') : ''}`);
}
changes('Mới trượt', before, after);
changes('Mới đạt', after, before);
