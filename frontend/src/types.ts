/**
 * 只读视图模型，对应后端 web/ApiDtos.java 的 RunViewResponse。
 * 只声明报告页实际消费的字段；全部按可空处理（历史 run / 不同场景字段会缺）。
 * 权威契约以后端 Java DTO 为准，这里不回写任何请求。
 */

export type RunStatus = 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | string

export interface StageTrackItem {
  code: string
  label: string
  status: string
  durationMs: number | null
}

export interface ChangeSet {
  sourceType?: string | null
  sourceRef?: string | null
  targetRef?: string | null
  statementCount?: number | null
  declaredSchemaHash?: string | null
  baselineSchemaHash?: string | null
  sqlMode?: string | null
  seed?: number | null
}

export interface Environment {
  mysqlVersion?: string | null
  versionComment?: string | null
  bufferPoolBytes?: number | null
  flushMethod?: string | null
  ioCapacity?: number | null
  changeBuffering?: string | null
  disk?: string | null
  cloneMethod?: string | null
  fingerprintComplete?: boolean | null
  missingFields?: string[] | null
}

export interface CloneVerify {
  countMatch?: boolean | null
  checksumMatch?: boolean | null
}

export interface CloneInfo {
  mode?: string | null
  rowsCloned?: number | null
  dataBytes?: number | null
  indexBytes?: number | null
  tableToPoolRatio?: number | null
  durationMs?: number | null
  verify?: CloneVerify | null
  startContainerMs?: number | null
  logicalCloneMs?: number | null
  verifyMs?: number | null
  requestedMethod?: string | null
  actualMethod?: string | null
  fallbackReason?: string | null
  physicalCloneMs?: number | null
  physicalCloneBytes?: number | null
  datadirPrepareMs?: number | null
}

export interface DriftInfo {
  detected?: boolean | null
  note?: string | null
}

export interface LoadInfo {
  source?: string | null
  concurrency?: number | null
  mix?: string | null
}

export interface BatchInfo {
  stopOnFailure?: boolean | null
  total?: number | null
  applied?: number | null
  failedSeq?: number | null
  skipped?: number | null
  halfApplied?: boolean | null
  warning?: string | null
}

export interface UnavailableReason {
  code?: string | null
  message?: string | null
  evidenceRef?: string | null
}

export interface ProbeStep {
  supported?: boolean | null
  errno?: number | null
  message?: string | null
}

export interface Reconstruction {
  rebuilt?: string | null
  actualAlgorithm?: string | null
  judgementStatus?: string | null
  unavailableReasons?: UnavailableReason[] | null
  tableId?: { before?: string | null; after?: string | null; aggregatedPartitions?: boolean | null } | null
  stageEvents?: unknown[] | null
  probe?: {
    instant?: ProbeStep | null
    inplaceLockNone?: ProbeStep | null
    copy?: ProbeStep | null
  } | null
}

export interface StatementExecution {
  status?: string | null
  elapsedClientMs?: number | null
  errno?: number | null
  sqlstate?: string | null
  errorMessageRaw?: string | null
  lockWaitTimeoutS?: number | null
}

export interface StatementRecord {
  seq: number
  rawSql: string
  object?: { schema?: string | null; name?: string | null } | null
  ddlType?: string | null
  parse?: { status?: string | null; parser?: string | null; issues?: unknown[] | null } | null
  execution?: StatementExecution | null
  reconstruction?: Reconstruction | null
  lock?: { blockedMs?: number | null; mdlPeakQueue?: number | null; mdlCurveRef?: string | null } | null
  performance?: { qpsAvg?: number | null; qpsMin?: number | null; p50Ms?: number | null; p99Ms?: number | null } | null
  binlog?: {
    ddlSelfBytes?: number | null
    concurrentDmlBytes?: number | null
    positionBefore?: string | null
    positionAfter?: string | null
  } | null
  reversibility?: {
    clazz?: string | null
    reversible?: boolean | null
    truncatedRowsEstimate?: number | null
    truncationProbeSql?: string | null
    warnings?: string[] | null
  } | null
  staticPrecheck?: { expectedAlgorithm?: string | null; ruleVersion?: string | null; matchObserved?: boolean | null } | null
}

export interface MetricPoint {
  offsetMs: number
  qps: number | null
  tps: number | null
  threadsConnected: number | null
  threadsRunning: number | null
  mdlPending: number | null
  lockWaits: number | null
  complete: boolean
}

export interface SysbenchInterval {
  second: number
  threads: number | null
  tps: number | null
  qps: number | null
  latencyP99Ms: number | null
  errorsPerSec: number | null
}

export interface WorkloadFingerprint {
  mysqlVersion?: string | null
  bufferPoolBytes?: number | null
  flushMethod?: string | null
  ioCapacity?: number | null
  disk?: string | null
  diskProbeCommand?: string | null
  concurrency?: number | null
  complete?: boolean | null
  missingFields?: string[] | null
}

export interface WorkloadImpact {
  source?: string | null
  sourceImage?: string | null
  sysbenchVersion?: string | null
  script?: string | null
  threads?: number | null
  durationS?: number | null
  warmupS?: number | null
  reportIntervalS?: number | null
  tables?: number | null
  tableSize?: number | null
  seed?: number | null
  runCommand?: string | null
  prepareCommand?: string | null
  fingerprint?: WorkloadFingerprint | null
  targetSchema?: string | null
  targetTable?: string | null
  targetSeq?: number | null
  sysbenchStartOffsetMs?: number | null
  ddlStartOffsetMs?: number | null
  ddlEndOffsetMs?: number | null
  ddlWaitedClientMs?: number | null
  lockAcquired?: boolean | null
  ddlLockWaitTimeoutCapS?: number | null
  ddlErrno?: number | null
  ddlSqlstate?: string | null
  ddlMessageRaw?: string | null
  baselineQps?: number | null
  troughQps?: number | null
  dropPct?: number | null
  recoverySeconds?: number | null
  recovered?: boolean | null
  recoveryCriterion?: string | null
  p99BeforeMs?: number | null
  p99DuringMaxMs?: number | null
  p99AfterMs?: number | null
  p95WholeRunMs?: number | null
  p99WholeRunMs?: number | null
  peakConnections?: number | null
  peakThreadsRunning?: number | null
  peakMdlPending?: number | null
  peakLockWaits?: number | null
  series?: MetricPoint[] | null
  sysbenchIntervals?: SysbenchInterval[] | null
  sysbenchRawLog?: string | null
  prepareLog?: string | null
  conclusion?: string | null
  conclusionLevel?: string | null
  caveats?: string[] | null
}

export interface LongTrxPrecheck {
  status?: string | null
  thresholdSeconds?: number | null
  hit?: boolean | null
  ddlBlocked?: boolean | null
  scenarioInduced?: boolean | null
  warning?: string | null
  transactions?: unknown[] | null
}

export interface ReportBody {
  schemaVersion?: string | null
  runCode?: string | null
  status?: string | null
  conclusionLevel?: string | null
  verdictStatus?: string | null
  createdAt?: string | null
  changeSet?: ChangeSet | null
  environment?: Environment | null
  clone?: CloneInfo | null
  drift?: DriftInfo | null
  load?: LoadInfo | null
  batch?: BatchInfo | null
  statements?: StatementRecord[] | null
  timeline?: unknown[] | null
  fingerprint?: { sha256?: string | null; reproduceCommand?: string | null } | null
  markdown?: string | null
  stageTrack?: StageTrackItem[] | null
  longTransactionPrecheck?: LongTrxPrecheck | null
  mdlScenario?: unknown | null
  workloadImpact?: WorkloadImpact | null
  repeatMeasurement?: RepeatMeasurement | null
  // VS-9：测量时刻（含时区）/批次标识/批次内可比声明；VS-9 之前的历史 run 为 null
  measurementContext?: MeasurementContext | null
}

// ---------------- VS-9 可比性标注 ----------------

export interface MeasurementContext {
  measuredAt?: string | null
  zoneId?: string | null
  batchId?: string | null
  parentRunCode?: string | null
  repeatIndex?: number | null
  repeatCount?: number | null
  notice?: string | null
}

// ---------------- VS-8 重复测量协议 ----------------

export interface RepeatMetricStat {
  metric: string
  n: number
  median: number | null
  min: number | null
  max: number | null
  range: number | null
  sampleStddev: number | null
  dispersionAssessed: boolean
  note?: string | null
}

export interface RepeatAttempt {
  index: number
  runCode?: string | null
  status?: string | null
  errorCode?: string | null
  wallDurationMs?: number | null
  metrics?: Record<string, number | null> | null
  fingerprintSha256?: string | null
  cloneMethod?: string | null
  fingerprint?: Record<string, string | null> | null
  // VS-9：该轮完成时刻（带偏移 ISO-8601）
  measuredAt?: string | null
}

export interface RepeatMeasurement {
  requestedRepeats: number
  completedRepeats: number
  sampleCount: number
  comparabilityStatus: 'COMPARABLE' | 'INCOMPARABLE' | string
  incomparableReasons?: string[] | null
  statisticBasis?: string | null
  attempts?: RepeatAttempt[] | null
  stats?: Record<string, RepeatMetricStat> | null
  // VS-9：批次标识（父 runCode）/批次起止时刻（带偏移）/时区/可比声明
  batchId?: string | null
  batchStartedAt?: string | null
  batchFinishedAt?: string | null
  zoneId?: string | null
  comparabilityNotice?: string | null
}

export interface RunViewResponse {
  runCode: string
  status: RunStatus
  currentStage: string | null
  queuedReason?: string | null
  stageTrack?: StageTrackItem[] | null
  report: ReportBody | null
  errorCode?: string | null
  errorMessage?: string | null
}

export type DataSource = 'api' | 'fixture'

// ---------------- VS-5 入口页：提交 / 解析预览 / 目标 / 最近运行 ----------------

export interface PreviewIssue {
  code: string
  message: string
  line?: number | null
}

export interface PreviewItem {
  seq: number
  ddlType?: string | null
  rawSql: string
  objectSchema?: string | null
  objectName?: string | null
  parseStatus?: string | null
  startLine?: number | null
  endLine?: number | null
  routineBody?: boolean | null
  issues?: PreviewIssue[] | null
}

export interface PreviewResponse {
  statementCount: number
  statements: PreviewItem[]
  ignoredStatements?: string[] | null
  issues?: PreviewIssue[] | null
  tables?: string[] | null
  sameTableNote?: string | null
}

export interface TargetStatus {
  name: string
  reachable: boolean
  mysqlVersion?: string | null
  sqlMode?: string | null
  defaultSchema?: string | null
  baselineHash?: string | null
  error?: string | null
}

export interface RunSummary {
  runCode: string
  status: string
  conclusionLevel?: string | null
  verdictStatus?: string | null
  durationMs?: number | null
  createdAt?: string | null
  total?: number | null
  applied?: number | null
  failedSeq?: number | null
  skipped?: number | null
}

/** POST /api/runs 请求体（对齐 ApiDtos.SubmitRequest；VS-7 起入口可显式开启 QPS_IMPACT 负载场景）。 */
export interface WorkloadPayload {
  source?: string | null
  threads?: number | null
  durationS?: number | null
  warmupS?: number | null
  tableSize?: number | null
  seed?: number | null
  reportIntervalS?: number | null
  script?: string | null
  ddlLockWaitTimeoutS?: number | null
  recoveryThreshold?: number | null
  recoveryConsecutive?: number | null
}

export interface ScenarioPayload {
  type: 'QPS_IMPACT' | 'MDL_LOCK_WAIT' | string
  lockWaitTimeoutS?: number | null
  holderWarmupMs?: number | null
  targetSchema?: string | null
  targetTable?: string | null
  workload?: WorkloadPayload | null
}

export interface SubmitPayload {
  sql: string
  title?: string | null
  seed?: number | null
  sqlMode?: string | null
  declaredSchemaHash?: string | null
  cloneMethod?: string | null
  scenario?: ScenarioPayload | null
  /** VS-8 重复测量轮数；省略时后端默认 3，快速模式传 1 */
  repeat?: number | null
}

export interface SubmitResponse {
  runCode: string
}
