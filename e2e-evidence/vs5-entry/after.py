# -*- coding: utf-8 -*-
"""VS-5 改后证据：真实链路 Playwright 录制（最终版，随 VS-5 代码复跑）。

桌面 1440 主上下文全程 webm 录像：
  1. 新 Vue 入口页：3 条示例切分计数、目标卡 REACHABLE、克隆单选项交互、清空校验态；
  2. 真实提交 -> /runs/{code}，截诚实等待态（秒表走秒、ladder、无百分比）；
  3. 轮询至报告，保存最终 GET /api/runs/{code} 原始 JSON、报告截图（含全页）；
  4. 校验无 QPS_IMPACT 的真实 run 不再误显「两个时间口径」硬编码提示；
  5. fixture 确定性验收：该提示在负载快照中按真实字段渲染；03 节三个折叠日志块
     折叠时 details 盒高≈summary 高（深色块不绘制），展开后 .evidence__body <=420px 内滚。
移动 390 上下文：入口、同一 run 的等待态、报告态 + 横向溢出检查（只读，不产生第二次提交）。

用法：python after.py
产物：after/screenshots/*.png、after/*.json、videos/*.webm
"""
import json
import re
import sys
import time
from pathlib import Path

from playwright.sync_api import sync_playwright

HERE = Path(__file__).parent
OUT = HERE / "after"
SHOTS = OUT / "screenshots"
VIDEOS = HERE / "videos"
SHOTS.mkdir(parents=True, exist_ok=True)
VIDEOS.mkdir(parents=True, exist_ok=True)

BASE = "http://localhost:18080"

console_errors = []
checks = {
    "entry_count_3": False,
    "target_reachable": False,
    "clone_radio_toggles": False,
    "empty_submit_disabled": False,
    "reached_run_route": False,
    "waiting_seen": False,
    "waiting_clock_changed": False,
    "waiting_has_no_percent": False,
    "reached_report": False,
    "real_timescope_hidden": False,
    "fixture_three_collapsed": False,
    "fixture_collapsed_compact": False,
    "fixture_rawlog_scroll": False,
    "fixture_timescope_bound": False,
    "mobile_no_h_overflow": False,
}
samples = []
log_metrics = {"collapsed": [], "opened": {}}
result = {"runCode": None, "realRun": None, "fatal": None}


def shot(page, name, full_page=False):
    try:
        page.screenshot(path=str(SHOTS / name), full_page=full_page)
    except Exception as e:  # 截图失败不应吞掉后续证据
        console_errors.append(f"[screenshot:{name}] {e}")


with sync_playwright() as pw:
    browser = pw.chromium.launch(headless=True)

    # ============ 桌面主上下文（录像） ============
    ctx = browser.new_context(
        viewport={"width": 1440, "height": 900},
        locale="zh-CN",
        base_url=BASE,
        record_video_dir=str(VIDEOS),
        record_video_size={"width": 1440, "height": 900},
    )
    page = ctx.new_page()
    page.on(
        "console",
        lambda m: console_errors.append(f"[desktop] console.{m.type}: {m.text}")
        if m.type == "error"
        else None,
    )
    page.on("pageerror", lambda e: console_errors.append(f"[desktop] pageerror: {e}"))

    # ============ 移动 390 上下文（先开，等待窗口内复用同一 run） ============
    mctx = browser.new_context(
        viewport={"width": 390, "height": 844}, locale="zh-CN", base_url=BASE, is_mobile=True
    )
    mp = mctx.new_page()
    mp.on(
        "console",
        lambda m: console_errors.append(f"[mobile] console.{m.type}: {m.text}")
        if m.type == "error"
        else None,
    )
    mp.on("pageerror", lambda e: console_errors.append(f"[mobile] pageerror: {e}"))

    run_code = None
    try:
        # ---- 1. 入口页 ----
        page.goto("/", wait_until="domcontentloaded")
        page.wait_for_selector("#sql-input", timeout=15000)
        page.wait_for_function(
            "document.querySelector('#parse-status .parse__count strong')?.textContent.trim() === '3'",
            timeout=15000,
        )
        checks["entry_count_3"] = True
        page.wait_for_function(
            "document.querySelector('.target-card')?.classList.contains('target-card--up') === true",
            timeout=15000,
        )
        checks["target_reachable"] = True
        page.wait_for_timeout(1200)  # 最近运行列表 / 字体稳定
        shot(page, "entry-1440-top.png")
        shot(page, "entry-1440-full.png", full_page=True)

        entry_facts = page.evaluate(
            """() => ({
                count: document.querySelector('#parse-status .parse__count strong')?.textContent.trim(),
                parseText: document.querySelector('#parse-status')?.innerText.replace(/\\s+/g,' ').slice(0,400),
                target: document.querySelector('.target-card__head')?.innerText.replace(/\\s+/g,' ').trim(),
                targetGrid: document.querySelector('.target-card__grid')?.innerText.replace(/\\s+/g,' ').slice(0,500),
                radios: [...document.querySelectorAll('input[name=cloneMethod]')].map(r => ({value:r.value, checked:r.checked})),
                recentRows: document.querySelectorAll('.entry__side table tbody tr, .recent-list li').length,
                title: document.title
            })"""
        )
        result["entryFacts"] = entry_facts

        # 移动端入口（与桌面同一批预填数据）
        mp.goto("/", wait_until="domcontentloaded")
        mp.wait_for_selector("#sql-input", timeout=15000)
        mp.wait_for_function(
            "document.querySelector('#parse-status .parse__count strong')?.textContent.trim() === '3'",
            timeout=15000,
        )
        mp.wait_for_timeout(1000)
        shot(mp, "entry-390-top.png")
        overflow_entry = mp.evaluate(
            "({sw: document.documentElement.scrollWidth, iw: window.innerWidth})"
        )
        result["mobileEntryOverflow"] = overflow_entry

        # 克隆方式交互：点 CLONE 再点回默认
        page.locator(".clone-group").scroll_into_view_if_needed()
        page.get_by_text("强制物理克隆 CLONE", exact=False).first.click()
        page.wait_for_timeout(200)
        if page.evaluate("document.querySelector('input[value=CLONE]')?.checked === true"):
            checks["clone_radio_toggles"] = True
        shot(page, "entry-target-clone.png")
        page.get_by_text("跟随服务端默认", exact=False).first.click()
        page.wait_for_timeout(150)

        # 清空 -> 校验反馈（空态提示 + 提交按钮禁用，各截一张）
        page.get_by_role("button", name="清空").click()
        page.wait_for_selector("#parse-status.parse--empty", timeout=5000)
        page.wait_for_timeout(200)
        page.locator("#parse-status").scroll_into_view_if_needed()
        shot(page, "entry-validation-hint.png")
        disabled = page.evaluate("document.querySelector('.entry__submit')?.disabled === true")
        checks["empty_submit_disabled"] = disabled
        page.locator(".entry__submitbar").scroll_into_view_if_needed()
        shot(page, "entry-validation-empty.png")
        page.get_by_role("button", name="填入示例").click()
        page.wait_for_function(
            "document.querySelector('#parse-status .parse__count strong')?.textContent.trim() === '3'",
            timeout=10000,
        )

        # ---- 2. 真实提交 ----
        page.locator(".entry__submitbar").scroll_into_view_if_needed()
        page.wait_for_timeout(200)
        with page.expect_navigation(url=re.compile(r"/runs/"), timeout=30000):
            page.locator(".entry__submit").click()
        checks["reached_run_route"] = True
        run_code = page.url.rstrip("/").split("/runs/")[-1].split("?")[0]
        result["runCode"] = run_code

        page.wait_for_selector(".rp", timeout=10000)
        checks["waiting_seen"] = True
        shot(page, "waiting-01.png")

        # 移动上下文抢在运行中打开同一 run，截真实等待态
        try:
            mp.goto(f"/runs/{run_code}", wait_until="domcontentloaded")
            mp.wait_for_selector(".rp", timeout=10000)
            mp.wait_for_timeout(1500)
            shot(mp, "waiting-390.png")
            result["mobileWaitingOverflow"] = mp.evaluate(
                "({sw: document.documentElement.scrollWidth, iw: window.innerWidth})"
            )
        except Exception as e:
            console_errors.append(f"[mobile-waiting] {type(e).__name__}: {e}")

        # ---- 3. 桌面轮询等待态：采样真实 DOM，截若干张，直到报告/终态错误 ----
        deadline = time.time() + 200
        clock_values = []
        shot_indices = {2: "waiting-02.png", 5: "waiting-05.png", 10: "waiting-10.png"}
        terminal_kind = None
        while time.time() < deadline:
            page.wait_for_timeout(1000)
            state = page.evaluate(
                """() => {
                    const rp = document.querySelector('.rp');
                    return {
                        rp: !!rp,
                        clock: document.querySelector('.rp__elapsed-clock')?.textContent.trim() || null,
                        badges: document.querySelector('.rp__badges')?.innerText.replace(/\\s+/g,' ').trim() || null,
                        ladder: [...document.querySelectorAll('.ladder__item')].map(li =>
                            (li.className.match(/ladder__item--(\\w+)/) || [])[1] || null),
                        rpHasPercent: rp ? /\\d+(\\.\\d+)?%/.test(rp.innerText) : null,
                        report: !!document.querySelector('.report-hero'),
                        secImpact: !!document.querySelector('#sec-impact'),
                        stateCard: !!document.querySelector('.state-card'),
                        url: location.pathname
                    };
                }"""
            )
            samples.append(state)
            if state.get("clock"):
                clock_values.append(state["clock"])
            idx = len(samples)
            if idx in shot_indices and state.get("rp"):
                shot(page, shot_indices[idx])
            if state["report"] or state["secImpact"]:
                terminal_kind = "report"
                break
            if state["stateCard"]:
                terminal_kind = "state-card"
                shot(page, "report-terminal-error.png")
                break

        if len(set(clock_values)) >= 2:
            checks["waiting_clock_changed"] = True
        rp_percent_values = [s.get("rpHasPercent") for s in samples if s.get("rp")]
        if rp_percent_values and not any(rp_percent_values):
            checks["waiting_has_no_percent"] = True
        result["terminalKind"] = terminal_kind
        result["waitingSampleCount"] = len(samples)
        result["clockFirst"] = clock_values[0] if clock_values else None
        result["clockLast"] = clock_values[-1] if clock_values else None

        # 最终权威 JSON
        if run_code:
            api = page.request.get(f"/api/runs/{run_code}")
            result["finalStatusHttp"] = api.status
            if api.ok:
                result["realRun"] = api.json()
                (OUT / "real-run.json").write_text(
                    json.dumps(result["realRun"], ensure_ascii=False, indent=2), encoding="utf-8"
                )

        if terminal_kind == "report":
            checks["reached_report"] = True
            page.wait_for_selector("#sec-impact", timeout=15000)
            page.wait_for_timeout(2000)  # 字体/图表渲染稳定
            page.evaluate("window.scrollTo(0,0)")
            page.wait_for_timeout(500)
            shot(page, "report-hero.png")
            shot(page, "report-full.png", full_page=True)

            # 真实无负载 run：硬编码时间口径提示必须不存在
            result["realTimeScopeCalloutCount"] = page.locator(
                ".callout", has_text="两个时间口径不要混读"
            ).count()
            if result["realTimeScopeCalloutCount"] == 0:
                checks["real_timescope_hidden"] = True

            page.locator("#sec-impact").scroll_into_view_if_needed()
            page.wait_for_timeout(800)
            shot(page, "report-sec03-real.png")
            result["realLogStackCount"] = page.locator(
                "#sec-impact .log-stack details.log-collapse"
            ).count()

            # 移动报告态（同一 run，此刻已终态）
            try:
                mp.goto(f"/runs/{run_code}", wait_until="domcontentloaded")
                mp.wait_for_selector(".report-hero", timeout=15000)
                mp.wait_for_timeout(1200)
                shot(mp, "report-390.png")
                result["mobileReportOverflow"] = mp.evaluate(
                    "({sw: document.documentElement.scrollWidth, iw: window.innerWidth})"
                )
                mo = result["mobileReportOverflow"]
                if (
                    overflow_entry["sw"] <= overflow_entry["iw"] + 1
                    and result.get("mobileWaitingOverflow", {}).get("sw", 390) <= 391
                    and mo["sw"] <= mo["iw"] + 1
                ):
                    checks["mobile_no_h_overflow"] = True
            except Exception as e:
                console_errors.append(f"[mobile-report] {type(e).__name__}: {e}")
        else:
            # 未到报告也至少结算入口移动溢出
            if overflow_entry["sw"] <= overflow_entry["iw"] + 1:
                checks["mobile_no_h_overflow"] = True

        mctx.close()

        # ---- 4. fixture：03 节折叠日志块确定性几何验收 + 时间口径绑定 ----
        page.goto("/runs/RH-20261217-0020?fixture=1", wait_until="domcontentloaded")
        page.wait_for_selector("#sec-impact .log-stack details.log-collapse", timeout=20000)
        page.wait_for_timeout(1500)
        details = page.locator("#sec-impact .log-stack details.log-collapse")
        n = details.count()
        result["fixtureDetailsCount"] = n
        checks["fixture_three_collapsed"] = n == 3

        # 时间口径提示在负载快照中必须由真实字段渲染（82.74s / 25,971ms）
        ts_text = page.locator(".callout", has_text="两个时间口径不要混读").first.inner_text()
        ts_norm = re.sub(r"[\s,]", "", ts_text)
        result["fixtureTimeScopeText"] = re.sub(r"\s+", " ", ts_text).strip()
        if "82.74" in ts_norm and "25971" in ts_norm and "75" in ts_norm:
            checks["fixture_timescope_bound"] = True

        page.locator("#sec-impact .log-stack").scroll_into_view_if_needed()
        page.wait_for_timeout(600)
        shot(page, "fixture-logs-collapsed.png")

        # 折叠态：closed details 自身盒高应≈summary 高（深色 EvidenceBlock 不占布局/不绘制）。
        # 注意：headless Chromium 对 closed details 子树仍保留 body 几何指标，故不能用 body.clientHeight=0 判定。
        collapsed = page.evaluate(
            """() => [...document.querySelectorAll('#sec-impact .log-stack details.log-collapse')].map(d => {
                const r = d.getBoundingClientRect();
                const s = d.querySelector('summary').getBoundingClientRect();
                const b = d.querySelector('.evidence__body');
                return {open: d.open, detailsH: Math.round(r.height),
                        detailsArea: Math.round(r.width * r.height),
                        summaryH: Math.round(s.height),
                        bodyRetainedClientHeight: b ? b.clientHeight : null,
                        bodyScrollHeight: b ? b.scrollHeight : null};
            })"""
        )
        log_metrics["collapsed"] = collapsed
        if collapsed and all(
            (not c["open"]) and c["detailsH"] <= c["summaryH"] + 2 for c in collapsed
        ):
            checks["fixture_collapsed_compact"] = True

        # 展开 sysbenchRawLog 块，验证 420px 内滚
        raw_summary = page.locator(
            "#sec-impact .log-stack details.log-collapse > summary", has_text="sysbench 原始输出"
        ).first
        raw_summary.click()
        page.wait_for_function(
            """() => {
                const ds = [...document.querySelectorAll('#sec-impact .log-stack details.log-collapse')];
                const d = ds.find(x => x.innerText.includes('sysbenchRawLog'));
                return d && d.open && d.querySelector('.evidence__body')?.clientHeight > 0;
            }""",
            timeout=5000,
        )
        page.wait_for_timeout(400)
        raw_metric = page.evaluate(
            """() => {
                const ds = [...document.querySelectorAll('#sec-impact .log-stack details.log-collapse')];
                const d = ds.find(x => x.querySelector('.log-collapse__name')?.textContent.includes('sysbenchRawLog'));
                const b = d.querySelector('.evidence__body');
                return {clientHeight: b.clientHeight, scrollHeight: b.scrollHeight,
                        overflowY: getComputedStyle(b).overflowY, maxHeight: getComputedStyle(b).maxHeight};
            }"""
        )
        log_metrics["opened"]["sysbenchRawLog"] = raw_metric
        if raw_metric["scrollHeight"] > raw_metric["clientHeight"] and raw_metric["clientHeight"] <= 422:
            checks["fixture_rawlog_scroll"] = True
        page.locator(
            "#sec-impact .log-stack details.log-collapse", has_text="sysbench 原始输出"
        ).first.scroll_into_view_if_needed()
        page.wait_for_timeout(300)
        page.locator(
            "#sec-impact .log-stack details.log-collapse", has_text="sysbench 原始输出"
        ).first.screenshot(path=str(SHOTS / "fixture-logs-rawlog-open.png"))

        # 三块全部展开，量每块滚动几何 + 整组截图
        page.evaluate(
            """() => document.querySelectorAll('#sec-impact .log-stack details.log-collapse')
                     .forEach(d => d.open = true)"""
        )
        page.wait_for_timeout(500)
        all_metrics = page.evaluate(
            """() => [...document.querySelectorAll('#sec-impact .log-stack details.log-collapse')].map(d => {
                const b = d.querySelector('.evidence__body');
                return {name: d.querySelector('.log-collapse__name')?.innerText.trim().replace(/\\s+/g,' '),
                        clientHeight: b.clientHeight, scrollHeight: b.scrollHeight,
                        scrollable: b.scrollHeight > b.clientHeight};
            })"""
        )
        log_metrics["opened"]["all"] = all_metrics
        page.locator("#sec-impact .log-stack").scroll_into_view_if_needed()
        page.wait_for_timeout(300)
        shot(page, "fixture-logs-all-open.png")
        page.locator("#sec-impact").screenshot(path=str(SHOTS / "fixture-sec03-full.png"))

        # ---- 前后深色面积/折叠对比 JSON ----
        before_path = HERE / "before" / "log-areas-before.json"
        before_areas = json.loads(before_path.read_text(encoding="utf-8")) if before_path.exists() else []
        comparison = {
            "before": {
                "source": "before/log-areas-before.json",
                "evidenceBlocks": before_areas,
                "darkAreaTotalPx2": sum(a.get("area", 0) for a in before_areas),
            },
            "afterCollapsed": {
                "details": collapsed,
                "detailsAreaTotalPx2": sum(c["detailsArea"] for c in collapsed),
                "note": "closed details 只绘制 paper 色 summary 行；深色 EvidenceBlock 不绘制。"
                        "bodyRetained* 是 headless Chromium 对 closed details 子树保留的几何指标，不代表绘制面积。",
            },
            "afterOpened": all_metrics,
        }
        (OUT / "log-areas-after.json").write_text(
            json.dumps(comparison, ensure_ascii=False, indent=2), encoding="utf-8"
        )

    except Exception as e:
        result["fatal"] = f"{type(e).__name__}: {e}"
        console_errors.append(f"[fatal] {result['fatal']}")
        try:
            shot(page, "fatal-state.png")
        except Exception:
            pass

    ctx.close()  # 录像落盘
    browser.close()

# 录像重命名
webms = sorted(VIDEOS.glob("*.webm"), key=lambda p: p.stat().st_mtime)
video_name = None
if webms:
    target = VIDEOS / "vs5-real-flow-1440.webm"
    if target.exists():
        target.unlink()
    webms[-1].rename(target)
    video_name = str(target.relative_to(HERE))
result["video"] = video_name

(OUT / "console-after.json").write_text(
    json.dumps(console_errors, ensure_ascii=False, indent=2), encoding="utf-8"
)
result["checks"] = checks
result["logMetrics"] = log_metrics
result["samples"] = samples
(OUT / "ui-result.json").write_text(
    json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8"
)

print("=== VS-5 after 证据（最终复跑） ===")
print("runCode:", result.get("runCode"), "| terminal:", result.get("terminalKind"),
      "| video:", video_name)
print("checks:")
for k, v in checks.items():
    print(f"  [{'PASS' if v else 'FAIL'}] {k}")
print(f"console errors: {len(console_errors)}")
for e in console_errors[:20]:
    print(" ", e[:300])
if result.get("fatal"):
    print("FATAL:", result["fatal"])

critical_failed = [k for k, v in checks.items() if not v]
sys.exit(1 if console_errors or critical_failed or result.get("fatal") else 0)
