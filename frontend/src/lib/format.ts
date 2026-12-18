/** 集中格式化：数字/日期走 Intl（不硬编码 locale 格式），null 一律诚实显示为「—」。 */

const intNum = new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 0 })
const num1 = new Intl.NumberFormat('zh-CN', { minimumFractionDigits: 1, maximumFractionDigits: 1 })
const num2 = new Intl.NumberFormat('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const dateTime = new Intl.DateTimeFormat('zh-CN', {
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  hour12: false,
})

export function fmtInt(v: number | null | undefined): string {
  if (v === null || v === undefined || Number.isNaN(v)) return '—'
  return intNum.format(v)
}

export function fmt1(v: number | null | undefined): string {
  if (v === null || v === undefined || Number.isNaN(v)) return '—'
  return num1.format(v)
}

export function fmt2(v: number | null | undefined): string {
  if (v === null || v === undefined || Number.isNaN(v)) return '—'
  return num2.format(v)
}

export function fmtPct(v: number | null | undefined, digits = 1): string {
  if (v === null || v === undefined || Number.isNaN(v)) return '—'
  return `${digits === 1 ? num1.format(v) : num2.format(v)}%`
}

/** 毫秒 → 人类可读耗时：<1s 显示 ms 整数；否则秒（两位小数）。 */
export function fmtMs(ms: number | null | undefined): string {
  if (ms === null || ms === undefined || Number.isNaN(ms)) return '—'
  if (ms < 1000) return `${intNum.format(Math.round(ms))} ms`
  return `${num2.format(ms / 1000)} s`
}

/** 秒字段（后端已经是秒）。 */
export function fmtSeconds(s: number | null | undefined, digits = 1): string {
  if (s === null || s === undefined || Number.isNaN(s)) return '—'
  return `${digits === 1 ? num1.format(s) : num2.format(s)} s`
}

export function fmtBytes(bytes: number | null | undefined): string {
  if (bytes === null || bytes === undefined || Number.isNaN(bytes)) return '—'
  if (bytes < 1024) return `${bytes} B`
  const units = ['KB', 'MB', 'GB', 'TB']
  let v = bytes
  let i = -1
  do {
    v /= 1024
    i += 1
  } while (v >= 1024 && i < units.length - 1)
  return `${num2.format(v)} ${units[i]}`
}

export function fmtDateTime(iso: string | null | undefined): string {
  if (!iso) return '—'
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return iso
  return dateTime.format(d)
}

/**
 * VS-9 测量时刻：本地格式化 + ISO 自带 UTC 偏移 + IANA 时区。
 * 旧版报告的无时区字符串（如 2026-12-18T08:25:13.655）按原始字面值格式化，
 * 不伪造偏移后缀；调用方需另行展示「旧版未记录时区」说明。
 */
export function fmtMeasuredAt(
  iso: string | null | undefined,
  zoneId?: string | null,
): string {
  if (!iso) return '—'
  const base = fmtDateTime(iso)
  const m = iso.match(/([+-]\d{2}:\d{2}|Z)$/)
  const offset = m ? (m[1] === 'Z' ? 'UTC' : m[1]) : null
  const parts = [offset, zoneId && zoneId !== offset ? zoneId : null].filter(Boolean) as string[]
  return parts.length ? `${base}（${parts.join(' · ')}）` : base
}

/** 从 ISO 字符串取偏移标识（+08:00 / Z）；无时区后缀返回 null。 */
export function isoOffset(iso: string | null | undefined): string | null {
  if (!iso) return null
  const m = iso.match(/([+-]\d{2}:\d{2}|Z)$/)
  return m ? m[1] : null
}

export function fmtOffsetMs(ms: number | null | undefined): string {
  if (ms === null || ms === undefined || Number.isNaN(ms)) return '—'
  return `${num2.format(ms / 1000)} s`
}

/** 0–1 比率 → 百分比文本（如 tableToPoolRatio 0.0274 → 2.75%）。 */
export function fmtRatioPct(r: number | null | undefined): string {
  if (r === null || r === undefined || Number.isNaN(r)) return '—'
  return `${num2.format(r * 100)}%`
}

export function clamp(v: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, v))
}
