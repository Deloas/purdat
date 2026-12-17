/** 极简线性比例尺（等价 d3-scale 的 linear 单点能力，避免引图表库）。 */
export interface Scale {
  (value: number): number
  domain: [number, number]
  range: [number, number]
  invert: (px: number) => number
}

export function linearScale(domain: [number, number], range: [number, number]): Scale {
  const [d0, d1] = domain
  const [r0, r1] = range
  const span = d1 - d0 || 1
  const fn = ((v: number) => r0 + ((v - d0) / span) * (r1 - r0)) as Scale
  fn.domain = domain
  fn.range = range
  fn.invert = (px: number) => d0 + ((px - r0) / (r1 - r0 || 1)) * span
  return fn
}

/** 生成 4 段「好看」的 y 轴刻度（1/2/5 × 10^n），含 0 与不超过 max 的最大值。 */
export function niceTicks(max: number, count = 4): number[] {
  if (!(max > 0)) return [0, 1]
  const rough = max / count
  const pow = 10 ** Math.floor(Math.log10(rough))
  const norm = rough / pow
  const step = (norm >= 5 ? 10 : norm >= 2 ? 5 : norm >= 1 ? 2 : 1) * pow
  const top = Math.ceil(max / step) * step
  const ticks: number[] = []
  for (let v = 0; v <= top + step * 0.001; v += step) ticks.push(Number(v.toFixed(6)))
  return ticks
}

/** 折线 path；x/y 为比例尺；defined 返回 false 的点处断线（不补零）。 */
export function linePath<T>(
  points: T[],
  x: (p: T) => number,
  y: (p: T) => number,
  defined: (p: T) => boolean = () => true,
): string {
  let d = ''
  let pen = false
  for (const p of points) {
    if (!defined(p)) {
      pen = false
      continue
    }
    const px = x(p)
    const py = y(p)
    d += `${pen ? 'L' : 'M'}${px.toFixed(2)},${py.toFixed(2)}`
    pen = true
  }
  return d
}
