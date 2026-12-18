# -*- coding: utf-8 -*-
"""
VS-7 带真实 sysbench 负载的正式演示录制（1440x900，不是 fixture）。

镜头顺序（与根文档 §5.2.1 VS-7 重录版一一对应）：
  入口页 -> 粘贴单条 ALTER TABLE exp3.orders FORCE -> 开启真实负载面板（45/10/8）
  -> 填标题提交 -> 诚实等待态（阶段 ladder + 浏览器轮询时钟）
  -> 报告 hero/指标行 -> 03 QPS 曲线真实塌陷与恢复（谷底/恢复标注）
  -> 04 语句级结论（actualAlgorithm=INPLACE_REBUILD 药丸）
  -> 展开 Stage 证据序列（逐条完整条目，10b/10c/10d 三帧）-> 探针证据链 -> 05 环境指纹。

与脚本同目录产出：
  videos/vs7-workload-demo-1440.webm
  shots/*.png
  timeline.json / facts.json
  <runCode>.json
  curve-check.json / CURVE-CHECK.md   画面数值 vs 报告 JSON 逐项核对

用法：
  python record_vs7.py [--base http://localhost:18080]
"""
from __future__ import annotations

import argparse
import json
import re
import shutil
import time
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

from playwright.sync_api import sync_playwright

HERE = Path(__file__).resolve().parent
SHOTS = HERE / "shots"
VIDEOS = HERE / "videos"
SHOTS.mkdir(exist_ok=True)
VIDEOS.mkdir(exist_ok=True)

# 单条 FORCE：负载被包在 target sequence（第一条带对象名语句）前后，
# 45s 窗口 / 10s 预热与预检 RH-20261218-0014 已验证可拍到真实塌陷+恢复。
DEMO_SQL = "ALTER TABLE exp3.orders FORCE;"
TITLE = "VS-7 带负载正式演示：FORCE 重建落在 45s sysbench 窗口"

# 紧凑停留（ms）：run 本身约 60s（45s 压测窗口 + 克隆/聚合），总片目标 ~2:05。
DWELL = {
    "entry": 3500,
    "paste": 3800,
    "workload": 4200,
    "presubmit": 1600,
    "waiting_early": 2500,
    "waiting_execute": 15000,  # 与 early 合计 ~18s，落在 DDL 重建窗口前段
    "hero": 3800,
    "metrics": 3800,
    "curve": 5200,
    "statement": 6000,
    "stage_algo": 5600,   # INPLACE_REBUILD 药丸与展开后的序列顶部同框停留
    "stage_tail": 5200,   # 缓慢滚到序列尾部，保证视频拍到最后一条与采集口径脚注
    "evidence": 4800,
    "environment": 3200,
}


def norm(s: str | None) -> str:
    if not s:
        return ""
    return re.sub(r"\s+", " ", s.replace(",", "").replace("−", "-")).strip()


def f1(v) -> str:
    return "—" if v is None else f"{float(v):.1f}"


def f2(v) -> str:
    return "—" if v is None else f"{float(v):.2f}"


def fms(v) -> str:
    if v is None:
        return "—"
    v = float(v)
    return f"{round(v)} ms" if v < 1000 else f"{v / 1000:.2f} s"


def contains_num(text: str, expected: float, tol: float) -> tuple[bool, str | None]:
    """在归一化文本里找与 expected 差值 <= tol 的数字（容忍格式化/四舍五入差异）。"""
    for tok in re.findall(r"-?\d+(?:\.\d+)?", text):
        try:
            if abs(float(tok) - float(expected)) <= tol:
                return True, tok
        except ValueError:
            continue
    return False, None


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="http://localhost:18080")
    ap.add_argument("--tabs-only", metavar="RUN_CODE",
                    help="不触发新运行：只读打开已完成 run，补采 client/p99 tab 关键帧后重建核对表")
    ap.add_argument("--recheck", metavar="RUN_CODE",
                    help="不打开浏览器：用已保存的 <RUN_CODE>.json 与 facts.json 重建 curve-check.*")
    args = ap.parse_args()
    base = args.base.rstrip("/")

    if args.recheck:
        run_code = args.recheck
        api_json = json.loads((HERE / f"{run_code}.json").read_text(encoding="utf-8"))
        facts = json.loads((HERE / "facts.json").read_text(encoding="utf-8"))
        build_curve_checks(run_code, api_json, facts)
        return

    if args.tabs_only:
        tabs_only(base, args.tabs_only)
        return

    run_record(base)


def tabs_only(base: str, run_code: str) -> None:
    """只读补采 client/p99 两个 tab 的口径注记与关键帧（不提交新 run、不起压测）。"""
    tabs: dict = {"runCode": run_code}
    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True)
        page = browser.new_page(viewport={"width": 1440, "height": 900}, locale="zh-CN", timezone_id="Asia/Shanghai")
        page.goto(f"{base}/runs/{run_code}", wait_until="networkidle")
        page.wait_for_selector("#sec-impact .chart-svg", timeout=60000)
        page.evaluate("() => document.querySelector('#sec-impact')?.scrollIntoView({block:'start'})")
        page.wait_for_timeout(1200)

        page.locator("#sec-impact .segmented__btn", has_text="客户端").click()
        page.wait_for_timeout(1000)
        page.screenshot(path=str(SHOTS / "09b-impact-client.png"))
        tabs["clientSubtitle"] = page.evaluate(
            "() => document.querySelector('#sec-impact .chart-subtitle')?.textContent?.trim() || ''"
        )

        page.locator("#sec-impact .segmented__btn", has_text="P99").click()
        page.wait_for_timeout(1000)
        page.screenshot(path=str(SHOTS / "09c-impact-p99.png"))
        tabs["p99Subtitle"] = page.evaluate(
            "() => document.querySelector('#sec-impact .chart-subtitle')?.textContent?.trim() || ''"
        )
        tabs["p99Annos"] = page.evaluate(
            "() => Array.from(document.querySelectorAll('#sec-impact .chart-anno')).map(e=>e.textContent.trim())"
        )
        browser.close()

    facts_path = HERE / "facts.json"
    facts = json.loads(facts_path.read_text(encoding="utf-8")) if facts_path.exists() else {}
    facts["tabs"] = tabs
    facts_path.write_text(json.dumps(facts, ensure_ascii=False, indent=2), encoding="utf-8")
    (HERE / "tabs-facts.json").write_text(json.dumps(tabs, ensure_ascii=False, indent=2), encoding="utf-8")

    api_json = json.loads((HERE / f"{run_code}.json").read_text(encoding="utf-8"))
    build_curve_checks(run_code, api_json, facts)
    print("TABS_ONLY_DONE", flush=True)


def run_record(base: str) -> None:
    timeline: list[dict] = []
    facts: dict = {"base": base, "sql": DEMO_SQL, "title": TITLE}
    errors: list[str] = []
    captured_request: dict = {}
    t0 = time.monotonic()
    run_code = ""

    def mark(shot: str, note: str = "") -> None:
        timeline.append({"shot": shot, "atSec": round(time.monotonic() - t0, 2), "note": note})
        print(f"[{time.monotonic() - t0:6.1f}s] {shot} {note}", flush=True)

    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True)
        context = browser.new_context(
            viewport={"width": 1440, "height": 900},
            record_video_dir=str(VIDEOS),
            record_video_size={"width": 1440, "height": 900},
            locale="zh-CN",
            timezone_id="Asia/Shanghai",
            accept_downloads=False,
        )
        context.grant_permissions(["clipboard-read", "clipboard-write"], origin=base)
        page = context.new_page()
        page.on("console", lambda m: errors.append(f"console.{m.type}: {m.text}") if m.type == "error" else None)
        page.on("pageerror", lambda e: errors.append(f"pageerror: {e}"))

        def on_request(req):
            if req.method == "POST" and req.url.rstrip("/").endswith("/api/runs"):
                try:
                    captured_request["postData"] = json.loads(req.post_data or "{}")
                except Exception:
                    captured_request["postDataRaw"] = req.post_data

        page.on("request", on_request)

        video_path: Path | None = None
        try:
            # ---------- 01 入口页 ----------
            page.goto(base + "/", wait_until="networkidle")
            page.wait_for_selector("#sql-input", timeout=30000)
            page.wait_for_function(
                "fetch('/api/target').then(r=>r.json()).then(t=>t.reachable===true).catch(()=>false)",
                timeout=30000,
            )
            page.wait_for_timeout(1200)
            page.screenshot(path=str(SHOTS / "01-entry.png"))
            mark("01-entry", "入口页加载，目标实例 REACHABLE")
            page.wait_for_timeout(DWELL["entry"])

            # ---------- 02 粘贴单条 FORCE，真实解析 ----------
            page.evaluate("(t) => navigator.clipboard.writeText(t)", DEMO_SQL)
            page.click("#sql-input")
            page.keyboard.press("Control+A")
            page.keyboard.press("Control+V")
            page.wait_for_function(
                "document.querySelector('#parse-status .parse__count strong')?.textContent?.trim() === '1'",
                timeout=15000,
            )
            page.wait_for_timeout(900)
            page.screenshot(path=str(SHOTS / "02-paste-parse.png"))
            facts["parse"] = page.evaluate(
                """() => ({
                    count: document.querySelector('#parse-status .parse__count strong')?.textContent?.trim(),
                    tables: Array.from(document.querySelectorAll('#parse-status .parse__table')).map(e=>e.textContent.trim()),
                    note: document.querySelector('#parse-status .parse__note')?.textContent?.trim() || null,
                    issues: Array.from(document.querySelectorAll('#parse-status .parse__issues li')).map(e=>e.textContent.trim())
                })"""
            )
            mark("02-paste-parse", f"解析为 {facts['parse']['count']} 条，表 {facts['parse']['tables']}")
            page.wait_for_timeout(DWELL["paste"])

            # ---------- 03 开启真实负载面板 ----------
            page.locator("#workload-panel").scroll_into_view_if_needed()
            page.wait_for_timeout(500)
            page.click("label.wl-switch")
            page.wait_for_selector("#workload-fields", state="visible", timeout=10000)
            wl_values = page.evaluate(
                """() => ({
                    enabled: document.querySelector('#workload-enabled')?.checked,
                    duration: document.querySelector('#wl-duration')?.value,
                    warmup: document.querySelector('#wl-warmup')?.value,
                    threads: document.querySelector('#wl-threads')?.value,
                    fixed: document.querySelector('.wl-fixed')?.innerText?.trim()
                })"""
            )
            facts["workloadPanel"] = wl_values
            assert wl_values["enabled"] is True, "负载开关未打开"
            assert wl_values["duration"] == "45" and wl_values["warmup"] == "10" and wl_values["threads"] == "8", (
                f"负载默认值不符: {wl_values}"
            )
            page.wait_for_timeout(700)
            page.screenshot(path=str(SHOTS / "03-workload-enabled.png"))
            mark("03-workload-enabled", f"负载面板开启 {wl_values}")
            page.wait_for_timeout(DWELL["workload"])

            # ---------- 04 高级参数填标题 + 提交前 ----------
            page.locator(".panel--advanced summary").click()
            page.wait_for_timeout(500)
            page.locator("#title-input").fill(TITLE)
            submit = page.locator("button.entry__submit")
            submit.scroll_into_view_if_needed()
            page.wait_for_timeout(500)
            page.screenshot(path=str(SHOTS / "04-presubmit.png"))
            mark("04-presubmit", "提交前：单条 FORCE + QPS_IMPACT(45/10/8)")
            page.wait_for_timeout(DWELL["presubmit"])
            with page.expect_navigation(url=lambda u: "/runs/" in u, wait_until="domcontentloaded", timeout=20000):
                submit.click()
            page.wait_for_url("**/runs/**", timeout=20000)
            run_code = page.url.rstrip("/").rsplit("/", 1)[-1]
            facts["runCode"] = run_code
            facts["submitRequest"] = captured_request.get("postData")
            mark("05-submitted", f"跳转运行页 {run_code}；请求体 scenario={json.dumps((captured_request.get('postData') or {}).get('scenario'), ensure_ascii=False)}")

            # ---------- 05/06 诚实等待态 ----------
            page.wait_for_selector(".rp", timeout=15000)
            page.wait_for_timeout(DWELL["waiting_early"])
            page.screenshot(path=str(SHOTS / "05-waiting-early.png"))
            facts["waitingEarly"] = page.evaluate(
                """() => ({
                    stage: document.querySelector('.rp__server-stage')?.textContent?.trim() || null,
                    elapsed: document.querySelector('.rp__elapsed-clock')?.textContent?.trim() || null,
                    note: document.querySelector('.rp__elapsed-note')?.textContent?.trim() || null,
                    honest: document.querySelector('.rp__honest')?.textContent?.trim() || null
                })"""
            )
            mark("06-waiting-early", f"等待早期 {facts['waitingEarly']}")
            page.wait_for_timeout(DWELL["waiting_execute"])
            page.screenshot(path=str(SHOTS / "06-waiting-execute.png"))
            facts["waitingExecute"] = page.evaluate(
                """() => ({
                    stage: document.querySelector('.rp__server-stage')?.textContent?.trim() || null,
                    elapsed: document.querySelector('.rp__elapsed-clock')?.textContent?.trim() || null
                })"""
            )
            mark("07-waiting-execute", f"等待中段 {facts['waitingExecute']}")

            # ---------- 07 报告 hero ----------
            page.wait_for_selector(".report-hero", timeout=240000)
            page.wait_for_timeout(1800)  # v-reveal / 数字过渡稳定
            page.screenshot(path=str(SHOTS / "07-hero.png"))
            facts["hero"] = page.evaluate(
                "() => document.querySelector('.report-hero')?.innerText?.slice(0, 2500) || ''"
            )
            mark("08-hero", "报告 hero 与批次结论")
            page.wait_for_timeout(DWELL["hero"])

            # ---------- 08 英雄指标行（跌幅/恢复/谷底/DDL 等待） ----------
            page.locator(".metric-row").scroll_into_view_if_needed()
            page.wait_for_timeout(800)
            page.screenshot(path=str(SHOTS / "08-metrics.png"))
            facts["metrics"] = page.evaluate(
                "() => Array.from(document.querySelectorAll('.metric-row .metric')).map(e=>e.innerText)"
            )
            mark("09-metrics", "指标行：跌幅/恢复/谷底/DDL 等待全部绑定 workloadImpact")
            page.wait_for_timeout(DWELL["metrics"])

            # ---------- 09 QPS 曲线 ----------
            page.evaluate("() => document.querySelector('#sec-impact')?.scrollIntoView({behavior:'smooth', block:'start'})")
            page.wait_for_selector("#sec-impact .chart-svg", timeout=15000)
            page.wait_for_timeout(2800)  # 等描线动画结束
            page.screenshot(path=str(SHOTS / "09-impact-curve.png"))
            facts["impact"] = page.evaluate(
                """() => ({
                    section: document.querySelector('#sec-impact')?.innerText?.slice(0, 4000) || '',
                    subtitle: document.querySelector('#sec-impact .chart-subtitle')?.textContent?.trim() || '',
                    legend: document.querySelector('#sec-impact .chart-legend')?.innerText || '',
                    ddlLabel: document.querySelector('#sec-impact .chart-ddl-label')?.textContent?.trim() || '',
                    annos: Array.from(document.querySelectorAll('#sec-impact .chart-anno')).map(e=>e.textContent.trim()),
                    svgs: Array.from(document.querySelectorAll('#sec-impact .chart-svg')).map(e=>e.getAttribute('aria-label')),
                    dgrid: document.querySelector('#sec-impact .dgrid')?.innerText || '',
                    peakRow: document.querySelector('#sec-impact .peak-row')?.innerText || ''
                })"""
            )
            mark("10-impact-curve", f"曲线标注 {facts['impact']['annos']} DDL标签={facts['impact']['ddlLabel']}")
            page.wait_for_timeout(DWELL["curve"])

            # ---------- 10 语句级结论 ----------
            stmt = page.locator("#sec-statements .statement").first
            stmt.scroll_into_view_if_needed()
            page.wait_for_timeout(900)
            page.screenshot(path=str(SHOTS / "10-statement.png"))
            facts["statement"] = stmt.inner_text()[:6000]
            mark("11-statement", "语句级结论（真实算法/重建/TABLE_ID/耗时）")
            page.wait_for_timeout(DWELL["statement"])

            # ---------- 10b Stage 证据序列展开（a70e9bf 修复后的关键证据帧） ----------
            # 关键路径硬断言：修复后的带负载 run 必须有可展开的 stage 序列；
            # 找不到就直接让录制失败（禁止 try/except 吞掉后产出「形式完整」的视频）。
            stage_section = page.locator(
                "#sec-statements section[aria-label='Stage 证据序列']"
            ).first
            stage_section.wait_for(state="visible", timeout=15000)
            stage_details = stage_section.locator("details.stage-seq")
            assert stage_details.count() == 1, "语句卡缺少 details.stage-seq（前端未渲染或 reconstruction.stageEvents 缺失）"
            stage_details.locator("summary").click()
            page.wait_for_function(
                "() => document.querySelector('#sec-statements details.stage-seq')?.hasAttribute('open') === true",
                timeout=5000,
            )
            page.wait_for_timeout(450)
            stage_items = stage_details.locator(".stage-seq__item")
            stage_n = stage_items.count()
            assert stage_n > 0, "stage 证据序列已展开但 .stage-seq__item 条目数为 0"

            # 同框帧：右列「算法细分 INPLACE_REBUILD」药丸 + 序列标题/展开态/前若干条
            page.evaluate(
                """() => {
                    const blocks = document.querySelectorAll('#sec-statements .statement .verdict-block');
                    for (const b of blocks) {
                        if (b.innerText.includes('算法细分')) { b.scrollIntoView({block:'start'}); break; }
                    }
                    window.scrollBy(0, -64);
                }"""
            )
            page.wait_for_timeout(550)
            page.screenshot(path=str(SHOTS / "10b-algo-stage.png"))

            stage_facts = page.evaluate(
                """() => {
                    const root = document.querySelector('#sec-statements details.stage-seq');
                    const items = Array.from(root.querySelectorAll('.stage-seq__item'))
                        .map(li => li.querySelector('.stage-seq__name')?.textContent?.trim() || '');
                    const stmtEl = document.querySelector('#sec-statements .statement');
                    const algoBlock = Array.from(stmtEl.querySelectorAll('.verdict-block'))
                        .find(b => b.innerText.includes('算法细分'));
                    return {
                        expanded: root.hasAttribute('open'),
                        summary: root.querySelector('summary')?.textContent?.replace(/\\s+/g, ' ').trim() || '',
                        count: items.length,
                        items,
                        algoText: (algoBlock?.innerText || '').slice(0, 800)
                    };
                }"""
            )
            facts["stageSequence"] = stage_facts
            assert stage_facts["expanded"] is True and stage_facts["count"] == stage_n
            assert "INPLACE_REBUILD" in norm(stage_facts["algoText"]), (
                f"同框帧算法块未显示 INPLACE_REBUILD：{stage_facts['algoText']!r}"
            )
            mark(
                "11a-stage-open",
                f"stage 序列展开 {stage_facts['count']} 条；算法块含 INPLACE_REBUILD",
            )
            page.wait_for_timeout(DWELL["stage_algo"])

            # 序列尾部帧：滚到 details 底部，视频中拍到最后一条与采集口径脚注
            stage_details.evaluate("el => el.scrollIntoView({block:'end'})")
            page.wait_for_timeout(700)
            page.screenshot(path=str(SHOTS / "10c-stage-tail.png"))
            # 元素级全量截图：整张序列（全部条目 + 脚注）作为逐条核对物证
            stage_section.screenshot(path=str(SHOTS / "10d-stage-full.png"))
            mark("11b-stage-tail", "stage 序列尾部；10d-stage-full.png 为全条目元素截图")
            page.wait_for_timeout(DWELL["stage_tail"])

            # ---------- 11 证据链（探针阶梯/原始 errno） ----------
            page.evaluate(
                """() => {
                    const blocks = document.querySelectorAll('#sec-statements .verdict-block--full');
                    (blocks[blocks.length - 1] || document.querySelector('#sec-statements .statement'))
                        ?.scrollIntoView({behavior:'smooth', block:'center'});
                }"""
            )
            page.wait_for_timeout(900)
            page.screenshot(path=str(SHOTS / "11-evidence-chain.png"))
            facts["evidence"] = page.evaluate(
                """() => {
                    const blocks = document.querySelectorAll('#sec-statements .verdict-block--full');
                    return blocks.length ? blocks[blocks.length - 1].innerText.slice(0, 6000)
                        : (document.querySelector('#sec-statements')?.innerText?.slice(0, 6000) || '');
                }"""
            )
            mark("12-evidence-chain", "探针/证据链：errno/message/stage/evidenceRef")
            page.wait_for_timeout(DWELL["evidence"])

            # ---------- 12 环境指纹 ----------
            page.evaluate(
                "() => document.querySelector('#sec-environment')?.scrollIntoView({behavior:'smooth', block:'start'})"
            )
            page.wait_for_timeout(900)
            page.screenshot(path=str(SHOTS / "12-environment.png"))
            facts["environment"] = page.evaluate(
                "() => document.querySelector('#sec-environment')?.innerText?.slice(0, 4500) || ''"
            )
            mark("13-environment", "环境指纹六要素 + sql_mode + 克隆校验")
            page.wait_for_timeout(DWELL["environment"])

        except Exception as exc:  # noqa: BLE001
            errors.append(f"recording-exception: {exc!r}")
            try:
                page.screenshot(path=str(SHOTS / "99-error.png"), full_page=False)
            except Exception:
                pass
            raise
        finally:
            timeline.append({"shot": "__end__", "atSec": round(time.monotonic() - t0, 2)})
            (HERE / "timeline.json").write_text(json.dumps(timeline, ensure_ascii=False, indent=2), encoding="utf-8")
            facts["timeline"] = timeline
            facts["consoleErrors"] = errors
            (HERE / "facts.json").write_text(json.dumps(facts, ensure_ascii=False, indent=2), encoding="utf-8")

            if run_code:
                try:
                    with urllib.request.urlopen(f"{base}/api/runs/{run_code}", timeout=20) as resp:
                        api_json = json.loads(resp.read().decode("utf-8"))
                    (HERE / f"{run_code}.json").write_text(
                        json.dumps(api_json, ensure_ascii=False, indent=2), encoding="utf-8"
                    )
                    facts["apiFetched"] = True
                except Exception as exc:  # noqa: BLE001
                    facts["apiFetched"] = False
                    errors.append(f"fetch-api-json: {exc!r}")
                    api_json = None
            else:
                api_json = None

            video = page.video
            if video is not None:
                video_path = Path(video.path())
            context.close()
            browser.close()

    if video_path and video_path.exists():
        target = VIDEOS / "vs7-workload-demo-1440.webm"
        if target.exists():
            target.unlink()
        shutil.move(str(video_path), str(target))
        print(f"VIDEO={target} ({target.stat().st_size} B)", flush=True)

    if api_json is not None:
        build_curve_checks(run_code, api_json, facts)

    print(f"TOTAL_SEC={time.monotonic() - t0:.1f}", flush=True)
    if errors:
        print("ERRORS:")
        for e in errors:
            print(" -", e)


def build_curve_checks(run_code: str, api: dict, facts: dict) -> None:
    wi = (api.get("report") or {}).get("workloadImpact") or {}
    impact = facts.get("impact") or {}
    metrics = facts.get("metrics") or []
    metrics_text = norm(" \n".join(metrics))
    section_text = norm(impact.get("section"))
    legend_text = norm(impact.get("legend"))
    annos = [norm(a) for a in impact.get("annos") or []]
    anno_text = norm(" | ".join(annos))
    ddl_label = norm(impact.get("ddlLabel"))
    subtitle = norm(impact.get("subtitle"))
    dgrid = norm(impact.get("dgrid"))
    peak = norm(impact.get("peakRow"))
    env_text = norm(facts.get("environment"))
    statement_text = norm(facts.get("statement"))

    rows: list[dict] = []
    tabs = facts.get("tabs") or {}

    def add(item: str, json_path: str, json_value, ui_source: str, ui_text: str, ok: bool, found=None) -> None:
        rows.append({
            "item": item,
            "jsonPath": json_path,
            "jsonValue": json_value,
            "uiSource": ui_source,
            "uiExcerpt": ui_text[:240],
            "match": "PASS" if ok else "FAIL",
            "matchedToken": found,
        })

    # 1. 终态/恢复
    add("运行终态", "status", api.get("status"), "运行页跳转 + 报告 hero", facts.get("hero", "")[:120],
        api.get("status") == "SUCCEEDED", api.get("status"))
    add("恢复标记", "report.workloadImpact.recovered", wi.get("recovered"), "指标行「恢复用时」/ 曲线恢复标注",
        anno_text, wi.get("recovered") is True, str(wi.get("recovered")))

    # 2. 请求参数确实来自 UI 面板
    req_wl = (((facts.get("submitRequest") or {}).get("scenario") or {}).get("workload") or {})
    add("提交体 durationS", "POST /api/runs scenario.workload.durationS", req_wl.get("durationS"),
        "03-workload-enabled 面板 #wl-duration", str(facts.get("workloadPanel", {}).get("duration")),
        req_wl.get("durationS") == wi.get("durationS") == 45, str(req_wl.get("durationS")))
    add("提交体 warmupS", "scenario.workload.warmupS", req_wl.get("warmupS"),
        "#wl-warmup", str(facts.get("workloadPanel", {}).get("warmup")),
        req_wl.get("warmupS") == wi.get("warmupS") == 10, str(req_wl.get("warmupS")))
    add("提交体 threads", "scenario.workload.threads", req_wl.get("threads"),
        "#wl-threads", str(facts.get("workloadPanel", {}).get("threads")),
        req_wl.get("threads") == wi.get("threads") == 8, str(req_wl.get("threads")))
    add("提交体 script", "scenario.workload.script", req_wl.get("script"),
        ".wl-fixed 固定协议参数", norm(facts.get("workloadPanel", {}).get("fixed")),
        req_wl.get("script") == wi.get("script") == "orders_read_write", req_wl.get("script"))

    # 3. 核心曲线数值 vs 画面
    base = wi.get("baselineQps")
    trough = wi.get("troughQps")
    drop = wi.get("dropPct")
    rec_s = wi.get("recoverySeconds")
    waited = wi.get("ddlWaitedClientMs")
    ddl_start = wi.get("ddlStartOffsetMs")
    ddl_end = wi.get("ddlEndOffsetMs")
    ddl_window_s = (float(ddl_end) - float(ddl_start)) / 1000 if ddl_start is not None and ddl_end is not None else None

    ok, tok = contains_num(metrics_text, float(drop), 0.05) if drop is not None else (False, None)
    add("QPS 跌幅（指标卡）", "workloadImpact.dropPct", drop, ".metric--drop", metrics_text, ok, tok)

    ok, tok = contains_num(metrics_text, float(base), 0.01) if base is not None else (False, None)
    add("基线 QPS（指标卡 sub）", "workloadImpact.baselineQps", base, ".metric--drop .metric__sub", metrics_text, ok, tok)

    ok, tok = contains_num(metrics_text, float(trough), 0.01) if trough is not None else (False, None)
    add("谷底 QPS（指标卡 + 曲线标注）", "workloadImpact.troughQps", trough,
        ".metric--support / .chart-anno--accent", f"{metrics_text} || {anno_text}", ok, tok)

    # 曲线谷底标注必须逐字含 fmt2(trough) 与 fmt1(drop)%
    trough_anno_expect = f"谷底 {f2(trough)} · -{f1(drop)}%"
    trough_anno_ok = any(f2(trough) in a and f"-{f1(drop)}%" in a.replace(" ", "") for a in annos) if trough is not None else False
    add("曲线谷底标注文本", "troughQps + dropPct 格式化", trough_anno_expect,
        "SVG text.chart-anno--accent", anno_text, trough_anno_ok,
        next((a for a in annos if "谷底" in a), None))

    ok, tok = contains_num(metrics_text, float(rec_s), 0.05) if rec_s is not None else (False, None)
    add("恢复用时（指标卡）", "workloadImpact.recoverySeconds", rec_s, ".metric--recovery", metrics_text, ok, tok)

    rec_anno_ok = any(f"{f1(rec_s)} s 恢复".replace(" ", "") in a.replace(" ", "") for a in annos) if rec_s is not None else False
    add("曲线恢复标注文本", "recoverySeconds 格式化", f"{f1(rec_s)} s 恢复",
        "SVG text.chart-anno--ok", anno_text, rec_anno_ok,
        next((a for a in annos if "恢复" in a), None))

    crit = wi.get("recoveryCriterion") or ""
    add("恢复判据原文", "workloadImpact.recoveryCriterion", crit,
        ".metric--recovery .metric__sub + #sec-impact .dgrid", f"{metrics_text} || {dgrid}",
        bool(crit) and norm(crit) in (metrics_text + dgrid), crit)

    ok, tok = contains_num(ddl_label, ddl_window_s, 0.05) if ddl_window_s is not None else (False, None)
    add("DDL 窗口标注（end-start）", "ddlEndOffsetMs-ddlStartOffsetMs", f1(ddl_window_s),
        "SVG text.chart-ddl-label", ddl_label, ok, tok)

    # 前端 fmtMs：>=1000ms 显示为秒（两位小数），核对时按同一口径换算
    if waited is not None:
        if float(waited) >= 1000:
            waited_disp = round(float(waited) / 1000, 2)
            ok, tok = contains_num(metrics_text, waited_disp, 0.01)
        else:
            waited_disp = float(waited)
            ok, tok = contains_num(metrics_text, waited_disp, 1)
        add("DDL 客户端等待", "workloadImpact.ddlWaitedClientMs", f"{waited} ms（画面 {fms(waited)}）",
            ".metric--support 第 4 卡 .metric__value（fmtMs）", metrics_text, ok, tok)

    mdl_peak = wi.get("peakMdlPending")
    ok, tok = contains_num(peak + " " + " ".join(impact.get("svgs") or []), float(mdl_peak), 0.01) if mdl_peak is not None else (False, None)
    add("MDL 排队峰值", "workloadImpact.peakMdlPending", mdl_peak,
        ".peak-row + MDL 子图 aria-label", peak, ok, tok)

    add("sysbench 版本", "workloadImpact.sysbenchVersion", wi.get("sysbenchVersion"),
        "#sec-impact .section-aside（+ client tab 口径注记）", subtitle + " " + section_text + " " + norm(tabs.get("clientSubtitle")),
        bool(wi.get("sysbenchVersion")) and str(wi["sysbenchVersion"]) in (subtitle + section_text + norm(tabs.get("clientSubtitle"))),
        wi.get("sysbenchVersion"))
    p99 = wi.get("p99WholeRunMs")
    p99_text = norm(tabs.get("p99Subtitle"))
    if p99_text:
        # P99 注记在「P99 延迟」tab，前端用 fmt1（一位小数）；容差 0.11 覆盖四舍五入
        ok, tok = contains_num(p99_text, float(p99), 0.11) if p99 is not None else (False, None)
        add("全程 P99（P99 tab 口径注记）", "workloadImpact.p99WholeRunMs", f"{p99} ms（画面 {f1(p99)} ms）",
            ".chart-subtitle（P99 延迟 tab，见 09c-impact-p99.png）", p99_text, ok, tok)
    else:
        add("全程 P99（P99 tab 口径注记）", "workloadImpact.p99WholeRunMs", p99,
            "P99 延迟 tab 未补采（运行 --tabs-only 补 09c 关键帧）", "", False, "NOT_CAPTURED")

    add("线程/时长/预热/间隔 dgrid", "threads/durationS/warmupS/reportIntervalS",
        f"{wi.get('threads')}/{wi.get('durationS')}/{wi.get('warmupS')}/{wi.get('reportIntervalS')}",
        "#sec-impact .dgrid", dgrid,
        all(str(x) in dgrid for x in [wi.get("threads"), wi.get("durationS"), wi.get("warmupS"), wi.get("reportIntervalS")]),
        dgrid[:160])

    fp = wi.get("fingerprint") or {}
    add("指纹完整标记", "workloadImpact.fingerprint.complete", fp.get("complete"),
        "#sec-environment 指纹 callout", env_text, fp.get("complete") is True, str(fp.get("complete")))
    add("指纹并发度", "fingerprint.concurrency ?? threads", fp.get("concurrency", wi.get("threads")),
        "#sec-environment", env_text,
        str(fp.get("concurrency", wi.get("threads"))) in env_text, str(fp.get("concurrency")))

    # 语句级：状态与客户端耗时出现在语句卡
    stmts = (api.get("report") or {}).get("statements") or []
    if stmts:
        s0 = stmts[0]
        st_status = (((s0.get("execution") or {}).get("status")) or "")
        st_ms = (s0.get("execution") or {}).get("elapsedClientMs")
        add("语句 #1 执行状态", "report.statements[0].execution.status", st_status,
            "#sec-statements .statement", statement_text,
            bool(st_status) and st_status in statement_text, st_status)
        if st_ms is not None:
            if float(st_ms) >= 1000:
                ok, tok = contains_num(statement_text, round(float(st_ms) / 1000, 2), 0.01)
            else:
                ok, tok = contains_num(statement_text, float(st_ms), 1)
            add("语句 #1 客户端耗时", "statements[0].execution.elapsedClientMs", f"{st_ms} ms（画面 {fms(st_ms)}）",
                ".statement 执行事实", statement_text[:400], ok, tok)

        recon = s0.get("reconstruction") or {}
        tid = recon.get("tableId") or {}
        if tid.get("before") is not None and tid.get("after") is not None:
            tid_expect = f"{tid['before']} → {tid['after']}"
            tid_ok = str(tid["before"]) in statement_text and str(tid["after"]) in statement_text
            add("TABLE_ID 变化（只表述重建）", "statements[0].reconstruction.tableId", tid_expect,
                ".statement 重建判决", statement_text[:600], tid_ok, tid_expect if tid_ok else None)
        rebuilt = recon.get("rebuilt")
        rebuilt_ui = {"YES": "是", "NO": "否"}.get(rebuilt, rebuilt)
        add("重建标记", "reconstruction.rebuilt", f"{rebuilt}（画面本地化：{rebuilt_ui} · 表被重建）",
            ".statement「是否重建」", statement_text[:600],
            bool(rebuilt) and (str(rebuilt) in statement_text or (rebuilt_ui and rebuilt_ui in statement_text and "表被重建" in statement_text)),
            rebuilt_ui)
        # H3：stage 缺失时 actualAlgorithm=UNKNOWN 且 UI 必须显示「判定不可用」，不得判 COPY/INPLACE
        unavailable = recon.get("unavailableReasons") or []
        stage_missing = any(r.get("code") == "STAGE_EVIDENCE_MISSING" for r in unavailable)
        if stage_missing:
            h3_ok = "判定不可用" in statement_text and "STAGE_EVIDENCE_MISSING" in statement_text
            add("H3 算法判定不可用（stage 缺失）", "reconstruction.actualAlgorithm + unavailableReasons",
                f"{recon.get('actualAlgorithm')} / {[r.get('code') for r in unavailable]}",
                ".statement 算法细分 + 纪律注记", statement_text[:900], h3_ok,
                "判定不可用" if h3_ok else "UI 未诚实显示")

        # 修复后正例（a70e9bf + 新增 stage 序列渲染）：actualAlgorithm 必须是具体算法，
        # 且展开后的 DOM 条目与 reconstruction.stageEvents 逐条、同序、同文一致。
        stage_events = recon.get("stageEvents") or []
        sf = facts.get("stageSequence") or {}
        algo = recon.get("actualAlgorithm")
        algo_ui_text = norm(sf.get("algoText")) or statement_text
        algo_ok = bool(algo) and str(algo) in algo_ui_text and str(algo) != "UNKNOWN"
        add("算法细分 actualAlgorithm（修复后正例）", "reconstruction.actualAlgorithm", algo,
            ".statement 重建判决「算法细分」药丸（10-statement.png / 10b-algo-stage.png）",
            algo_ui_text[:300], algo_ok, algo)
        judge_status = recon.get("judgementStatus")
        add("判决状态 judgementStatus", "reconstruction.judgementStatus", judge_status,
            ".statement 重建判决（AVAILABLE 时不得出现「判定不可用」）", algo_ui_text[:300],
            judge_status == "AVAILABLE" and "判定不可用" not in algo_ui_text, judge_status)

        if stage_events:
            ui_items = sf.get("items") or []
            count_ok = sf.get("expanded") is True and sf.get("count") == len(stage_events) == len(ui_items)
            add("stage 序列条数（展开 DOM vs JSON）",
                "reconstruction.stageEvents.length", len(stage_events),
                "details.stage-seq[open] .stage-seq__item 数量（10b/10c/10d 关键帧）",
                f"expanded={sf.get('expanded')}；summary={sf.get('summary')}；uiCount={sf.get('count')}",
                count_ok, f"json={len(stage_events)} ui={sf.get('count')}")

            first_mismatch = None
            for idx, ev in enumerate(stage_events):
                ui_ev = ui_items[idx] if idx < len(ui_items) else None
                ok_i = ui_ev == ev
                if not ok_i and first_mismatch is None:
                    first_mismatch = {"index": idx + 1, "json": ev, "ui": ui_ev}
                add(f"stage 条目 #{idx + 1:02d}", f"reconstruction.stageEvents[{idx}]", ev,
                    f".stage-seq__item:nth-of-type({idx + 1}) .stage-seq__name（10d-stage-full.png）",
                    ui_ev or "（UI 缺少该条目）", ok_i, ui_ev)

            add("stage 序列逐条同序一致", "reconstruction.stageEvents",
                f"{len(stage_events)} 条全等且顺序一致",
                "facts.stageSequence.items（按 DOM 顺序采集）",
                ("FIRST_MISMATCH=" + json.dumps(first_mismatch, ensure_ascii=False))
                if first_mismatch else f"ALL_{len(stage_events)}_MATCH",
                first_mismatch is None and len(ui_items) == len(stage_events),
                "ALL_MATCH" if first_mismatch is None else "MISMATCH")
        elif not stage_missing:
            add("stage 序列（JSON 非空预期）", "reconstruction.stageEvents", stage_events,
                "details.stage-seq（本次 run 既无条目也无 STAGE_EVIDENCE_MISSING，需人工判定）",
                statement_text[:300], False, "EMPTY_WITHOUT_REASON")

    # ---------- 独立复算（不依赖前端） ----------
    recompute: dict = {}
    qps_points = [p for p in wi.get("series") or [] if p.get("qps") is not None]
    if qps_points:
        min_p = min(qps_points, key=lambda p: p["qps"])
        recompute["seriesMinQps"] = round(min_p["qps"], 2)
        recompute["seriesMinOffsetMs"] = min_p["offsetMs"]
        recompute["troughQpsMatches"] = abs(round(min_p["qps"], 2) - round(float(trough), 2)) < 0.01 if trough is not None else False
        if base:
            recompute["dropPctRecomputed"] = round((float(base) - min_p["qps"]) / float(base) * 100, 1)
            recompute["dropPctMatches"] = abs(recompute["dropPctRecomputed"] - float(drop)) < 0.15

    m = re.search(r"基线\s*(\d+(?:\.\d+)?)\s*%", crit)
    n = re.search(r"连续\s*(\d+)", crit)
    if m and n and base is not None and ddl_end is not None:
        ratio = float(m.group(1)) / 100.0
        need = int(n.group(1))
        threshold = float(base) * ratio
        after = [p for p in qps_points if p["offsetMs"] >= ddl_end]
        first = None
        for i in range(0, max(0, len(after) - need + 1)):
            win = after[i:i + need]
            if len(win) == need and all(p["qps"] >= threshold for p in win):
                first = win[0]
                break
        if first:
            recompute["recoveryFirstPointOffsetMs"] = first["offsetMs"]
            recompute["recoverySecondsRecomputedFromDdlEnd"] = round((first["offsetMs"] - ddl_end) / 1000, 1)
            recompute["recoverySecondsJson"] = rec_s
            # 后端恢复秒数可能按其内部采样定义取整；允许 2s 口径误差，超出则 FAIL 需人工查
            recompute["recoveryWithin2s"] = rec_s is not None and abs(recompute["recoverySecondsRecomputedFromDdlEnd"] - float(rec_s)) <= 2.0

    passed = sum(1 for r in rows if r["match"] == "PASS")
    total = len(rows)
    payload = {
        "runCode": run_code,
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "passCount": passed,
        "totalCount": total,
        "rows": rows,
        "independentRecompute": recompute,
        "consoleErrors": facts.get("consoleErrors", []),
    }
    (HERE / "curve-check.json").write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")

    # H3 诚实口径：区分「stage 有序列 → 具体算法」（a70e9bf 修复后正例）与
    # 「stage 为空 → UNKNOWN/判定不可用」（修复前 RH-0015 形态），不再无条件写「stageEvents 为空」。
    stage_honest_lines: list[str] = []
    if stmts:
        r0 = stmts[0].get("reconstruction") or {}
        t0id = r0.get("tableId") or {}
        evs = r0.get("stageEvents") or []
        reasons = [x.get("code") for x in (r0.get("unavailableReasons") or [])]
        if evs:
            stage_honest_lines.append(
                f"- 语句 #1 `reconstruction.actualAlgorithm={r0.get('actualAlgorithm')}`、"
                f"`judgementStatus={r0.get('judgementStatus')}`、`stageEvents={len(evs)}` 条"
                "（StageEvidenceWatcher 100ms 旁路轮询累积 + history_long 合并去重；"
                "DOM 逐条核对见上表与 `facts.json -> stageSequence`，关键帧 `10b/10c/10d`）："
                "算法细分显示具体算法药丸；TABLE_ID "
                f"{t0id.get('before')}→{t0id.get('after')} 仍只表述「表被重建了」，"
                "COPY/INPLACE_REBUILD 结论来自 stage 序列与探针返回，不由 TABLE_ID 变化反推（H3）。"
            )
        else:
            stage_honest_lines.append(
                f"- 语句 #1 `reconstruction.actualAlgorithm={r0.get('actualAlgorithm')}`、`stageEvents` 为空"
                f"（unavailableReasons={reasons}）：按 H3 只表述「表被重建了」（TABLE_ID "
                f"{t0id.get('before')}→{t0id.get('after')}）与探针支持矩阵，算法细分显示「判定不可用」。"
            )

    md = [
        f"# VS-7 画面数值 × 报告 JSON 核对表（{run_code}，修复后重录版）",
        "",
        f"- 生成时间（UTC）：{payload['generatedAt']}",
        f"- 核对结果：**{passed}/{total} PASS**；浏览器 console/pageerror：{len(facts.get('consoleErrors', []))} 条",
        "- 画面文本由 Playwright 从真实 DOM 采集（`facts.json`），JSON 为 `GET /api/runs/" + run_code + "` 原始响应（`" + run_code + ".json`）。",
        "- 匹配方式：数字按 zh-CN 格式化归一化（去千分位逗号、U+2212 负号）后比对，允许格式化容差；标注类条目要求逐字格式一致。",
        "",
        "| # | 核对项 | JSON 字段 | JSON 值 | 画面来源 | 画面摘录 | 结果 |",
        "|---|---|---|---|---|---|---|",
    ]
    for i, r in enumerate(rows, 1):
        excerpt = r["uiExcerpt"].replace("|", "\\|").replace("\n", " ")
        md.append(
            f"| {i} | {r['item']} | `{r['jsonPath']}` | `{str(r['jsonValue']).replace('|', '\\|')}` | {r['uiSource']} | {excerpt} | {r['match']} |"
        )
    md += [
        "",
        "## 独立复算（Python 直接读 `series[]`，不经过前端）",
        "",
        "```json",
        json.dumps(recompute, ensure_ascii=False, indent=2),
        "```",
        "",
        "## 诚实口径备注",
        "",
        (
            f"- 本次 `peakMdlPending={wi.get('peakMdlPending')}`、`peakLockWaits={wi.get('peakLockWaits')}`："
            + (
                "MDL 子图确实出现排队峰值，塌陷窗口与 DDL 等待（含锁/MDL 排队 + 重建执行）同时发生；"
                "但 QPS 谷底由 FORCE 重建期资源竞争与排队共同造成，不得单因断言为「主要为 MDL 排队」。"
                if (wi.get("peakMdlPending") or 0) > 0
                else "MDL 排队峰值为 0，塌陷来自 FORCE 重建窗口的资源竞争与 DDL 执行本身，**不是 MDL 排队**；"
                "画面「两个时间口径」文案在 MDL 峰值为 0 时明确这样表述，不得写成「主要为 MDL 排队」。"
            )
        ),
        f"- 恢复判据唯一事实源：`{crit}`；前端恢复线百分比/连续点数均从该字符串解析，无前端硬编码。",
        f"- 环境指纹完整度 `fingerprint.complete={fp.get('complete')}`，并发度 `{fp.get('concurrency', wi.get('threads'))}`（= sysbench threads）。",
        *stage_honest_lines,
        "- 关键帧：`10-statement.png`（语句卡与算法药丸）、`10b-algo-stage.png`（INPLACE_REBUILD 药丸与展开序列同框）、"
        "`10c-stage-tail.png`（序列尾部与采集口径脚注）、`10d-stage-full.png`（整段序列元素截图，全条目物证）；"
        "另补采 `09b-impact-client.png`（客户端 QPS 口径 + sysbench 版本注记）、`09c-impact-p99.png`（P99 延迟口径）。",
        "",
    ]
    (HERE / "CURVE-CHECK.md").write_text("\n".join(md), encoding="utf-8")
    print(f"CURVE_CHECK {passed}/{total} PASS -> CURVE-CHECK.md", flush=True)


if __name__ == "__main__":
    main()
