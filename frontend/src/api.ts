import type {
  RunViewResponse,
  DataSource,
  TargetStatus,
  PreviewResponse,
  RunSummary,
  SubmitPayload,
  SubmitResponse,
} from './types'

export class RunFetchError extends Error {
  status: number
  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

export interface RunResult {
  data: RunViewResponse
  source: DataSource
}

const FIXTURE_URL = `${import.meta.env.BASE_URL}fixtures/RH-20261217-0020-view.json`

async function loadFixture(): Promise<RunViewResponse> {
  const res = await fetch(FIXTURE_URL, { headers: { Accept: 'application/json' } })
  if (!res.ok) throw new RunFetchError(res.status, `离线快照加载失败（${res.status}）：${FIXTURE_URL}`)
  return (await res.json()) as RunViewResponse
}

/**
 * 取报告视图：
 * - ?fixture=1：强制离线真实快照（设计/演示用，页面显示快照条带）
 * - 否则请求唯一权威契约 GET /api/runs/{runCode}
 * - 仅在 dev 且后端不可达（网络错误/5xx）时回退快照，便于纯前端开发；404 不回退（run 不存在是事实）
 */
export async function fetchRun(runCode: string, forceFixture: boolean): Promise<RunResult> {
  if (forceFixture) return { data: await loadFixture(), source: 'fixture' }

  try {
    const res = await fetch(`/api/runs/${encodeURIComponent(runCode)}`, {
      headers: { Accept: 'application/json' },
    })
    if (res.ok) return { data: (await res.json()) as RunViewResponse, source: 'api' }

    if (import.meta.env.DEV && res.status >= 500) {
      return { data: await loadFixture(), source: 'fixture' }
    }
    throw new RunFetchError(res.status, `GET /api/runs/${runCode} 返回 ${res.status}`)
  } catch (err) {
    if (err instanceof RunFetchError) throw err
    if (import.meta.env.DEV) {
      return { data: await loadFixture(), source: 'fixture' }
    }
    throw new RunFetchError(0, '无法连接后端服务（http://localhost:18080）。请确认 rehearsal 应用已启动。')
  }
}

// ---------------- VS-5 入口页接口（契约路径/JSON 结构不变） ----------------

async function postJson<T>(url: string, body: unknown): Promise<T> {
  let res: Response
  try {
    res = await fetch(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
      body: JSON.stringify(body),
    })
  } catch {
    throw new RunFetchError(0, '无法连接后端服务（http://localhost:18080）。请确认 rehearsal 应用已启动。')
  }
  const text = await res.text()
  let parsed: unknown = null
  try {
    parsed = text ? JSON.parse(text) : null
  } catch {
    parsed = { raw: text }
  }
  if (!res.ok) {
    const message = (parsed as { message?: string } | null)?.message ?? `请求失败（HTTP ${res.status}）`
    throw new RunFetchError(res.status, message)
  }
  return parsed as T
}

async function getJson<T>(url: string): Promise<T> {
  let res: Response
  try {
    res = await fetch(url, { headers: { Accept: 'application/json' } })
  } catch {
    throw new RunFetchError(0, '无法连接后端服务（http://localhost:18080）。请确认 rehearsal 应用已启动。')
  }
  if (!res.ok) throw new RunFetchError(res.status, `GET ${url} 返回 ${res.status}`)
  return (await res.json()) as T
}

export function fetchTarget(): Promise<TargetStatus> {
  return getJson<TargetStatus>('/api/target')
}

export function postParsePreview(sql: string): Promise<PreviewResponse> {
  return postJson<PreviewResponse>('/api/parse-preview', { sql })
}

export function submitRun(payload: SubmitPayload): Promise<SubmitResponse> {
  return postJson<SubmitResponse>('/api/runs', payload)
}

export function fetchRecentRuns(): Promise<RunSummary[]> {
  return getJson<RunSummary[]>('/api/runs')
}
