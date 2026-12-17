/* DB Rehearsal VS-1 前端：原生 JS + History 路由（/ 与 /runs/{code}），无构建步骤。 */
'use strict';

const FIXTURE_SQL = [
  "ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';",
  "ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';",
  'CREATE TABLE slice_should_skip (id INT PRIMARY KEY);',
].join('\n');

const TERMINAL = new Set(['SUCCEEDED', 'FAILED', 'TIMEOUT']);
let pollTimer = null;

const $ = (id) => document.getElementById(id);
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => (
  { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const fmtBytes = (n) => (n == null ? '—' : n >= 1048576 ? (n / 1048576).toFixed(1) + ' MB'
  : n >= 1024 ? (n / 1024).toFixed(1) + ' KB' : n + ' B');
const fmtMs = (n) => (n == null ? '—' : n >= 1000 ? (n / 1000).toFixed(2) + ' s' : n + ' ms');

async function api(path, options) {
  const res = await fetch(path, {
    headers: { 'Content-Type': 'application/json' },
    ...options,
  });
  const text = await res.text();
  let body = null;
  try { body = text ? JSON.parse(text) : null; } catch { body = { raw: text }; }
  if (!res.ok) {
    throw new Error(body && body.message ? body.message : `HTTP ${res.status}`);
  }
  return body;
}

/* ---------------- 路由 ---------------- */

function route() {
  clearInterval(pollTimer);
  const m = location.pathname.match(/^\/runs\/([A-Za-z0-9_-]+)\/?$/);
  if (m) {
    $('view-home').classList.add('hidden');
    $('view-run').classList.remove('hidden');
    mountRun(m[1]);
  } else {
    $('view-run').classList.add('hidden');
    $('view-home').classList.remove('hidden');
    mountHome();
  }
}
window.addEventListener('popstate', route);

/* ---------------- 首页 ---------------- */

let previewTimer = null;

function mountHome() {
  const ta = $('sql-input');
  if (!ta.value) ta.value = FIXTURE_SQL;
  refreshTargetBar();
  refreshRecent();
  schedulePreview();

  ta.oninput = () => schedulePreview();
  $('submit-btn').onclick = submitRun;
}

async function refreshTargetBar() {
  const bar = $('target-bar');
  try {
    const t = await api('/api/target');
    if (t.reachable) {
      bar.innerHTML = `目标 <b>${esc(t.name)}</b> `
        + `<span class="ok">● 已连接</span> ${esc(t.mysqlVersion)}`
        + ` · schema=${esc(t.defaultSchema)}`
        + ` · 实例基线=<span title="${esc(t.baselineHash || '')}">${esc(t.baselineHash || 'UNAVAILABLE')}</span>`
        + ` · sql_mode=${esc(t.sqlMode || '')}`;
      if (!$('sqlmode-input').value) $('sqlmode-input').placeholder = t.sqlMode || '默认取目标全局值';
    } else {
      bar.innerHTML = `目标 <b>${esc(t.name)}</b> <span class="bad">● 不可达</span> — ${esc(t.error || '')}`;
    }
  } catch (e) {
    bar.innerHTML = `<span class="bad">目标探测失败: ${esc(e.message)}</span>`;
  }
}

function schedulePreview() {
  clearTimeout(previewTimer);
  previewTimer = setTimeout(runPreview, 300);
}

async function runPreview() {
  const box = $('parse-preview');
  const sql = $('sql-input').value;
  if (!sql.trim()) { box.textContent = '等待输入…'; return; }
  try {
    const p = await api('/api/parse-preview', { method: 'POST', body: JSON.stringify({ sql }) });
    const issues = []
      .concat(p.globalIssues || [])
      .concat((p.statements || []).flatMap((s) => s.issues || []));
    const issueHtml = issues.length
      ? `<div class="warn-note">解析提示 ${issues.length} 条：`
        + issues.map((i) => `[${esc(i.code)}] ${esc(i.message)}${i.line ? '（L' + i.line + '）' : ''}`).join('；')
        + '</div>' : '';
    const ignored = p.ignoredStatements && p.ignoredStatements.length
      ? `<div class="muted">忽略非 DDL：${p.ignoredStatements.length} 条（SET sql_mode 等不参与执行）</div>` : '';
    box.innerHTML = `识别到 <b>${p.statementCount}</b> 条变更 · 作用表 ${
      (p.tables || []).map(esc).join(', ') || '—'}${
      p.sameTableNote ? ` · <span class="warn-note">${esc(p.sameTableNote)}</span>` : ''}${issueHtml}${ignored}`;
  } catch (e) {
    box.innerHTML = `<span class="bad">预览失败: ${esc(e.message)}</span>`;
  }
}

async function submitRun() {
  const btn = $('submit-btn');
  const err = $('submit-error');
  err.textContent = '';
  btn.disabled = true;
  try {
    const payload = {
      sql: $('sql-input').value,
      title: null,
      seed: Number($('seed-input').value || 42),
      sqlMode: $('sqlmode-input').value.trim() || null,
      declaredSchemaHash: $('hash-input').value.trim() || null,
    };
    const r = await api('/api/runs', { method: 'POST', body: JSON.stringify(payload) });
    history.pushState({}, '', '/runs/' + encodeURIComponent(r.runCode));
    route();
  } catch (e) {
    err.textContent = '提交失败：' + e.message;
    btn.disabled = false;
  }
}

async function refreshRecent() {
  const body = $('recent-body');
  try {
    const rows = await api('/api/runs');
    if (!rows.length) {
      body.innerHTML = '<tr><td colspan="7" class="muted">还没有运行记录，粘贴 SQL 开始第一次预演。</td></tr>';
      return;
    }
    body.innerHTML = rows.map((r) => {
      const batch = r.total == null ? '—'
        : `总${r.total} / 成${r.applied ?? 0} / 败${r.failedSeq ? '#' + r.failedSeq : '—'} / 跳${r.skipped ?? 0}`;
      return `<tr>
        <td><a href="/runs/${encodeURIComponent(r.runCode)}">${esc(r.runCode)}</a></td>
        <td><span class="status-pill ${esc(r.status)}">${esc(r.status)}</span></td>
        <td>${esc(r.conclusionLevel || '—')}</td>
        <td>${esc(r.verdictStatus || '—')}</td>
        <td class="mono">${batch}</td>
        <td class="mono">${fmtMs(r.durationMs)}</td>
        <td class="mono muted">${esc((r.createdAt || '').replace('T', ' ').slice(0, 19))}</td>
      </tr>`;
    }).join('');
  } catch (e) {
    body.innerHTML = `<tr><td colspan="7" class="error-text">加载失败: ${esc(e.message)}</td></tr>`;
  }
}

/* ---------------- 报告页 ---------------- */

function mountRun(code) {
  $('run-title').textContent = code;
  pollOnce(code);
  pollTimer = setInterval(() => pollOnce(code), 1000);
}

async function pollOnce(code) {
  let view;
  try {
    view = await api('/api/runs/' + encodeURIComponent(code));
  } catch (e) {
    $('run-fatal').classList.remove('hidden');
    $('run-fatal').textContent = '加载运行失败：' + e.message;
    clearInterval(pollTimer);
    return;
  }
  renderView(view);
  if (TERMINAL.has(view.status)) clearInterval(pollTimer);
}

function renderView(v) {
  const pill = $('run-status-pill');
  pill.textContent = v.status + (v.currentStage ? ' · ' + v.currentStage : '');
  pill.className = 'status-pill ' + esc(v.status);

  const queued = $('run-queued');
  if (v.status === 'QUEUED') {
    queued.classList.remove('hidden');
    queued.textContent = v.queuedReason || '排队中…';
  } else queued.classList.add('hidden');

  const fatal = $('run-fatal');
  if (v.errorCode && (v.status === 'FAILED' || !v.report)) {
    fatal.classList.remove('hidden');
    fatal.textContent = `[${v.errorCode}] ${v.errorMessage || ''}`;
  } else fatal.classList.add('hidden');

  renderStageTrack(v.stageTrack || [], v.status, v.currentStage);

  const r = v.report;
  if (!r) {
    $('env-line').innerHTML = '<span class="muted">报告生成后在此展示完整证据…</span>';
    $('banner').classList.add('hidden');
    $('batch-line').classList.add('hidden');
    $('statement-list').innerHTML = '';
    $('fingerprint-line').textContent = '';
    return;
  }
  renderReport(r);
}

function renderStageTrack(track, status, currentStage) {
  const box = $('stage-track');
  if (!track.length) {
    box.innerHTML = `<div class="stage running"><div class="s-label">${esc(currentStage || '初始化')}</div>
      <div class="s-ms">…</div><div class="s-status">${esc(status)}</div></div>`;
    return;
  }
  box.innerHTML = track.map((s) => `
    <div class="stage ${esc(s.status)}">
      <div class="s-label">${esc(s.label)}</div>
      <div class="s-ms">${fmtMs(s.durationMs)}</div>
      <div class="s-status">${esc(s.status)}</div>
    </div>`).join('')
    + (!TERMINAL.has(status)
      ? `<div class="stage running"><div class="s-label">${esc(currentStage || '执行中')}</div>
         <div class="s-ms">…</div><div class="s-status">RUNNING</div></div>` : '');
}

function renderReport(r) {
  const cs = r.changeSet || {};
  const env = r.environment || {};
  const clone = r.clone || {};
  const drift = r.drift || {};

  $('env-line').innerHTML = [
    `<b>${esc(cs.targetRef || '')}</b>`,
    `${esc(env.mysqlVersion || '')} ${esc(env.versionComment || '')}`,
    `sql_mode=<b>${esc(cs.sqlMode || '')}</b>`,
    `seed=${cs.seed ?? ''}`,
    `基线=<span title="${esc(cs.baselineSchemaHash || '')}">${esc(shortHash(cs.baselineSchemaHash))}</span>`,
    drift.detected ? `<span style="color:var(--warn)">漂移: ${esc(drift.note || '')}</span>`
      : `<span style="color:var(--ok)">${esc(drift.note || '基线一致')}</span>`,
    `buffer_pool=${fmtBytes(env.bufferPoolBytes)}`,
    `clone=${esc(clone.mode || '')} ${(clone.rowsCloned || 0).toLocaleString()} 行`,
  ].join(' · ');

  const banner = $('banner');
  if (r.batch && r.batch.warning) {
    banner.classList.remove('hidden', 'all-good');
    banner.textContent = r.batch.warning;
  } else if (r.batch) {
    banner.classList.remove('hidden');
    banner.classList.add('all-good');
    banner.textContent = `全部 ${r.batch.total} 条语句在克隆实例执行成功；仍需按变更流程评估生产风险。`;
  } else banner.classList.add('hidden');

  const bl = $('batch-line');
  if (r.batch) {
    bl.classList.remove('hidden');
    const b = r.batch;
    // AC-1 批次区逐字：总计 3 · 已生效 1 · 失败 #2 · 跳过 1（stopOnFailure 在 JSON 中保留，不污染验收文案）
    bl.textContent = `总计 ${b.total} · 已生效 ${b.applied} · 失败 ${b.failedSeq ? '#' + b.failedSeq : '无'} · 跳过 ${b.skipped}`;
  } else bl.classList.add('hidden');

  $('statement-list').innerHTML = (r.statements || []).map(renderStatement).join('');

  const fp = r.fingerprint || {};
  $('fingerprint-line').innerHTML = `fingerprint=<b>${esc(fp.sha256 || '')}</b><br>复现：<code>${esc(fp.reproduceCommand || '')}</code>`;
  $('copy-md-btn').onclick = async () => {
    await navigator.clipboard.writeText(r.markdown || '');
    $('copy-ok').textContent = '已复制';
    setTimeout(() => { $('copy-ok').textContent = ''; }, 1500);
  };
  $('download-md-btn').onclick = () => {
    const blob = new Blob([r.markdown || ''], { type: 'text/markdown;charset=utf-8' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = r.runCode + '.md';
    a.click();
    URL.revokeObjectURL(a.href);
  };
}

function shortHash(h) { return h ? h.slice(0, 12) : '—'; }

function renderStatement(s) {
  const ex = s.execution || {};
  const rc = s.reconstruction || {};
  const tid = rc.tableId || {};
  const bin = s.binlog || {};
  const rev = s.reversibility || {};
  const pre = s.staticPrecheck || {};
  const status = ex.status || 'PENDING';

  const big = status === 'APPLIED'
    ? `<div class="stmt-bignum applied">${fmtMs(ex.elapsedClientMs)}</div>`
    : status === 'FAILED'
      ? `<div class="stmt-bignum failed">FAILED #${esc(ex.errno)} <span style="font-size:12px">${esc(ex.sqlstate || '')}</span></div>`
      : `<div class="stmt-bignum skipped">SKIPPED${s.seq ? ' · 首败即停未执行' : ''}</div>`;

  const rebuiltClass = rc.rebuilt === 'NO' ? 'no' : rc.rebuilt === 'YES' ? 'yes' : 'unknown';
  const metrics = `
    <div class="metric"><div class="m-label">rebuilt</div><div class="m-value ${rebuiltClass}">${esc(rc.rebuilt || 'UNKNOWN')}</div></div>
    <div class="metric"><div class="m-label">actual algorithm</div><div class="m-value">${esc(rc.actualAlgorithm || '—')}</div></div>
    <div class="metric"><div class="m-label">判决状态</div><div class="m-value">${esc(rc.judgementStatus || '—')}</div></div>
    <div class="metric"><div class="m-label">binlog DDL 字节</div><div class="m-value">${bin.ddlSelfBytes == null ? '—' : esc(bin.ddlSelfBytes)}</div></div>`;

  const reasons = (rc.unavailableReasons || []).map((x) =>
    `<li><code>${esc(x.code)}</code> ${esc(x.message)}${x.evidenceRef ? ' <span class="muted">[' + esc(x.evidenceRef) + ']</span>' : ''}</li>`
  ).join('');

  const stages = (rc.stageEvents || []);
  const stageHtml = stages.length
    ? `<h4>performance_schema stage 事件（H4 证据）</h4><pre>${esc(stages.join('\n'))}</pre>`
    : '<h4>stage 事件</h4><div class="muted">无（未观察到 copy / log apply table）</div>';

  const probe = rc.probe || {};
  const probeRow = (name, p) => p ? `<tr><td>${name}</td><td>${p.supported === true ? '✅ supported' : p.supported === false ? '❌ unsupported' : '—'}</td>
      <td>${p.errno == null ? '' : '#' + p.errno}</td><td>${esc(p.message || '')}</td></tr>` : '';
  const probeHtml = (probe.instant || probe.inplaceLockNone || probe.copy) ? `
    <h4>影子表探测阶梯（H3，INSTANT 不带 LOCK）</h4>
    <table class="ev-table"><thead><tr><th>级别</th><th>结论</th><th>errno</th><th>message</th></tr></thead>
    <tbody>${probeRow('INSTANT', probe.instant)}${probeRow('INPLACE/LOCK=NONE', probe.inplaceLockNone)}${probeRow('COPY', probe.copy)}</tbody></table>` : '';

  const errHtml = ex.errorMessageRaw ? `<h4>MySQL 错误原文（逐字留证）</h4><pre>${esc(ex.errorMessageRaw)}</pre>` : '';
  const tidHtml = (tid.before || tid.after) ? `
    <h4>TABLE_ID（H1 分区聚合）</h4>
    <pre>before: ${esc(tid.before || '—')}\nafter : ${esc(tid.after || '—')}${tid.aggregatedPartitions ? '\n(分区表：已按 PARTITIONS 聚合全部子分区 ID)' : ''}</pre>` : '';
  const binHtml = (bin.positionBefore || bin.positionAfter) ? `
    <h4>binlog 位点</h4>
    <pre>${esc(bin.positionBefore || '—')} → ${esc(bin.positionAfter || '—')}
ddlSelfBytes=${bin.ddlSelfBytes == null ? 'null' : bin.ddlSelfBytes} · concurrentDmlBytes=${bin.concurrentDmlBytes == null ? 'null（VS-1 无并发负载）' : bin.concurrentDmlBytes}</pre>` : '';
  const revHtml = `
    <h4>可逆性</h4>
    <div>class=<code>${esc(rev.clazz || '—')}</code> reversible=${rev.reversible == null ? 'null' : rev.reversible}
    ${rev.truncatedRowsEstimate != null ? ` truncate 估计行数=${rev.truncatedRowsEstimate}` : ''}</div>
    ${rev.truncationProbeSql ? `<pre>${esc(rev.truncationProbeSql)}</pre>` : ''}
    ${(rev.warnings || []).length ? `<ul>${rev.warnings.map((w) => `<li>${esc(w)}</li>`).join('')}</ul>` : ''}`;
  const preHtml = `
    <h4>静态预检（规则 ${esc(pre.ruleVersion || '')}）</h4>
    <div>expectedAlgorithm=<code>${esc(pre.expectedAlgorithm || '—')}</code> matchObserved=${pre.matchObserved == null ? 'null' : pre.matchObserved}</div>`;
  const parseIssues = (s.parse && s.parse.issues || []);
  const parseHtml = parseIssues.length
    ? `<h4>解析问题</h4><ul>${parseIssues.map((i) => `<li><code>${esc(i.code)}</code> ${esc(i.message)}</li>`).join('')}</ul>` : '';

  return `
  <article class="stmt-card s-${esc(status)}">
    <div class="stmt-top">
      <span class="stmt-seq">#${s.seq}</span>
      <span class="stmt-status ${esc(status)}">${esc(status)}</span>
      <span class="stmt-type">${esc(s.ddlType || '')} · ${esc((s.object && (s.object.schema || '') + '.' + (s.object.name || '')) || '')}</span>
      <span class="stmt-type">耗时 ${fmtMs(ex.elapsedClientMs)} · lock_wait_timeout=${ex.lockWaitTimeoutS ?? 5}s</span>
    </div>
    <div class="stmt-sql">${esc(s.rawSql)}</div>
    ${big}
    <div class="metric-grid">${metrics}</div>
    <details class="evidence">
      <summary>证据抽屉：错误原文 / TABLE_ID / stage / 探测 / binlog / 可逆性（${reasons ? reasons.split('</li>').length - 1 + ' 条不可用原因' : '无不可用原因'}）</summary>
      <div class="evidence-body">
        ${reasons ? `<h4>判决不可用原因（证据缺失禁止落 NO）</h4><ul>${reasons}</ul>` : ''}
        ${errHtml}${tidHtml}${stageHtml}${probeHtml}${binHtml}${revHtml}${preHtml}${parseHtml}
      </div>
    </details>
  </article>`;
}

route();
