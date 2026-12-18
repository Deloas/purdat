<script setup lang="ts">
/**
 * VS-5 入口页：替换 VS-1 原生深色粘贴页。
 * 暖纸证据仪器语言；提交后跳 /runs/{code}，由 ReportView 轮询并展示诚实过程反馈。
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import Icon from '../components/Icon.vue'
import StatusPill from '../components/StatusPill.vue'
import {
  fetchTarget,
  fetchRecentRuns,
  postParsePreview,
  submitRun,
  RunFetchError,
} from '../api'
import type { PreviewResponse, RunSummary, TargetStatus } from '../types'
import { fmtDateTime, fmtMs } from '../lib/format'

const router = useRouter()

// 与 VS-1 相同的确定性三条批次（应用 1 / 重复列失败 #2 / 跳过 1），便于联调与验收。
const EXAMPLE_SQL = [
  "ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';",
  "ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';",
  'CREATE TABLE slice_should_skip (id INT PRIMARY KEY);',
].join('\n')

const sql = ref(EXAMPLE_SQL)
const title = ref('')
const seed = ref<number | null>(42)
const sqlMode = ref('')
const declaredHash = ref('')
const cloneMethod = ref<'' | 'CLONE' | 'LOGICAL'>('')
const showAdvanced = ref(false)

const target = ref<TargetStatus | null>(null)
const targetError = ref<string | null>(null)
const preview = ref<PreviewResponse | null>(null)
const previewLoading = ref(false)
const previewError = ref<string | null>(null)
const recent = ref<RunSummary[]>([])
const recentError = ref<string | null>(null)

const submitting = ref(false)
const submitError = ref<string | null>(null)

let previewTimer: number | undefined
let previewSeq = 0

const sqlEmpty = computed(() => sql.value.trim().length === 0)
const statementCount = computed(() => preview.value?.statementCount ?? 0)
const hasStatements = computed(() => statementCount.value > 0)

const allIssues = computed(() => {
  const p = preview.value
  if (!p) return []
  return [
    ...(p.issues ?? []),
    ...(p.statements ?? []).flatMap((s) => s.issues ?? []),
  ]
})

const canSubmit = computed(
  () => !submitting.value && !sqlEmpty.value && hasStatements.value && targetReachable.value !== false,
)

const targetReachable = computed(() => (target.value ? target.value.reachable : null))

const cloneOptions = [
  {
    value: '',
    label: '跟随服务端默认',
    detail: '使用 application.yml 的 app.clone.method（当前默认 CLONE，失败自动降级 LOGICAL）',
  },
  { value: 'CLONE', label: '强制物理克隆 CLONE', detail: 'CLONE LOCAL + 共享命名卷直写，适合较大库；前置条件不满足时不会自动降级' },
  { value: 'LOGICAL', label: '强制逻辑克隆 LOGICAL', detail: 'SHOW CREATE + 批量 INSERT，兼容性最好，大库较慢' },
] as const

function schedulePreview() {
  if (previewTimer !== undefined) window.clearTimeout(previewTimer)
  if (sqlEmpty.value) {
    preview.value = null
    previewError.value = null
    previewLoading.value = false
    return
  }
  previewLoading.value = true
  previewTimer = window.setTimeout(runPreview, 300)
}

async function runPreview() {
  const seq = ++previewSeq
  try {
    const p = await postParsePreview(sql.value)
    if (seq !== previewSeq) return // 只接受最后一次输入对应的响应
    preview.value = p
    previewError.value = null
  } catch (e) {
    if (seq !== previewSeq) return
    preview.value = null
    previewError.value = e instanceof Error ? e.message : String(e)
  } finally {
    if (seq === previewSeq) previewLoading.value = false
  }
}

async function loadTarget() {
  targetError.value = null
  try {
    target.value = await fetchTarget()
  } catch (e) {
    target.value = null
    targetError.value = e instanceof Error ? e.message : String(e)
  }
}

async function loadRecent() {
  recentError.value = null
  try {
    recent.value = await fetchRecentRuns()
  } catch (e) {
    recentError.value = e instanceof Error ? e.message : String(e)
  }
}

function useExample() {
  sql.value = EXAMPLE_SQL
}

function clearSql() {
  sql.value = ''
}

async function onSubmit() {
  submitError.value = null
  if (sqlEmpty.value) {
    submitError.value = '请先粘贴至少一条 DDL / 变更语句。'
    return
  }
  if (!hasStatements.value) {
    submitError.value = '解析器未从当前文本中识别出可执行语句，请检查 SQL 结尾分号与语法。'
    return
  }
  if (targetReachable.value === false) {
    submitError.value = `目标实例当前不可达：${target.value?.error ?? '未知原因'}。请先启动 slice-src:13306 后重试。`
    return
  }
  submitting.value = true
  try {
    const res = await submitRun({
      sql: sql.value,
      title: title.value.trim() || null,
      seed: seed.value,
      sqlMode: sqlMode.value.trim() || null,
      declaredSchemaHash: declaredHash.value.trim() || null,
      cloneMethod: cloneMethod.value || null,
    })
    // 提交成功即跳转；等待反馈由 ReportView 的 1s 轮询 + RunProgress 承担。
    await router.push(`/runs/${encodeURIComponent(res.runCode)}`)
  } catch (e) {
    if (e instanceof RunFetchError) {
      submitError.value = e.status === 400 ? `请求被拒绝（400）：${e.message}` : `提交失败：${e.message}`
    } else {
      submitError.value = e instanceof Error ? e.message : String(e)
    }
    submitting.value = false
  }
}

function statusTone(status: string): 'ok' | 'fail' | 'accent' | 'unknown' | 'neutral' {
  switch (status) {
    case 'SUCCEEDED':
      return 'ok'
    case 'FAILED':
    case 'TIMEOUT':
      return 'fail'
    case 'QUEUED':
      return 'unknown'
    default:
      return 'accent'
  }
}

function statusIcon(status: string): string {
  switch (status) {
    case 'SUCCEEDED':
      return 'check'
    case 'FAILED':
    case 'TIMEOUT':
      return 'warning'
    case 'QUEUED':
      return 'info'
    default:
      return 'pulse'
  }
}

watch(sql, schedulePreview)

onMounted(() => {
  void loadTarget()
  void loadRecent()
  schedulePreview()
})

onBeforeUnmount(() => {
  if (previewTimer !== undefined) window.clearTimeout(previewTimer)
})
</script>

<template>
  <main id="main" tabindex="-1" class="entry">
    <!-- 页头：编号叙事，不做 hero 渐变 -->
    <section class="entry__hero shell">
      <p class="eyebrow entry__eyebrow">NEW REHEARSAL · 新建预演</p>
      <h1 class="entry__title">在一次性克隆实例上，<br />真跑这次数据库变更。</h1>
      <p class="entry__lead">
        粘贴一条或多条 DDL，后端拉起独立的 MySQL 8.0 容器，克隆源库后按顺序真实执行；
        全程不连接、不修改真实业务库，报告只陈述可观测证据。
      </p>
      <ol class="entry__flow" aria-label="预演流程">
        <li><span class="num">01</span> 粘贴与解析切分</li>
        <li><span class="num">02</span> 克隆并真跑</li>
        <li><span class="num">03</span> 证据报告与可逆性判定</li>
      </ol>
    </section>

    <div class="shell entry__grid">
      <!-- 左：表单 -->
      <form class="entry__form" novalidate @submit.prevent="onSubmit">
        <section class="panel" aria-labelledby="sql-label">
          <div class="panel__head">
            <div>
              <p class="eyebrow">01 / SQL INPUT</p>
              <h2 id="sql-label" class="panel__title">变更 SQL</h2>
            </div>
            <div class="panel__tools">
              <button type="button" class="btn btn--small" @click="useExample">
                <Icon name="doc" :size="13" />填入示例
              </button>
              <button type="button" class="btn btn--small" :disabled="sqlEmpty" @click="clearSql">清空</button>
            </div>
          </div>

          <label for="sql-input" class="field-label">
            支持多条语句，按 <code>;</code> 与定界符切分；<code>SET sql_mode</code> 等非 DDL 语句会被识别并忽略。
          </label>
          <textarea
            id="sql-input"
            v-model="sql"
            class="sql-area"
            name="sql"
            rows="11"
            spellcheck="false"
            autocomplete="off"
            autocapitalize="off"
            aria-describedby="parse-status sql-help"
            placeholder="ALTER TABLE orders ADD COLUMN …;"
          ></textarea>
          <p id="sql-help" class="field-hint">
            示例批次为三条确定性语句：重复加同一列将在第 2 条失败，第 3 条因「首败即停」被跳过。
          </p>

          <!-- 解析切分反馈：数字来自 /api/parse-preview 真实响应 -->
          <div id="parse-status" class="parse" :class="{ 'parse--empty': sqlEmpty, 'parse--error': !!previewError }" aria-live="polite">
            <template v-if="sqlEmpty">
              <Icon name="doc" :size="15" />
              <span>等待输入 —— 粘贴后约 300 ms 自动请求解析预览。</span>
            </template>
            <template v-else-if="previewLoading && !preview">
              <span class="parse__bar" aria-hidden="true" />
              <span>正在解析切分…</span>
            </template>
            <template v-else-if="previewError">
              <Icon name="warning" :size="15" />
              <span>解析预览不可用：{{ previewError }}（仍可提交，后端会再次解析校验）</span>
            </template>
            <template v-else-if="preview">
              <div class="parse__summary">
                <span class="parse__count">
                  识别到 <strong class="num">{{ statementCount }}</strong> 条变更语句
                </span>
                <span class="parse__tables">
                  作用表：
                  <template v-if="preview.tables && preview.tables.length">
                    <code v-for="t in preview.tables" :key="t" class="parse__table">{{ t }}</code>
                  </template>
                  <span v-else class="parse__none">—</span>
                </span>
                <span v-if="preview.ignoredStatements && preview.ignoredStatements.length" class="parse__ignored">
                  忽略非 DDL {{ preview.ignoredStatements.length }} 条
                </span>
              </div>
              <p v-if="preview.sameTableNote" class="parse__note">
                <Icon name="info" :size="13" />{{ preview.sameTableNote }}
              </p>
              <ul v-if="allIssues.length" class="parse__issues">
                <li v-for="(iss, idx) in allIssues" :key="`${iss.code}-${idx}`">
                  <code>{{ iss.code }}</code>
                  <span>{{ iss.message }}</span>
                  <span v-if="iss.line" class="num parse__line">L{{ iss.line }}</span>
                </li>
              </ul>
              <p v-if="previewLoading" class="parse__refreshing">重新解析中…</p>
            </template>
          </div>
        </section>

        <section class="panel" aria-labelledby="target-label">
          <div class="panel__head">
            <div>
              <p class="eyebrow">02 / TARGET &amp; CLONE</p>
              <h2 id="target-label" class="panel__title">目标实例与克隆方式</h2>
            </div>
            <button type="button" class="btn btn--small" :disabled="!target" @click="loadTarget">
              <Icon name="refresh" :size="13" />重新探测
            </button>
          </div>

          <!-- 目标实例：当前后端只注册一个 app.target（localhost:13306/exp3），如实说明而非伪造多实例选择 -->
          <div class="target-card" :class="targetReachable === false ? 'target-card--down' : 'target-card--up'">
            <div class="target-card__head">
              <span class="target-card__name">
                <Icon name="database" :size="16" />
                {{ target?.name ?? '探测中…' }}
              </span>
              <StatusPill v-if="target" :tone="target.reachable ? 'ok' : 'fail'" :icon="target.reachable ? 'check' : 'warning'">
                {{ target.reachable ? 'REACHABLE · 已连接' : 'UNREACHABLE · 不可达' }}
              </StatusPill>
              <StatusPill v-else tone="unknown" icon="pulse">探测中</StatusPill>
            </div>
            <dl v-if="target" class="target-card__grid">
              <div><dt>MySQL</dt><dd class="num">{{ target.mysqlVersion ?? '—' }}</dd></div>
              <div><dt>默认 schema</dt><dd>{{ target.defaultSchema ?? '—' }}</dd></div>
              <div class="target-card__mode"><dt>sql_mode</dt><dd class="break-anywhere">{{ target.sqlMode ?? '—' }}</dd></div>
              <div class="target-card__hash">
                <dt>对象基线 hash</dt>
                <dd class="break-anywhere" :title="target.baselineHash ?? ''">{{ target.baselineHash ?? 'UNAVAILABLE' }}</dd>
              </div>
              <div v-if="target.error" class="target-card__error"><dt>错误</dt><dd>{{ target.error }}</dd></div>
            </dl>
            <p v-else-if="targetError" class="target-card__loaderr">
              <Icon name="warning" :size="14" />目标探测失败：{{ targetError }}
            </p>
            <p class="target-card__note">
              目标仅作为克隆源：所有 DDL 只在一次性克隆容器内执行，不会发往该实例。
            </p>
          </div>

          <fieldset class="clone-group">
            <legend class="field-label">克隆方式（单次覆盖，不改变服务端配置）</legend>
            <label
              v-for="opt in cloneOptions"
              :key="opt.value || 'default'"
              class="clone-option"
              :class="{ 'clone-option--checked': cloneMethod === opt.value }"
            >
              <input v-model="cloneMethod" type="radio" name="cloneMethod" :value="opt.value" />
              <span class="clone-option__body">
                <span class="clone-option__label">{{ opt.label }}</span>
                <span class="clone-option__detail">{{ opt.detail }}</span>
              </span>
            </label>
          </fieldset>
        </section>

        <section class="panel panel--advanced">
          <details :open="showAdvanced" @toggle="showAdvanced = ($event.target as HTMLDetailsElement).open">
            <summary class="panel__title panel__title--summary">
              <Icon name="plus" :size="14" />
              高级参数（seed / sql_mode 覆盖 / 声明基线 hash / 标题）
            </summary>
            <div class="adv-grid">
              <div class="adv-field">
                <label for="title-input" class="field-label">运行标题（可选）</label>
                <input id="title-input" v-model="title" class="text-input" type="text" maxlength="120"
                       placeholder="例如：orders 加 channel 列预演" />
              </div>
              <div class="adv-field adv-field--narrow">
                <label for="seed-input" class="field-label">seed</label>
                <input id="seed-input" v-model.number="seed" class="text-input" type="number" step="1" />
              </div>
              <div class="adv-field">
                <label for="sqlmode-input" class="field-label">sql_mode 覆盖（留空取目标全局值）</label>
                <input id="sqlmode-input" v-model="sqlMode" class="text-input" type="text" spellcheck="false"
                       :placeholder="target?.sqlMode || '默认取目标全局值'" />
              </div>
              <div class="adv-field">
                <label for="hash-input" class="field-label">声明基线 hash（可选，64 位十六进制）</label>
                <input id="hash-input" v-model="declaredHash" class="text-input" type="text" spellcheck="false"
                       maxlength="64" placeholder="留空则使用探测到的实例基线" />
              </div>
            </div>
          </details>
        </section>

        <div v-if="submitError" class="callout callout--fail entry__submit-err" role="alert">
          <Icon name="warning" :size="16" />
          <div>
            <p class="callout__title">提交未完成</p>
            <p>{{ submitError }}</p>
          </div>
        </div>

        <div class="entry__submitbar">
          <button type="submit" class="btn btn--primary entry__submit" :disabled="!canSubmit" :aria-busy="submitting">
            <Icon :name="submitting ? 'pulse' : 'flask'" :size="16" />
            {{ submitting ? '正在提交…' : '全量克隆并真跑' }}
          </button>
          <p class="entry__submit-note">
            <Icon name="info" :size="14" />
            提交后立即跳转到运行页；后端异步执行，页面每秒轮询真实阶段。典型耗时 20–60 秒，冷启动容器可能更久——
            等待期间只显示已观测时间，不显示伪造进度百分比。
          </p>
        </div>
      </form>

      <!-- 右：侧栏 -->
      <aside class="entry__side">
        <section class="side-block" aria-labelledby="honest-title">
          <p class="eyebrow">EVIDENCE CONTRACT</p>
          <h2 id="honest-title" class="side-title">这页承诺什么</h2>
          <ul class="honest-list">
            <li>
              <Icon name="check" :size="14" />
              <span><strong>真实阶段：</strong>起容器 → 克隆 → 校验 → 执行 → 汇总，完成状态只来自服务端 <code>stageTrack</code>。</span>
            </li>
            <li>
              <Icon name="check" :size="14" />
              <span><strong>首败即停：</strong>任一条失败后，后续语句标记 SKIPPED，不产生「全部成功」假象。</span>
            </li>
            <li>
              <Icon name="check" :size="14" />
              <span><strong>数据诚实：</strong>探测不到的字段显示「—/未采集」与原因码，绝不用 0 或对勾填充。</span>
            </li>
            <li>
              <Icon name="shield" :size="14" />
              <span><strong>隔离边界：</strong>仅操作本次创建的一次性容器与临时数据卷，结束后清理，保留 slice-src / rehearsal-meta。</span>
            </li>
          </ul>
        </section>

        <section class="side-block" aria-labelledby="recent-title">
          <div class="side-head">
            <div>
              <p class="eyebrow">RECENT RUNS</p>
              <h2 id="recent-title" class="side-title">最近运行</h2>
            </div>
            <button type="button" class="btn btn--small" @click="loadRecent">
              <Icon name="refresh" :size="13" />刷新
            </button>
          </div>

          <div v-if="recentError" class="callout callout--fail">
            <Icon name="warning" :size="15" />
            <div><p>最近运行加载失败：{{ recentError }}</p></div>
          </div>
          <p v-else-if="!recent.length" class="recent-empty">还没有运行记录，粘贴 SQL 开始第一次预演。</p>
          <ul v-else class="recent-list">
            <li v-for="r in recent.slice(0, 8)" :key="r.runCode">
              <RouterLink :to="`/runs/${encodeURIComponent(r.runCode)}`" class="recent-item">
                <span class="recent-item__top">
                  <code class="recent-item__code">{{ r.runCode }}</code>
                  <StatusPill :tone="statusTone(r.status)" :icon="statusIcon(r.status)">{{ r.status }}</StatusPill>
                </span>
                <span class="recent-item__meta">
                  <span class="num">
                    {{ r.total == null ? '语句 —' : `总 ${r.total} · 成 ${r.applied ?? 0} · 败 ${r.failedSeq ? '#' + r.failedSeq : '—'} · 跳 ${r.skipped ?? 0}` }}
                  </span>
                  <span class="num">{{ fmtMs(r.durationMs) }}</span>
                </span>
                <span class="recent-item__time num">{{ fmtDateTime(r.createdAt) }}</span>
              </RouterLink>
            </li>
          </ul>
        </section>
      </aside>
    </div>
  </main>
</template>

<style scoped>
.entry {
  padding-bottom: var(--sp-18);
}

.shell {
  max-width: var(--shell-w);
  margin: 0 auto;
  padding-inline: var(--sp-6);
}

/* ---- Hero ---- */
.entry__hero {
  padding-top: var(--sp-12);
  padding-bottom: var(--sp-8);
  border-bottom: 1px solid var(--rule);
}

.entry__eyebrow {
  color: var(--accent);
  margin: 0 0 var(--sp-4);
}

.entry__title {
  font-family: var(--font-serif);
  font-weight: 500;
  font-size: clamp(28px, 4vw, 44px);
  line-height: 1.18;
  letter-spacing: 0.01em;
  color: var(--ink);
  margin: 0 0 var(--sp-4);
  text-wrap: balance;
}

.entry__lead {
  max-width: 640px;
  font-size: var(--fs-body-l);
  line-height: 1.8;
  color: var(--ink-2);
  margin: 0 0 var(--sp-6);
}

.entry__flow {
  display: flex;
  flex-wrap: wrap;
  gap: var(--sp-6);
  list-style: none;
  margin: 0;
  padding: 0;
  counter-reset: flow;
}

.entry__flow li {
  display: flex;
  align-items: baseline;
  gap: var(--sp-2);
  font-size: var(--fs-caption);
  color: var(--ink-3);
  letter-spacing: 0.02em;
}

.entry__flow .num {
  font-family: var(--font-mono);
  font-size: var(--fs-h2);
  font-weight: 500;
  color: var(--ink-index);
}

/* ---- 两栏 ---- */
.entry__grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 340px;
  gap: var(--sp-8);
  padding-top: var(--sp-8);
  align-items: start;
}

.entry__form {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: var(--sp-6);
}

.panel {
  background: var(--paper-raised);
  border: 1px solid var(--rule);
  border-radius: var(--r-lg);
  padding: var(--sp-6);
}

.panel__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--sp-4);
  margin-bottom: var(--sp-5);
}

.panel__head .eyebrow {
  margin: 0 0 6px;
}

.panel__title {
  font-family: var(--font-serif);
  font-weight: 500;
  font-size: var(--fs-h2);
  color: var(--ink);
  margin: 0;
}

.panel__tools {
  display: flex;
  gap: var(--sp-2);
  flex: none;
}

.field-label {
  display: block;
  font-size: var(--fs-caption);
  color: var(--ink-2);
  line-height: 1.7;
  margin-bottom: var(--sp-2);
}

.field-label code {
  font-family: var(--font-mono);
  font-size: 11.5px;
  background: var(--paper-sunken);
  padding: 1px 5px;
  border-radius: var(--r-xs);
}

.field-hint {
  margin: var(--sp-2) 0 0;
  font-size: var(--fs-caption);
  color: var(--ink-4);
  line-height: 1.6;
}

.sql-area {
  width: 100%;
  display: block;
  resize: vertical;
  min-height: 220px;
  padding: var(--sp-4);
  border: 1px solid var(--rule-strong);
  border-radius: var(--r-md);
  background: var(--code-bg);
  color: var(--code-ink);
  font-family: var(--font-mono);
  font-size: var(--fs-code);
  line-height: 1.75;
  tab-size: 2;
  caret-color: var(--code-accent);
}

.sql-area::placeholder {
  color: var(--code-muted);
}

.sql-area:focus-visible {
  outline: 2px solid var(--accent-line);
  outline-offset: 1px;
  border-color: var(--accent-line);
}

/* ---- 解析反馈 ---- */
.parse {
  margin-top: var(--sp-4);
  border: 1px solid var(--rule);
  border-left: 2px solid var(--ok-line);
  border-radius: var(--r-sm);
  background: var(--paper);
  padding: var(--sp-3) var(--sp-4);
  font-size: var(--fs-caption);
  color: var(--ink-2);
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.parse--empty {
  border-left-color: var(--rule-strong);
  color: var(--ink-4);
  flex-direction: row;
  align-items: center;
}

.parse--error {
  border-left-color: var(--fail-line);
  background: var(--fail-soft);
  color: var(--fail);
  flex-direction: row;
  align-items: center;
}

.parse__summary {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--sp-3);
}

.parse__count strong {
  font-family: var(--font-serif);
  font-size: 19px;
  color: var(--accent);
  padding-inline: 2px;
}

.parse__tables {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.parse__table {
  font-family: var(--font-mono);
  font-size: 11.5px;
  background: var(--paper-sunken);
  border: 1px solid var(--rule);
  border-radius: var(--r-xs);
  padding: 1px 7px;
  color: var(--ink-1);
}

.parse__none {
  color: var(--ink-4);
}

.parse__ignored {
  color: var(--ochre);
  background: var(--ochre-soft);
  border-radius: var(--r-pill);
  padding: 1px 9px;
  font-size: 11.5px;
}

.parse__note {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0;
  color: var(--ochre);
}

.parse__issues {
  list-style: none;
  margin: 2px 0 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.parse__issues li {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 8px;
  padding: 5px 8px;
  background: var(--paper-raised);
  border: 1px solid var(--rule);
  border-radius: var(--r-xs);
  line-height: 1.6;
}

.parse__issues code {
  font-family: var(--font-mono);
  font-size: 11px;
  color: var(--fail);
  background: var(--fail-soft);
  padding: 0 5px;
  border-radius: 3px;
}

.parse__line {
  margin-left: auto;
  color: var(--ink-4);
  font-size: 11px;
}

.parse__refreshing {
  margin: 0;
  color: var(--ink-4);
  font-size: 11.5px;
}

.parse__bar {
  width: 42px;
  height: 2px;
  background: var(--accent-line);
  animation: parse-slide 1.1s var(--ease-in-out) infinite;
  transform-origin: left;
}

@keyframes parse-slide {
  0% { transform: scaleX(0.2); opacity: 0.4; }
  50% { transform: scaleX(1); opacity: 1; }
  100% { transform: scaleX(0.2); opacity: 0.4; }
}

/* ---- 目标卡 ---- */
.target-card {
  border: 1px solid var(--rule);
  border-radius: var(--r-md);
  padding: var(--sp-4);
  margin-bottom: var(--sp-5);
  background: var(--paper);
}

.target-card--up {
  border-left: 3px solid var(--ok-line);
}

.target-card--down {
  border-left: 3px solid var(--fail-line);
  background: var(--fail-soft);
}

.target-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--sp-3);
  flex-wrap: wrap;
  margin-bottom: var(--sp-3);
}

.target-card__name {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-family: var(--font-mono);
  font-size: 14px;
  font-weight: 600;
  color: var(--ink);
}

.target-card__grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--sp-2) var(--sp-5);
  margin: 0 0 var(--sp-3);
}

.target-card__grid > div {
  min-width: 0;
}

.target-card__grid dt {
  font-size: 11px;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: var(--ink-4);
  margin-bottom: 2px;
}

.target-card__grid dd {
  margin: 0;
  font-size: var(--fs-caption);
  color: var(--ink-1);
  line-height: 1.6;
}

.target-card__mode,
.target-card__hash,
.target-card__error {
  grid-column: 1 / -1;
}

.target-card__error dd {
  color: var(--fail);
}

.target-card__loaderr {
  display: flex;
  gap: 8px;
  align-items: center;
  color: var(--fail);
  font-size: var(--fs-caption);
  margin: 0 0 var(--sp-2);
}

.target-card__note {
  margin: 0;
  padding-top: var(--sp-3);
  border-top: 1px dashed var(--rule);
  font-size: 11.5px;
  line-height: 1.6;
  color: var(--ink-4);
}

/* ---- 克隆方式 ---- */
.clone-group {
  border: 0;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: var(--sp-2);
}

.clone-option {
  display: grid;
  grid-template-columns: 18px 1fr;
  gap: var(--sp-3);
  align-items: start;
  padding: var(--sp-3) var(--sp-4);
  border: 1px solid var(--rule);
  border-radius: var(--r-md);
  background: var(--paper);
  cursor: pointer;
  transition:
    border-color var(--d-fast) var(--ease-out),
    background-color var(--d-fast) var(--ease-out);
}

.clone-option:hover {
  border-color: var(--rule-strong);
  background: var(--paper-raised);
}

.clone-option--checked {
  border-color: var(--accent-line);
  background: var(--accent-soft);
  box-shadow: inset 0 0 0 1px var(--accent-line);
}

.clone-option input {
  margin: 3px 0 0;
  accent-color: var(--accent);
  width: 15px;
  height: 15px;
}

.clone-option__body {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.clone-option__label {
  font-size: var(--fs-body);
  font-weight: 600;
  color: var(--ink);
}

.clone-option__detail {
  font-size: var(--fs-caption);
  line-height: 1.6;
  color: var(--ink-3);
}

/* ---- 高级参数 ---- */
.panel--advanced {
  padding: 0;
  overflow: hidden;
}

.panel--advanced details {
  padding: var(--sp-5) var(--sp-6);
}

.panel__title--summary {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  list-style: none;
  font-size: var(--fs-h3);
  user-select: none;
}

.panel__title--summary::-webkit-details-marker {
  display: none;
}

.panel__title--summary .icon {
  color: var(--ink-3);
  transition: transform var(--d-fast) var(--ease-out);
}

.panel--advanced details[open] .panel__title--summary .icon {
  transform: rotate(45deg);
}

.adv-grid {
  display: grid;
  grid-template-columns: 1fr 130px;
  gap: var(--sp-4);
  margin-top: var(--sp-5);
}

.adv-field {
  min-width: 0;
}

.adv-field:first-child {
  grid-column: 1 / -1;
}

.text-input {
  width: 100%;
  padding: 9px 12px;
  border: 1px solid var(--rule-strong);
  border-radius: var(--r-sm);
  background: var(--paper);
  color: var(--ink);
  font-size: var(--fs-body);
  font-family: var(--font-sans);
}

.text-input[spellcheck='false'] {
  font-family: var(--font-mono);
  font-size: var(--fs-code);
}

.text-input:focus-visible {
  outline: 2px solid var(--accent-line);
  outline-offset: 1px;
  border-color: var(--accent-line);
}

/* ---- 提交条 ---- */
.entry__submit-err {
  margin: 0;
}

.entry__submitbar {
  display: flex;
  flex-direction: column;
  gap: var(--sp-3);
}

.entry__submit {
  align-self: flex-start;
  padding: 13px 30px;
  font-size: 15px;
  letter-spacing: 0.02em;
}

.entry__submit:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.entry__submit-note {
  display: flex;
  gap: 8px;
  align-items: flex-start;
  margin: 0;
  max-width: 680px;
  font-size: var(--fs-caption);
  line-height: 1.7;
  color: var(--ink-4);
}

.entry__submit-note .icon {
  flex: none;
  margin-top: 2px;
}

/* ---- 侧栏 ---- */
.entry__side {
  position: sticky;
  top: calc(var(--header-h) + var(--sp-6));
  display: flex;
  flex-direction: column;
  gap: var(--sp-6);
}

.side-block {
  border-top: 2px solid var(--ink);
  padding-top: var(--sp-4);
}

.side-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--sp-3);
  margin-bottom: var(--sp-4);
}

.side-block .eyebrow,
.side-head .eyebrow {
  margin: 0 0 6px;
  color: var(--ink-4);
}

.side-title {
  font-family: var(--font-serif);
  font-weight: 500;
  font-size: var(--fs-h3);
  margin: 0;
  color: var(--ink);
}

.honest-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: var(--sp-3);
}

.honest-list li {
  display: grid;
  grid-template-columns: 16px 1fr;
  gap: 9px;
  font-size: var(--fs-caption);
  line-height: 1.7;
  color: var(--ink-2);
}

.honest-list .icon {
  margin-top: 3px;
  color: var(--ok);
}

.honest-list code {
  font-family: var(--font-mono);
  font-size: 11px;
  background: var(--paper-sunken);
  padding: 0 4px;
  border-radius: 3px;
}

.recent-empty {
  font-size: var(--fs-caption);
  color: var(--ink-4);
  line-height: 1.7;
  margin: 0;
  padding: var(--sp-4);
  border: 1px dashed var(--rule-strong);
  border-radius: var(--r-sm);
}

.recent-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: var(--sp-2);
}

.recent-item {
  display: flex;
  flex-direction: column;
  gap: 5px;
  padding: var(--sp-3) var(--sp-4);
  border: 1px solid var(--rule);
  border-radius: var(--r-md);
  background: var(--paper-raised);
  color: var(--ink-1);
  transition:
    border-color var(--d-fast) var(--ease-out),
    background-color var(--d-fast) var(--ease-out),
    transform var(--d-fast) var(--ease-out);
}

.recent-item:hover {
  border-color: var(--accent-line);
  background: var(--paper);
  transform: translateY(-1px);
}

.recent-item__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--sp-2);
}

.recent-item__code {
  font-family: var(--font-mono);
  font-size: 12px;
  font-weight: 600;
  color: var(--accent);
}

.recent-item__meta {
  display: flex;
  justify-content: space-between;
  gap: var(--sp-3);
  font-size: 11.5px;
  color: var(--ink-2);
}

.recent-item__time {
  font-size: 11px;
  color: var(--ink-4);
}

/* ---- 响应式 ---- */
@media (max-width: 1020px) {
  .entry__grid {
    grid-template-columns: minmax(0, 1fr);
    gap: var(--sp-8);
  }

  .entry__side {
    position: static;
  }
}

@media (max-width: 560px) {
  .shell {
    padding-inline: var(--sp-4);
  }

  .entry__hero {
    padding-top: var(--sp-8);
  }

  .panel {
    padding: var(--sp-5) var(--sp-4);
  }

  .panel__head {
    flex-direction: column;
  }

  .target-card__grid {
    grid-template-columns: 1fr;
  }

  .adv-grid {
    grid-template-columns: 1fr;
  }

  .adv-field:first-child {
    grid-column: auto;
  }

  .entry__submit {
    width: 100%;
  }
}

@media (prefers-reduced-motion: reduce) {
  .parse__bar {
    animation: none;
  }

  .recent-item:hover {
    transform: none;
  }
}
</style>
