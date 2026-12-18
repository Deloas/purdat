/**
 * VS-8 胶囊视觉语义回归测试（Node 内置 test runner，零第三方依赖）。
 * 直接 import TypeScript 源（Node 24 type stripping；statusTone.ts 仅含 import type，擦除后无运行时依赖）。
 *
 * 核心不变量：文字结论与 tone/dashed 必须一致——
 * 明确结论不许配 unknown 虚框；只有 UNKNOWN/缺测才允许虚线。
 */
import { test } from 'node:test'
import assert from 'node:assert/strict'

import { algoPillState, rebuiltPillState, probePillState } from '../src/lib/statusTone.ts'

test('算法胶囊：AVAILABLE + 具体算法 → 实线 ok，不用 unknown 虚框', () => {
  const p = algoPillState({ judgementStatus: 'AVAILABLE', actualAlgorithm: 'INPLACE' })
  assert.equal(p.tone, 'ok')
  assert.equal(p.dashed, false)
  assert.equal(p.text, 'INPLACE')
})

test('算法胶囊：AVAILABLE 但 actualAlgorithm=UNKNOWN（RebuildJudge 允许的组合）→ unknown 虚线', () => {
  const p = algoPillState({ judgementStatus: 'AVAILABLE', actualAlgorithm: 'UNKNOWN' })
  assert.equal(p.tone, 'unknown')
  assert.equal(p.dashed, true)
  assert.equal(p.text, '判定不可用')
})

test('算法胶囊：字段缺失（未采集）→ unknown 虚线，不伪造算法', () => {
  const p = algoPillState(null)
  assert.equal(p.tone, 'unknown')
  assert.equal(p.dashed, true)
  assert.equal(p.text, '未采集')
})

test('重建胶囊：YES → accent 实线；NO（确定负事实）→ neutral 实线；缺失才虚线', () => {
  const yes = rebuiltPillState({ rebuilt: 'YES' })
  assert.deepEqual(
    { tone: yes.tone, dashed: yes.dashed },
    { tone: 'accent', dashed: false },
  )

  const no = rebuiltPillState({ rebuilt: 'NO' })
  assert.deepEqual(
    { tone: no.tone, dashed: no.dashed },
    { tone: 'neutral', dashed: false },
  )
  assert.match(no.text, /未重建/)

  const missing = rebuiltPillState(undefined)
  assert.equal(missing.tone, 'unknown')
  assert.equal(missing.dashed, true)
})

test('探针胶囊：true=ok 实线；false=neutral 实线（实测负结果，不是未知）；缺测=unknown 虚线', () => {
  const supported = probePillState({ supported: true })
  assert.deepEqual([supported.tone, supported.dashed], ['ok', false])
  assert.equal(supported.text, '支持')

  const unsupported = probePillState({ supported: false, errno: 1845 })
  assert.deepEqual([unsupported.tone, unsupported.dashed], ['neutral', false])
  assert.equal(unsupported.text, '不支持')

  const notProbed = probePillState(null)
  assert.deepEqual([notProbed.tone, notProbed.dashed], ['unknown', true])

  const nullField = probePillState({ supported: null })
  assert.equal(nullField.dashed, true)
  assert.equal(nullField.tone, 'unknown')
})

test('全状态穷举：任何非 UNKNOWN 的具体算法都不得落到 unknown/dashed', () => {
  for (const algo of ['COPY', 'INPLACE', 'INSTANT', 'INSTANT_NO_INPLACE']) {
    const p = algoPillState({ actualAlgorithm: algo })
    assert.equal(p.dashed, false, `${algo} 不应是虚线`)
    assert.notEqual(p.tone, 'unknown', `${algo} 不应是 unknown tone`)
  }
})
