// VS-9 定稿测量运行器（串行基准，一次请求 = 一个 repeat=3 批次 = 3 个一次性克隆轮次）。
//
// 做四件事，全部真实落盘，不构造/修补任何数字：
//   1. POST /api/runs 提交 request-repeat3-20s.json（repeat=3, durationS=20, warmupS=10）
//   2. 每 2s 轮询 GET /api/runs/<code> 直到终态（最长 600s）
//   3. 保存父响应 <runCode>.json，并逐轮拉取子 run（RH-...-R1/R2/R3）保存
//   4. 打印 20s 窗口适配诊断（DDL 窗口 vs sysbench 窗口、尾部采样点、恢复、算法/stage 条数）
//
// 用法: node run-repeat3.mjs [request.json] [--base http://localhost:18080]
import { readFileSync, writeFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join, resolve } from 'node:path'

const here = dirname(fileURLToPath(import.meta.url))
const argv = process.argv.slice(2)
const reqArg = argv.find((a) => !a.startsWith('--'))
const base = (argv[argv.indexOf('--base') + 1] && argv.includes('--base')
  ? argv[argv.indexOf('--base') + 1]
  : 'http://localhost:18080'
).replace(/\/$/, '')
const reqFile = resolve(here, reqArg ?? join(here, 'request-repeat3-20s.json'))
const body = JSON.parse(readFileSync(reqFile, 'utf8').replace(/^\uFEFF/, ''))

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
const stamp = () => new Date().toISOString()

async function httpJson(url, options) {
  const res = await fetch(url, options)
  const text = await res.text()
  let json = null
  try {
    json = text ? JSON.parse(text) : null
  } catch {
    json = { rawText: text }
  }
  if (!res.ok) {
    const err = new Error(`HTTP ${res.status} ${url}: ${text.slice(0, 500)}`)
    err.status = res.status
    err.body = json
    throw err
  }
  return json
}

console.log(`[${stamp()}] POST ${base}/api/runs  req=${reqFile}`)
console.log(JSON.stringify(body, null, 2))
const t0 = Date.now()
const created = await httpJson(`${base}/api/runs`, {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify(body),
})
const runCode = created.runCode
if (!runCode) {
  console.error('FATAL: 响应无 runCode:', created)
  process.exit(1)
}
console.log(`[${stamp()}] accepted runCode=${runCode}`)

const DEADLINE_MS = 600_000
let view = null
let polls = 0
while (Date.now() - t0 < DEADLINE_MS) {
  await sleep(2000)
  polls++
  view = await httpJson(`${base}/api/runs/${encodeURIComponent(runCode)}`)
  const st = view.status
  if (polls % 5 === 0 || ['SUCCEEDED', 'FAILED', 'TIMEOUT'].includes(st)) {
    console.log(`[+${((Date.now() - t0) / 1000).toFixed(0)}s] poll#${polls} status=${st} stage=${view.currentStage ?? ''}`)
  }
  if (['SUCCEEDED', 'FAILED', 'TIMEOUT'].includes(st)) break
}
if (!view || !['SUCCEEDED', 'FAILED', 'TIMEOUT'].includes(view.status)) {
  console.error('FATAL: 600s 内未到终态，最后状态:', view && view.status)
  process.exit(2)
}

const wallSec = (Date.now() - t0) / 1000
const parentFile = join(here, `${runCode}.json`)
writeFileSync(parentFile, JSON.stringify(view, null, 2), 'utf8')
console.log(`saved parent -> ${parentFile} (${wallSec.toFixed(1)}s)`)

// 逐轮子 run 完整响应（含各自 report），失败不阻断。
const childCodes = view.report?.repeatMeasurement?.attempts?.map((a) => a.runCode).filter(Boolean) ?? []
const children = {}
for (const code of childCodes) {
  try {
    const cv = await httpJson(`${base}/api/runs/${encodeURIComponent(code)}`)
    writeFileSync(join(here, `${code}.json`), JSON.stringify(cv, null, 2), 'utf8')
    children[code] = cv.status
    console.log(`saved child  -> ${code}.json status=${cv.status}`)
  } catch (e) {
    children[code] = `FETCH_ERROR: ${e.message}`
    console.error(`WARN: 拉取子 run ${code} 失败: ${e.message}`)
  }
}

const meta = {
  runCode,
  base,
  requestFile: reqFile,
  requestBody: body,
  finalStatus: view.status,
  errorCode: view.errorCode ?? null,
  errorMessage: view.errorMessage ?? null,
  wallSec: Number(wallSec.toFixed(1)),
  pollCount: polls,
  finishedAt: stamp(),
  childStatus: children,
}
writeFileSync(join(here, 'run-meta.json'), JSON.stringify(meta, null, 2), 'utf8')

// ---------------- 20s 窗口适配诊断（只陈述 JSON 事实，不替后端粉饰） ----------------
const r = view.report ?? {}
const rm = r.repeatMeasurement ?? null
const w = r.workloadImpact ?? null
console.log('\n===== VS-9 诊断（全部取自落盘 JSON） =====')
console.log('parent status      :', view.status, view.errorCode ?? '')
if (rm) {
  console.log('repeat             :', `req=${rm.requestedRepeats} done=${rm.completedRepeats} n=${rm.sampleCount}`,
    rm.comparabilityStatus, rm.incomparableReasons?.length ? JSON.stringify(rm.incomparableReasons) : '')
  for (const a of rm.attempts ?? []) {
    console.log(`  ${a.runCode} ${a.status} wall=${a.wallDurationMs}ms`,
      `drop=${a.metrics?.dropPct} base=${a.metrics?.baselineQps} trough=${a.metrics?.troughQps}`,
      `rec=${a.metrics?.recoverySeconds} waited=${a.metrics?.ddlWaitedClientMs}`)
  }
  if (rm.stats) {
    for (const k of ['dropPct', 'troughQps', 'recoverySeconds', 'ddlWaitedClientMs', 'wallDurationMs']) {
      const s = rm.stats[k]
      if (s) console.log(`  stat ${k.padEnd(22)} median=${s.median} min=${s.min} max=${s.max} range=${s.range}`)
    }
  }
  console.log('batch fields       :', rm.batchId, '|', rm.batchStartedAt, '->', rm.batchFinishedAt, '|', rm.zoneId)
}
if (w) {
  const winMs = Number(w.durationS) * 1000
  console.log('workload window    :', `durationS=${w.durationS} warmupS=${w.warmupS} threads=${w.threads}`)
  console.log('ddl offsets        :', `start=${w.ddlStartOffsetMs}ms end=${w.ddlEndOffsetMs}ms`,
    `ddlInsideWorkloadWindow=${w.ddlEndOffsetMs == null ? 'n/a' : w.ddlEndOffsetMs <= winMs}`)
  console.log('impact headline    :', `drop=${w.dropPct} base=${w.baselineQps} trough=${w.troughQps}`,
    `recovered=${w.recovered} recoverySeconds=${w.recoverySeconds}`)
  const series = (w.series ?? []).filter((p) => p.qps != null)
  console.log('series points      :', series.length)
  console.log('last 10 qps        :', series.slice(-10).map((p) => `${p.offsetMs}:${p.qps}`).join('  '))
  const afterEnd = w.ddlEndOffsetMs == null ? [] : series.filter((p) => p.offsetMs >= w.ddlEndOffsetMs)
  console.log(`points after ddlEnd: ${afterEnd.length}; max qps after ddlEnd=`, afterEnd.length ? Math.max(...afterEnd.map((p) => p.qps)) : null)
}
const s0 = r.statements?.[0]
if (s0) {
  const rec = s0.reconstruction ?? {}
  console.log('statement[0]       :', `algo=${rec.actualAlgorithm} judge=${rec.judgementStatus}`,
    `stages=${(rec.stageEvents ?? []).length} rebuilt=${rec.rebuilt}`,
    `elapsed=${s0.execution?.elapsedClientMs}ms`)
}
console.log('measurementContext :', JSON.stringify(r.measurementContext ?? null))
console.log('==========================================\n')
console.log(`DONE runCode=${runCode} status=${view.status} artifacts in ${here}`)
