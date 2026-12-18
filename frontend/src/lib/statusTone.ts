/**
 * VS-8 胶囊视觉语义唯一来源：状态文字与 StatusPill 的 tone/dashed 必须一致。
 * 规则（暖纸证据仪器基线）：
 * - 明确的正向实测结论（具体算法 / supported=true）→ 实线 ok；
 * - 确定的中性事实（未重建 / supported=false 的实测负结果）→ 实线 neutral；
 * - 强调事实（表被重建）→ 实线 accent；
 * - 只有 UNKNOWN / 缺测 / 判定不可用才允许 unknown 虚线空心。
 * 禁止「文字是具体结论、视觉却是 unknown 虚框」这类自相矛盾。
 */
import type { Reconstruction } from '../types'

export type PillTone = 'ok' | 'fail' | 'accent' | 'info' | 'unknown' | 'neutral'

export interface PillState {
  tone: PillTone
  dashed: boolean
  text: string
}

/**
 * 算法细分胶囊。
 * 注意：后端 RebuildJudge 在 judgementStatus=AVAILABLE 时仍可能给 actualAlgorithm=UNKNOWN
 * （表重建已证实、但算法无法细分并附 unavailableReasons），因此这里以算法值本身为准，
 * 而不是只看 judgementStatus。
 */
export function algoPillState(reconstruction: Reconstruction | null | undefined): PillState {
  const algo = reconstruction?.actualAlgorithm
  if (algo && algo !== 'UNKNOWN') {
    return { tone: 'ok', dashed: false, text: algo }
  }
  if (algo === 'UNKNOWN') {
    return { tone: 'unknown', dashed: true, text: '判定不可用' }
  }
  return { tone: 'unknown', dashed: true, text: '未采集' }
}

/** 「是否重建」胶囊：YES 强调、NO 是确定的中性负事实；只有真正未知/未采集才虚线。 */
export function rebuiltPillState(reconstruction: Reconstruction | null | undefined): PillState {
  if (!reconstruction) {
    return { tone: 'unknown', dashed: true, text: '未采集' }
  }
  if (reconstruction.rebuilt === 'YES') {
    return { tone: 'accent', dashed: false, text: '是 · 表被重建' }
  }
  if (reconstruction.rebuilt === 'NO') {
    return { tone: 'neutral', dashed: false, text: '否 · 未重建' }
  }
  return { tone: 'unknown', dashed: true, text: reconstruction.rebuilt ?? '未知' }
}

/**
 * 探针胶囊（INSTANT/INPLACE/COPY 可用性探测）。
 * supported=true → 实线 ok；supported=false 是拿到 errno/message 的实测负结果 → 实线 neutral；
 * 只有 step 缺失（未探测/未采集）才 unknown 虚线。
 */
export function probePillState(step: { supported?: boolean | null } | null | undefined): PillState {
  if (!step || step.supported == null) {
    return { tone: 'unknown', dashed: true, text: '未探测' }
  }
  return step.supported
    ? { tone: 'ok', dashed: false, text: '支持' }
    : { tone: 'neutral', dashed: false, text: '不支持' }
}
