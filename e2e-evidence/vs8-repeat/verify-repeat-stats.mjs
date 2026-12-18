// VS-8 重复测量统计独立复核：
// 直接读 GET /api/runs/RH-20261218-0019 的落盘响应，用 attempts[].metrics 原始值
// 独立重算 median/min/max/range/sampleStddev，与 report.repeatMeasurement.stats 逐项比对。
// 用法: node verify-repeat-stats.mjs [RH-...json]
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join } from 'node:path'

const here = dirname(fileURLToPath(import.meta.url))
const file = process.argv[2] ?? join(here, 'RH-20261218-0019.json')
const raw = readFileSync(file, 'utf8').replace(/^\uFEFF/, '')
const body = JSON.parse(raw)
const rm = body.report?.repeatMeasurement
if (!rm) {
  console.error('FAIL: report.repeatMeasurement 缺失')
  process.exit(1)
}

const KEYS = [
  'dropPct',
  'baselineQps',
  'troughQps',
  'recoverySeconds',
  'ddlWaitedClientMs',
  'peakMdlPending',
  'peakLockWaits',
  'statementElapsedClientMs',
  'wallDurationMs',
]

const sorted = (a) => [...a].sort((x, y) => x - y)
const median = (a) => {
  const s = sorted(a)
  const n = s.length
  return n % 2 ? s[(n - 1) / 2] : (s[n / 2 - 1] + s[n / 2]) / 2
}
const stddev = (a) => {
  const n = a.length
  const mean = a.reduce((x, y) => x + y, 0) / n
  return Math.sqrt(a.reduce((acc, v) => acc + (v - mean) ** 2, 0) / (n - 1))
}
// 后端 scale=4 HALF_UP 后 stripTrailingZeros；比对用 1e-4 容差即可。
const close = (a, b) => a == null && b == null ? true : Math.abs(a - b) < 1e-4

console.log(`父 run: ${body.runCode}  status=${body.status}`)
console.log(`requested=${rm.requestedRepeats} completed=${rm.completedRepeats} n=${rm.sampleCount} comparability=${rm.comparabilityStatus}`)
if (rm.incomparableReasons?.length) console.log('reasons:', rm.incomparableReasons)
console.log('')

console.log('== 各轮原始观测（attempts） ==')
for (const a of rm.attempts) {
  console.log(
    `R${a.index} ${a.runCode} ${a.status} clone=${a.cloneMethod ?? '-'} ` +
    `drop=${a.metrics?.dropPct ?? '-'} base=${a.metrics?.baselineQps ?? '-'} trough=${a.metrics?.troughQps ?? '-'} ` +
    `recovery=${a.metrics?.recoverySeconds ?? '-'} ddlWaited=${a.metrics?.ddlWaitedClientMs ?? '-'} ` +
    `mdlPeak=${a.metrics?.peakMdlPending ?? '-'} lockWaits=${a.metrics?.peakLockWaits ?? '-'} ` +
    `stmtMs=${a.metrics?.statementElapsedClientMs ?? '-'} wallMs=${a.wallDurationMs ?? '-'} ` +
    `sha=${(a.fingerprintSha256 ?? '').slice(0, 12)}`,
  )
}
console.log('')

let failures = 0

// 不可比是协议的正确行为：stats 必须缺席，不能为了出数字而静默合并。
if (rm.comparabilityStatus !== 'COMPARABLE') {
  if (rm.stats && Object.keys(rm.stats).length) {
    console.error('FAIL: INCOMPARABLE 时不得输出 stats')
    process.exit(1)
  }
  console.log('RESULT: INCOMPARABLE —— 协议正确拒绝汇总（stats=null），原始观测已全部列出')
  process.exit(0)
}

console.log('== stats 逐项复核（后端值 vs 独立重算） ==')
for (const key of KEYS) {
  const vals = rm.attempts
    .filter((a) => a.status === 'SUCCEEDED')
    .map((a) => (key === 'wallDurationMs' ? a.wallDurationMs : a.metrics?.[key]))
    .filter((v) => v !== null && v !== undefined)
    .map(Number)
  const stat = rm.stats?.[key]
  if (vals.length === 0) {
    if (stat) { console.log(`FAIL ${key}: 原始无值但 stats 存在`); failures++ }
    continue
  }
  const expect = {
    n: vals.length,
    median: median(vals),
    min: Math.min(...vals),
    max: Math.max(...vals),
    range: vals.length >= 3 ? Math.max(...vals) - Math.min(...vals) : null,
    sampleStddev: vals.length >= 3 ? stddev(vals) : null,
  }
  const checks = [
    ['n', stat?.n, expect.n],
    ['median', stat?.median, expect.median],
    ['min', stat?.min, expect.min],
    ['max', stat?.max, expect.max],
    ['range', stat?.range, expect.range],
    ['sampleStddev', stat?.sampleStddev, expect.sampleStddev],
  ]
  const bad = checks.filter(([, got, exp]) => !close(got, exp))
  const dispersionOk = stat?.dispersionAssessed === (vals.length >= 3)
  if (bad.length || !dispersionOk) {
    failures++
    console.log(`FAIL ${key}: n=${vals.length}`)
    for (const [name, got, exp] of bad) console.log(`   ${name}: backend=${got} recompute=${exp}`)
    if (!dispersionOk) console.log(`   dispersionAssessed=${stat?.dispersionAssessed} 应为 ${vals.length >= 3}`)
  } else {
    console.log(
      `PASS ${key.padEnd(24)} n=${stat.n} median=${stat.median} min=${stat.min} max=${stat.max} ` +
      `range=${stat.range ?? '不评估'} stddev=${stat.sampleStddev ?? '不评估'}`,
    )
  }
}

console.log('')
if (failures) {
  console.error(`RESULT: FAIL (${failures} 个指标不一致)`)
  process.exit(1)
}
console.log('RESULT: ALL STATS MATCH RAW OBSERVATIONS')
