# -*- coding: utf-8 -*-
"""
VS-9 定稿录制 + 画面↔JSON 逐项核对（repeat=3 / durationS=20 / warmupS=10）。

与 VS-7 的区别：测量与录制分离——
  1. run-repeat3.mjs 提交唯一的 repeat=3 批次并落盘 <RUN_CODE>.json（串行基准）；
  2. 本脚本只对该已完成的真实 run 做只读重放录制（不再提交新 run、不起新负载），
     因此片子里每个数字都能绑定到同一份落盘 JSON，且不会产生第二个计时批次。

片子连续呈现（同一视频内按叙事顺序滚动）：
  可比性标注(.cmp-scope) -> QPS 掉点曲线(#sec-impact) -> INPLACE_REBUILD 药丸 +
  Stage 证据序列展开(#sec-statements) -> 三次重复汇总(#sec-repeat：批次条/原始观测/中位数+区间)
  -> 环境指纹。

产出（与脚本同目录）：
  videos/vs9-final-repeat3-1440.webm
  shots/*.png
  timeline.json / facts.json / film-manifest.json
  checklist.json / CHECKLIST.md        画面 DOM ↔ 落盘 JSON 逐项核对（含 repeat stats 独立复算）
  window-findings.json / WINDOW-20S-FINDINGS.md   20s 窗口是否有效的诚实诊断

用法：
  python record_vs9.py <RUN_CODE> [--base http://localhost:18080]
  python record_vs9.py --smoke [--base http://localhost:18080]   # 入口页 + 旧 fixture 兜底截图，不录制
"""
from __future__ import annotations

import argparse
import json
import re
import statistics
import sys
import time
import urllib.request
from datetime import datetime, timezone, timedelta
from pathlib import Path

from playwright.sync_api import sync_playwright

HERE = Path(__file__).resolve().parent
SHOTS = HERE / "shots"
VIDEOS = HERE / "videos"
SHOTS.mkdir(exist_ok=True)
VIDEOS.mkdir(exist_ok=True)

CST = timezone(timedelta(hours=8))

# VS-13：B 段（报告只读重放）紧凑停留；与 A 段（入口+等待 ~28s）拼接后总片目标 ~2:30。
DWELL = {
    "hero": 4000,
    "comparability": 10500,
    "curve": 18000,
    "statement": 5500,
    "stage_algo": 12500,
    "stage_scroll": 9000,
    "stage_tail": 10000,
    "repeat_scope": 10000,
    "repeat_rows": 10500,
    "repeat_stats": 15000,
    "environment": 7000,
}

REQUIRED_COVERAGE = [
    ("comparability", "02-comparability.png", ".cmp-scope", "测量时刻（含时区）+ 批次父 runCode + 批次内可比声明"),
    ("qps_curve", "03-impact-curve.png", "#sec-impact .chart-svg", "QPS 掉点曲线 + 谷底/跌幅/恢复标注"),
    ("inplace_rebuild", "05-algo-stage.png", "#sec-statements .statement", "INPLACE_REBUILD 药丸与展开 stage 序列同框"),
    ("stage_evidence", "07-stage-full.png", "details.stage-seq .stage-seq__item", "全部 stage 条目元素截图（条数绑 JSON）"),
    ("repeat_summary", "10-repeat-stats.png", "#sec-repeat .repeat__block", "三次重复：原始观测 + 中位数/最小/最大/极差"),
]


def norm(s: str | None) -> str:
    if not s:
        return ""
    return re.sub(r"\s+", " ", str(s).replace(",", "").replace("−", "-")).strip()


def f1(v) -> str:
    return "—" if v is None else f"{float(v):.1f}"


def f2(v) -> str:
    return "—" if v is None else f"{float(v):.2f}"


def fms(v) -> str:
    if v is None:
        return "—"
    v = float(v)
    return f"{round(v)} ms" if v < 1000 else f"{v / 1000:.2f} s"


def contains_num(text: str, expected: float, tol: float, *, allow_abs: bool = False) -> tuple[bool, str | None]:
    for tok in re.findall(r"-?\d+(?:\.\d+)?", text):
        try:
            actual = float(tok)
            if abs(actual - float(expected)) <= tol or (allow_abs and abs(abs(actual) - abs(float(expected))) <= tol):
                return True, tok
        except ValueError:
            continue
    return False, None


def parse_iso(iso: str | None) -> datetime | None:
    if not iso:
        return None
    try:
        s = iso.replace("Z", "+00:00")
        return datetime.fromisoformat(s)
    except ValueError:
        return None


def measured_display(iso: str | None) -> str | None:
    """与前端 fmtMeasuredAt 同口径：转 Asia/Shanghai 后 zh-CN 日期时间（/ 分隔）。"""
    dt = parse_iso(iso)
    if dt is None:
        return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=CST)  # 后端新字段必带偏移；裸时间按 +08:00 解释仅用于比对
    return dt.astimezone(CST).strftime("%Y/%m/%d %H:%M:%S")


def fetch_json(base: str, code: str) -> dict:
    with urllib.request.urlopen(f"{base}/api/runs/{code}", timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))


# --------------------------------------------------------------------------- smoke
def run_smoke(base: str) -> None:
    """任务2/旧报告兜底：真实入口截图 + ?fixture=1 旧快照可比性兜底截图（不录制、不起负载）。"""
    out: dict = {"base": base, "at": datetime.now(timezone.utc).isoformat()}
    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True)
        page = browser.new_page(viewport={"width": 1440, "height": 900}, locale="zh-CN", timezone_id="Asia/Shanghai")
        errors: list[str] = []
        page.on("console", lambda m: errors.append(f"console.{m.type}: {m.text}") if m.type == "error" else None)
        page.on("pageerror", lambda e: errors.append(f"pageerror: {e}"))

        page.goto(base + "/", wait_until="networkidle")
        page.wait_for_selector("#sql-input", timeout=30000)
        page.wait_for_function(
            "fetch('/api/target').then(r=>r.json()).then(t=>t.reachable===true).catch(()=>false)",
            timeout=30000,
        )
        page.wait_for_timeout(1200)
        page.screenshot(path=str(SHOTS / "00-entry.png"))
        out["entry"] = {"title": page.title(), "hasSqlInput": True}

        # 旧版报告（VS-9 之前的真实快照，无 measurementContext）：必须走兜底表达。
        page.goto(base + "/runs/RH-20261217-0020?fixture=1", wait_until="networkidle")
        page.wait_for_selector(".cmp-scope", timeout=30000)
        page.wait_for_timeout(1200)
        page.screenshot(path=str(SHOTS / "legacy-fallback.png"), full_page=False)
        out["legacyComparability"] = page.evaluate(
            """() => {
                const root = document.querySelector('.cmp-scope');
                return {
                    text: root?.innerText || null,
                    legacyBadge: !!root?.querySelector('.cmp-scope__legacy'),
                    items: Array.from(root?.querySelectorAll('.cmp-item') || []).map(e => e.innerText),
                    title: root?.querySelector('.cmp-scope__notice .callout__title')?.textContent.trim(),
                };
            }"""
        )
        out["consoleErrors"] = errors
        browser.close()
    (HERE / "smoke-facts.json").write_text(json.dumps(out, ensure_ascii=False, indent=2), encoding="utf-8")
    print("SMOKE_DONE -> shots/00-entry.png, shots/legacy-fallback.png, smoke-facts.json")
    if errors:
        print("CONSOLE_ERRORS:", errors)


# --------------------------------------------------------------------------- record
def run_record(base: str, run_code: str) -> None:
    parent_file = HERE / f"{run_code}.json"
    if parent_file.exists():
        view = json.loads(parent_file.read_text(encoding="utf-8"))
    else:
        view = fetch_json(base, run_code)
        parent_file.write_text(json.dumps(view, ensure_ascii=False, indent=2), encoding="utf-8")

    timeline: list[dict] = []
    facts: dict = {"base": base, "runCode": run_code}
    errors: list[str] = []
    t0 = time.monotonic()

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
        )
        page = context.new_page()
        page.on("console", lambda m: errors.append(f"console.{m.type}: {m.text}") if m.type == "error" else None)
        page.on("pageerror", lambda e: errors.append(f"pageerror: {e}"))
        video = page.video

        video_path: Path | None = None
        record_error: str | None = None
        try:
            page.goto(f"{base}/runs/{run_code}", wait_until="networkidle")
            page.wait_for_selector(".report-hero", timeout=60000)
            page.wait_for_timeout(1800)
            page.screenshot(path=str(SHOTS / "01-hero.png"))
            facts["hero"] = page.evaluate("() => document.querySelector('.report-hero')?.innerText?.slice(0,2200) || ''")
            mark("01-hero", "报告 hero（父报告正文=R1 真实报告 + repeatMeasurement 汇总）")
            page.wait_for_timeout(DWELL["hero"])

            # ---- VS-9 可比性标注 ----
            page.locator(".cmp-scope").scroll_into_view_if_needed()
            page.wait_for_timeout(900)
            page.screenshot(path=str(SHOTS / "02-comparability.png"))
            facts["comparability"] = page.evaluate(
                """() => {
                    const root = document.querySelector('.cmp-scope');
                    if (!root) return null;
                    return {
                        text: root.innerText,
                        legacy: !!root.querySelector('.cmp-scope__legacy'),
                        items: Array.from(root.querySelectorAll('.cmp-item')).map(e => e.innerText.replace(/\\s+/g,' ').trim()),
                        title: root.querySelector('.cmp-scope__notice .callout__title')?.textContent.trim() || '',
                        notice: root.querySelector('.cmp-scope__notice')?.innerText || '',
                    };
                }"""
            )
            mark("02-comparability", "测量时刻含时区 + 批次父 runCode + 仅批次内可比声明")
            page.wait_for_timeout(DWELL["comparability"])

            # ---- QPS 曲线 ----
            page.evaluate("() => document.querySelector('#sec-impact')?.scrollIntoView({behavior:'smooth', block:'start'})")
            page.wait_for_selector("#sec-impact .chart-svg", timeout=15000)
            page.wait_for_timeout(3000)
            page.screenshot(path=str(SHOTS / "03-impact-curve.png"))
            facts["impact"] = page.evaluate(
                """() => ({
                    section: document.querySelector('#sec-impact')?.innerText?.slice(0, 9000) || '',
                    subtitle: document.querySelector('#sec-impact .chart-subtitle')?.textContent?.trim() || '',
                    legend: document.querySelector('#sec-impact .chart-legend')?.innerText || '',
                    ddlLabel: document.querySelector('#sec-impact .chart-ddl-label')?.textContent?.trim() || '',
                    annos: Array.from(document.querySelectorAll('#sec-impact .chart-anno')).map(e=>e.textContent.trim()),
                    svgs: Array.from(document.querySelectorAll('#sec-impact .chart-svg')).map(e=>e.getAttribute('aria-label')),
                    dgrid: document.querySelector('#sec-impact .dgrid')?.innerText || '',
                    peakRow: document.querySelector('#sec-impact .peak-row')?.innerText || ''
                })"""
            )
            mark("03-impact-curve", f"曲线标注 {facts['impact']['annos']}")
            page.wait_for_timeout(DWELL["curve"])

            # ---- 语句卡 + 算法药丸 ----
            stmt = page.locator("#sec-statements .statement").first
            stmt.scroll_into_view_if_needed()
            page.wait_for_timeout(900)
            page.screenshot(path=str(SHOTS / "04-statement.png"))
            facts["statement"] = stmt.inner_text()[:12000]
            mark("04-statement", "语句级结论")
            page.wait_for_timeout(DWELL["statement"])

            # ---- Stage 序列展开（硬断言，禁止吞掉缺失） ----
            stage_section = page.locator("#sec-statements section[aria-label='Stage 证据序列']").first
            stage_section.wait_for(state="visible", timeout=15000)
            stage_details = stage_section.locator("details.stage-seq")
            assert stage_details.count() == 1, "缺少 details.stage-seq"
            stage_details.locator("summary").click()
            page.wait_for_function(
                "() => document.querySelector('#sec-statements details.stage-seq')?.hasAttribute('open') === true",
                timeout=5000,
            )
            page.wait_for_timeout(500)
            stage_items = stage_details.locator(".stage-seq__item")
            stage_n = stage_items.count()
            assert stage_n > 0, "stage 序列条目为 0"

            page.evaluate(
                """() => {
                    const blocks = document.querySelectorAll('#sec-statements .statement .verdict-block');
                    for (const b of blocks) {
                        if (b.innerText.includes('算法细分')) { b.scrollIntoView({block:'start'}); break; }
                    }
                    window.scrollBy(0, -64);
                }"""
            )
            page.wait_for_timeout(650)
            page.screenshot(path=str(SHOTS / "05-algo-stage.png"))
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
                        algoText: (algoBlock?.innerText || '').slice(0, 900),
                    };
                }"""
            )
            facts["stageSequence"] = stage_facts
            assert "INPLACE_REBUILD" in norm(stage_facts["algoText"]), f"同框帧未见 INPLACE_REBUILD: {stage_facts['algoText']!r}"
            mark("05-algo-stage", f"INPLACE_REBUILD 与展开序列同框；DOM stage 条数={stage_facts['count']}")
            page.wait_for_timeout(DWELL["stage_algo"])

            # 序列中段滚动
            page.evaluate("() => window.scrollBy(0, 520)")
            page.wait_for_timeout(700)
            page.screenshot(path=str(SHOTS / "06-stage-mid.png"))
            mark("06-stage-mid", "stage 序列中段")
            page.wait_for_timeout(DWELL["stage_scroll"])

            stage_details.evaluate("el => el.scrollIntoView({block:'end'})")
            page.wait_for_timeout(800)
            page.screenshot(path=str(SHOTS / "07-stage-tail.png"))
            stage_section.screenshot(path=str(SHOTS / "07-stage-full.png"))
            mark("07-stage-tail", "stage 尾部 + 全条目元素截图 07-stage-full.png")
            page.wait_for_timeout(DWELL["stage_tail"])

            # ---- 重复测量汇总 ----
            page.evaluate("() => document.querySelector('#sec-repeat')?.scrollIntoView({behavior:'smooth', block:'start'})")
            page.wait_for_timeout(900)
            page.screenshot(path=str(SHOTS / "08-repeat-top.png"))
            facts["repeat"] = page.evaluate(
                """() => {
                    const sec = document.querySelector('#sec-repeat');
                    if (!sec) return null;
                    return {
                        scope: sec.querySelector('.repeat__scope')?.innerText || '',
                        meta: sec.querySelector('.repeat__meta')?.innerText || '',
                        blocks: Array.from(sec.querySelectorAll('.repeat__block')).map(b => ({
                            heading: b.querySelector('.repeat__h')?.textContent.replace(/\\s+/g,' ').trim() || '',
                            headers: Array.from(b.querySelectorAll('thead th')).map(th => th.textContent.trim()),
                            rows: Array.from(b.querySelectorAll('tbody tr')).map(tr =>
                                Array.from(tr.querySelectorAll('td')).map(td => td.innerText.replace(/\\s+/g,' ').trim())),
                        })),
                    };
                }"""
            )
            mark("08-repeat-top", "批次身份条 + 可比性声明 + 计数")
            page.wait_for_timeout(DWELL["repeat_scope"])

            page.locator("#sec-repeat .repeat__block").first.scroll_into_view_if_needed()
            page.wait_for_timeout(700)
            page.screenshot(path=str(SHOTS / "09-repeat-attempts.png"))
            mark("09-repeat-attempts", "三轮原始观测（含每轮测量时刻）")
            page.wait_for_timeout(DWELL["repeat_rows"])

            stats_block = page.locator("#sec-repeat .repeat__block").nth(1)
            if stats_block.count() > 0:
                stats_block.scroll_into_view_if_needed()
                page.wait_for_timeout(700)
            page.screenshot(path=str(SHOTS / "10-repeat-stats.png"))
            mark("10-repeat-stats", "汇总统计：中位数/最小/最大/极差/标准差")
            page.wait_for_timeout(DWELL["repeat_stats"])

            # ---- 环境指纹：确定性停在六要素/克隆校验，复现命令证物块留在视口外 ----
            page.evaluate(
                """() => {
                    const el = document.querySelector('#sec-environment');
                    if (!el) return;
                    document.documentElement.style.scrollBehavior = 'auto';
                    const top = el.getBoundingClientRect().top + window.scrollY - 170;
                    window.scrollTo(0, Math.max(0, top));
                }"""
            )
            page.wait_for_timeout(900)
            page.screenshot(path=str(SHOTS / "11-environment.png"))
            facts["environment"] = page.evaluate(
                "() => document.querySelector('#sec-environment')?.innerText?.slice(0,12000) || ''"
            )
            mark("11-environment", "环境指纹六要素 + sql_mode")
            page.wait_for_timeout(DWELL["environment"])

        except Exception as exc:  # noqa: BLE001
            record_error = repr(exc)
            errors.append(f"recording-exception: {record_error}")
            try:
                page.screenshot(path=str(SHOTS / "99-error.png"))
            except Exception:
                pass
        finally:
            total = round(time.monotonic() - t0, 2)
            timeline.append({"shot": "__end__", "atSec": total})
            (HERE / "timeline.json").write_text(json.dumps(timeline, ensure_ascii=False, indent=2), encoding="utf-8")
            facts["timeline"] = timeline
            facts["consoleErrors"] = errors
            (HERE / "facts.json").write_text(json.dumps(facts, ensure_ascii=False, indent=2), encoding="utf-8")
            # 视频必须在 context.close() 后才 finalized；不依赖 video.path()。
            try:
                context.close()
            finally:
                browser.close()

    target = VIDEOS / "clip-b-report-replay.webm"  # VS-13：B 段；由 record_final.py 与 A 段拼接
    candidates = [p for p in VIDEOS.glob("*.webm") if p.resolve() != target.resolve()]
    if candidates:
        video_path = max(candidates, key=lambda p: p.stat().st_mtime)
        if target.exists():
            target.unlink()
        import shutil

        shutil.move(str(video_path), str(target))
        print(f"VIDEO={target} ({target.stat().st_size} B)", flush=True)
    else:
        errors.append("video-missing: context 关闭后未发现 .webm")

    build_checks(run_code, view, facts, timeline, errors)
    print(f"TOTAL_SEC={timeline[-1]['atSec']:.1f}")
    if errors:
        print("ERRORS:")
        for e in errors:
            print(" -", e)
    if record_error:
        sys.exit(3)


# --------------------------------------------------------------------------- checks
def median(a: list[float]) -> float:
    s = sorted(a)
    n = len(s)
    return s[(n - 1) // 2] if n % 2 else (s[n // 2 - 1] + s[n // 2]) / 2


def stddev(a: list[float]) -> float | None:
    if len(a) < 2:
        return None
    m = sum(a) / len(a)
    return statistics.sqrt(sum((x - m) ** 2 for x in a) / (len(a) - 1))


def fmt_stat(v, key: str) -> str:
    if v is None:
        return "—"
    if key in ("dropPct", "recoverySeconds"):
        return f"{float(v):.1f}"
    if key.endswith("Ms") or key.startswith("peak"):
        return str(int(round(float(v))))
    return f"{float(v):.2f}"


def build_checks(run_code: str, view: dict, facts: dict, timeline: list, errors: list[str]) -> None:
    report = view.get("report") or {}
    rm = report.get("repeatMeasurement") or {}
    mc = report.get("measurementContext")
    wi = report.get("workloadImpact") or {}
    stmts = report.get("statements") or []
    s0 = stmts[0] if stmts else {}
    recon = s0.get("reconstruction") or {}
    rows: list[dict] = []

    def add(item, json_path, json_value, ui_source, ui_text, ok, found=None):
        rows.append({
            "item": item, "jsonPath": json_path, "jsonValue": json_value,
            "uiSource": ui_source, "uiExcerpt": norm(ui_text)[:260],
            "match": "PASS" if ok else "FAIL", "matchedToken": found,
        })

    cmp_f = facts.get("comparability") or {}
    cmp_text = norm(cmp_f.get("text"))
    repeat_f = facts.get("repeat") or {}
    repeat_text = norm(json.dumps(repeat_f, ensure_ascii=False))
    impact = facts.get("impact") or {}
    metrics_text = norm(" ".join(facts.get("statement", "").split()))
    statement_text = norm(facts.get("statement"))
    env_text = norm(facts.get("environment"))
    stage_f = facts.get("stageSequence") or {}
    stage_text = norm(stage_f.get("algoText")) + " " + statement_text

    # 1) 终态 + VS-9 可比性上下文
    add("运行终态", "status", view.get("status"), "01-hero", facts.get("hero", "")[:160],
        view.get("status") == "SUCCEEDED", view.get("status"))
    if mc:
        add("measurementContext.measuredAt 带偏移", "report.measurementContext.measuredAt", mc.get("measuredAt"),
            "02-comparability .cmp-item", cmp_text,
            bool(re.search(r"[+-]\d{2}:\d{2}$|Z$", mc.get("measuredAt") or "")), mc.get("measuredAt"))
        expect_local = measured_display(mc.get("measuredAt"))
        add("测量时刻本地值上屏", "measurementContext.measuredAt(转换 Asia/Shanghai)", expect_local,
            ".cmp-scope 第 1 格", cmp_text, bool(expect_local and expect_local in cmp_text), expect_local)
        add("时区标识上屏", "measurementContext.zoneId", mc.get("zoneId"),
            ".cmp-scope 第 1 格后缀", cmp_text, bool(mc.get("zoneId") and mc["zoneId"] in cmp_text), mc.get("zoneId"))
        add("批次标识=父 runCode", "measurementContext.batchId", mc.get("batchId"),
            ".cmp-scope 第 2 格 + RepeatSummary 批次条", cmp_text + " " + repeat_text,
            mc.get("batchId") == run_code and run_code in cmp_text, mc.get("batchId"))
        add("父报告 parentRunCode 为空", "measurementContext.parentRunCode", mc.get("parentRunCode"),
            "父报告不应出现「第 i/n 轮子 run」", cmp_text, not mc.get("parentRunCode"), mc.get("parentRunCode"))
        add("repeatCount=3", "measurementContext.repeatCount", mc.get("repeatCount"),
            ".cmp-scope 批次归属「共 3 轮」", cmp_text, mc.get("repeatCount") == 3 and "共 3 轮" in cmp_text,
            mc.get("repeatCount"))
        notice = mc.get("notice") or ""
        add("批次内可比声明（后端文案）", "measurementContext.notice", notice[:80],
            ".cmp-scope__notice 标题+正文", cmp_text,
            "本结果仅在本次批次内可比" in notice and "本结果仅在本次批次内可比" in cmp_text,
            "本结果仅在本次批次内可比")
    else:
        add("measurementContext 存在（新 run 必须有）", "report.measurementContext", None,
            ".cmp-scope", cmp_text, False, "MISSING")

    # Markdown 同步包含可比性节
    md = report.get("markdown") or ""
    add("Markdown 含测量时刻与可比性节", "report.markdown", f"{len(md)} chars",
        "MarkdownRenderer appendMeasurementContext", md[:4000],
        "测量时刻与可比性" in md and (mc is None or (mc.get("batchId") or "") in md),
        "测量时刻与可比性" if "测量时刻与可比性" in md else "SECTION_MISSING")

    # 2) RepeatSummary 批次条
    add("repeat 块存在", "report.repeatMeasurement", f"requested={rm.get('requestedRepeats')}",
        "#sec-repeat", repeat_text, bool(rm), str(rm.get("requestedRepeats")))
    add("请求/完成/样本=3", "requestedRepeats/completedRepeats/sampleCount",
        f"{rm.get('requestedRepeats')}/{rm.get('completedRepeats')}/{rm.get('sampleCount')}",
        ".repeat__meta dgrid", repeat_text,
        rm.get("requestedRepeats") == 3 and rm.get("completedRepeats") == 3 and rm.get("sampleCount") == 3,
        f"{rm.get('requestedRepeats')}/{rm.get('completedRepeats')}/{rm.get('sampleCount')}")
    add("可比性状态", "comparabilityStatus", rm.get("comparabilityStatus"),
        ".repeat__meta 跨轮指纹药丸", repeat_text,
        rm.get("comparabilityStatus") == "COMPARABLE", rm.get("comparabilityStatus"))
    add("批次条 batchId", "repeatMeasurement.batchId", rm.get("batchId"),
        ".repeat__scope-grid 第 1 格", repeat_text,
        rm.get("batchId") == run_code and run_code in repeat_text, rm.get("batchId"))
    add("批次窗口起止上屏", "batchStartedAt/batchFinishedAt",
        f"{rm.get('batchStartedAt')} -> {rm.get('batchFinishedAt')}",
        ".repeat__scope-grid 第 2 格", repeat_text,
        bool(rm.get("batchStartedAt") and rm.get("batchFinishedAt")
             and measured_display(rm["batchStartedAt"]) in repeat_text
             and measured_display(rm["batchFinishedAt"]) in repeat_text),
        "window rendered")
    add("批次时区上屏", "repeatMeasurement.zoneId", rm.get("zoneId"),
        ".repeat__scope-grid 第 3 格", repeat_text,
        bool(rm.get("zoneId") and rm["zoneId"] in repeat_text), rm.get("zoneId"))
    add("批次声明上屏", "repeatMeasurement.comparabilityNotice", (rm.get("comparabilityNotice") or "")[:60],
        ".repeat__scope-notice", repeat_text,
        "本结果仅在本次批次内可比" in (rm.get("comparabilityNotice") or "")
        and "本结果仅在本次批次内可比" in repeat_text, "notice")

    # 3) 各轮原始观测行（runCode + 测量时刻）
    attempts = rm.get("attempts") or []
    add("原始观测行数=3", "repeatMeasurement.attempts.length", len(attempts),
        ".repeat__block 第 1 张表 tbody tr", repeat_text, len(attempts) == 3, str(len(attempts)))
    for a in attempts:
        code = a.get("runCode")
        add(f"原始行 {code}", "attempts[].runCode/status", f"{code}/{a.get('status')}",
            "原始观测表前 3 列", repeat_text, bool(code and code in repeat_text and a.get("status") in repeat_text),
            code)
        md_txt = measured_display(a.get("measuredAt"))
        add(f"测量时刻 {code}", "attempts[].measuredAt", a.get("measuredAt"),
            "原始观测表「测量时刻」列", repeat_text,
            bool(a.get("measuredAt") and md_txt and md_txt in repeat_text), md_txt)

    # 4) stats 独立复算 + DOM 上屏（中位数/区间）
    key_map = {
        "dropPct": ("dropPct", False), "baselineQps": ("baselineQps", False),
        "troughQps": ("troughQps", False), "recoverySeconds": ("recoverySeconds", False),
        "ddlWaitedClientMs": ("ddlWaitedClientMs", False), "peakMdlPending": ("peakMdlPending", False),
        "peakLockWaits": ("peakLockWaits", False),
        "statementElapsedClientMs": ("statementElapsedClientMs", False),
        "wallDurationMs": ("wallDurationMs", True),
    }
    stats = rm.get("stats") or {}
    for key, (jk, is_wall) in key_map.items():
        vals = []
        for a in attempts:
            if a.get("status") != "SUCCEEDED":
                continue
            v = a.get("wallDurationMs") if is_wall else (a.get("metrics") or {}).get(jk)
            if v is not None:
                vals.append(float(v))
        st = stats.get(key)
        if not vals:
            add(f"stats.{key} 无原始值", f"stats.{key}", None, "汇总表", repeat_text, st is None, "absent-ok")
            continue
        exp = {
            "n": len(vals), "median": median(vals), "min": min(vals), "max": max(vals),
            "range": max(vals) - min(vals) if len(vals) >= 3 else None,
            "sampleStddev": stddev(vals),
        }
        ok_json = bool(st) and st.get("n") == exp["n"] and abs(float(st["median"]) - exp["median"]) < 1e-4 \
            and abs(float(st["min"]) - exp["min"]) < 1e-4 and abs(float(st["max"]) - exp["max"]) < 1e-4 \
            and (exp["range"] is None or abs(float(st["range"]) - exp["range"]) < 1e-4)
        add(f"stats.{key} 后端值=独立复算", f"stats.{key}",
            {k: (round(v, 4) if isinstance(v, float) else v) for k, v in exp.items() if k != "sampleStddev"},
            "verify-repeat-stats 口径", json.dumps(st, ensure_ascii=False), ok_json,
            "MATCH" if ok_json else "MISMATCH")
        # DOM：中位数与极差按前端格式化口径出现在汇总表
        med_tok = fmt_stat(exp["median"], key)
        range_tok = fmt_stat(exp["range"], key) if exp["range"] is not None else None
        ok_dom = med_tok in repeat_text and (range_tok is None or range_tok in repeat_text)
        add(f"stats.{key} 中位数/极差上屏", f"stats.{key}.median/range",
            f"median={med_tok} range={range_tok}", "汇总统计表单元格", repeat_text, ok_dom,
            f"{med_tok}/{range_tok}")

    # 5) QPS 曲线核心值（父报告 = R1 实测）
    base, trough, drop, rec_s = wi.get("baselineQps"), wi.get("troughQps"), wi.get("dropPct"), wi.get("recoverySeconds")
    annos = [norm(a) for a in (impact.get("annos") or [])]
    anno_text = norm(" | ".join(annos))
    if drop is not None:
        ok, tok = contains_num(norm(impact.get("section")) + " " + metrics_text, float(drop), 0.05, allow_abs=True)
        add("QPS 跌幅", "workloadImpact.dropPct", drop, "#sec-impact + hero", impact.get("section", "")[:300], ok, tok)
    if base is not None:
        ok, tok = contains_num(norm(impact.get("section")), float(base), 0.01)
        add("基线 QPS", "workloadImpact.baselineQps", base, "#sec-impact", impact.get("section", "")[:300], ok, tok)
    if trough is not None:
        ok, tok = contains_num(norm(impact.get("section")) + " " + anno_text, float(trough), 0.01)
        add("谷底 QPS", "workloadImpact.troughQps", trough, "曲线标注", anno_text, ok, tok)
        expect_anno = f"谷底 {f2(trough)}"
        add("谷底标注逐字", "troughQps 格式化", expect_anno, "SVG .chart-anno--accent", anno_text,
            any(f2(trough) in a and "谷底" in a for a in annos), expect_anno)
    impact_section_norm = norm(impact.get("section"))
    if rec_s is None:
        # 诚实绑定 null：父报告 R1 恢复检测器未检出，UI 必须以「—/未」表达，禁止补造数字。
        recovery_ui_ok = ("恢复" in impact_section_norm) and ("—" in impact_section_norm or "未" in impact_section_norm)
        add("恢复秒数（R1 未检出，诚实 null）", "workloadImpact.recoverySeconds", None,
            "#sec-impact 恢复指标/标注", impact_section_norm[:500], recovery_ui_ok, "null->—/未")
    else:
        ok_rec, rec_tok = contains_num(impact_section_norm, float(rec_s), 0.11)
        add("恢复秒数", "workloadImpact.recoverySeconds", rec_s, "#sec-impact", impact_section_norm[:500],
            ok_rec, rec_tok)
    add("DDL 客户端等待", "workloadImpact.ddlWaitedClientMs", wi.get("ddlWaitedClientMs"),
        "语句卡/指标", statement_text,
        wi.get("ddlWaitedClientMs") is not None
        and contains_num(statement_text, round(float(wi["ddlWaitedClientMs"]) / 1000, 2), 0.02)[0],
        str(wi.get("ddlWaitedClientMs")))
    fp = wi.get("fingerprint") or {}
    add("指纹完整", "workloadImpact.fingerprint.complete", fp.get("complete"), "#sec-environment", env_text,
        fp.get("complete") is True, str(fp.get("complete")))
    add("并发度=8", "fingerprint.concurrency", fp.get("concurrency", wi.get("threads")),
        "#sec-environment + dgrid", env_text + " " + norm(impact.get("dgrid")),
        str(fp.get("concurrency", wi.get("threads"))) in env_text, str(fp.get("concurrency")))

    # 6) 算法 + stage 逐条
    algo = recon.get("actualAlgorithm")
    add("算法 INPLACE_REBUILD", "statements[0].reconstruction.actualAlgorithm", algo,
        "05-algo-stage 算法药丸", stage_text, algo == "INPLACE_REBUILD" and "INPLACE_REBUILD" in stage_text, algo)
    add("判决 AVAILABLE", "reconstruction.judgementStatus", recon.get("judgementStatus"),
        "算法块/语句卡", stage_text, recon.get("judgementStatus") == "AVAILABLE", recon.get("judgementStatus"))
    events = recon.get("stageEvents") or []
    ui_items = stage_f.get("items") or []
    add("stage 条数 DOM=JSON", "reconstruction.stageEvents.length", len(events),
        "details.stage-seq .stage-seq__item", f"ui={stage_f.get('count')}",
        stage_f.get("expanded") is True and stage_f.get("count") == len(events) == len(ui_items),
        f"json={len(events)} ui={stage_f.get('count')}")
    first_bad = None
    for i, ev in enumerate(events):
        ui_ev = ui_items[i] if i < len(ui_items) else None
        if ui_ev != ev and first_bad is None:
            first_bad = {"index": i + 1, "json": ev, "ui": ui_ev}
        add(f"stage #{i + 1:02d}", f"stageEvents[{i}]", ev, f".stage-seq__item[{i + 1}]",
            ui_ev or "（缺失）", ui_ev == ev, ui_ev)
    add("stage 逐条同序一致", "reconstruction.stageEvents", f"{len(events)} 条",
        "facts.stageSequence.items", json.dumps(first_bad, ensure_ascii=False) if first_bad else f"ALL_{len(events)}_MATCH",
        first_bad is None and len(ui_items) == len(events), "ALL_MATCH" if first_bad is None else "MISMATCH")

    # 7) 视频覆盖与时长
    total_sec = timeline[-1]["atSec"] if timeline else None
    for key, shot, selector, desc in REQUIRED_COVERAGE:
        on_disk = (SHOTS / shot).exists()
        add(f"视频要素 {key}", f"shots/{shot}", desc, f"视频时间线 + {selector}",
            f"shot_exists={on_disk}", on_disk, shot)
    add("片长目标约 150s（135-180s 可接受）", "timeline.__end__.atSec", total_sec,
        "videos/vs9-final-repeat3-1440.webm", str(total_sec),
        total_sec is not None and 135 <= total_sec <= 180, str(total_sec))

    passed = sum(1 for r in rows if r["match"] == "PASS")
    payload = {
        "runCode": run_code, "generatedAt": datetime.now(timezone.utc).isoformat(),
        "passCount": passed, "totalCount": len(rows), "consoleErrors": errors, "rows": rows,
    }
    (HERE / "checklist.json").write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")

    # ---------------- 20s 窗口诚实诊断 ----------------
    win_findings = diagnose_window(view)
    (HERE / "window-findings.json").write_text(json.dumps(win_findings, ensure_ascii=False, indent=2), encoding="utf-8")

    _w = report.get("workloadImpact") or {}
    md_lines = [
        f"# VS-9 画面 × JSON 核对表（{run_code}，repeat={rm.get('requestedRepeats')} / "
        f"durationS={_w.get('durationS')} / warmupS={_w.get('warmupS')}）", "",
        f"- 生成时间（UTC）：{payload['generatedAt']}",
        f"- 核对结果：**{passed}/{len(rows)} PASS**；console/pageerror：{len(errors)} 条",
        "- 测量：本核对绑定的 `" + run_code + "` 由 `run-repeat3.mjs` 串行提交（3 个一次性克隆轮次）；录制是对该已完成 run 的只读重放，未再产生计时负载。"
        "同目录另保留窗口探针批次 RH-20261218-0001（20s/10s，结论 INVALID_FOR_DEMO）及其全部 JSON/核对证据，两批数据均未挑选或改写。",
        "- 画面文本由 Playwright 从真实 DOM 采集（`facts.json`），JSON 为落盘的 `" + run_code + ".json`（另存 R1/R2/R3 子 run 响应）。",
        "- 数字比对：zh-CN 归一化（去逗号/U+2212），允许格式化容差；repeat stats 另用 Python 从 attempts 原始值独立复算。", "",
        "## 窗口有效性诊断（按本 run 真实配置；不挑数据）", "",
        f"- 结论：**{win_findings['verdict']}**",
    ]
    for line in win_findings["lines"]:
        md_lines.append(f"- {line}")
    md_lines += ["", "## 逐项核对", "",
                 "| # | 核对项 | JSON 字段 | JSON 值 | 画面来源 | 画面摘录 | 结果 |",
                 "|---|---|---|---|---|---|---|"]
    for i, r in enumerate(rows, 1):
        excerpt = r["uiExcerpt"].replace("|", "\\|").replace("\n", " ")
        jv = str(r["jsonValue"]).replace("|", "\\|").replace("\n", " ")
        md_lines.append(f"| {i} | {r['item']} | `{r['jsonPath']}` | `{jv}` | {r['uiSource']} | {excerpt} | {r['match']} |")
    md_lines += ["", "## 视频时间线", "", "| atSec | 镜头 | 说明 |", "|---:|---|---|"]
    for t in timeline:
        md_lines.append(f"| {t['atSec']} | {t['shot']} | {t.get('note', '').replace('|', '\\|')} |")
    (HERE / "CHECKLIST.md").write_text("\n".join(md_lines), encoding="utf-8")

    wf_md = ["# VS-9 20s 窗口诊断（机器事实 + 建议）", "", f"结论：**{win_findings['verdict']}**", ""]
    wf_md += [f"- {x}" for x in win_findings["lines"]]
    wf_md += ["", "```json", json.dumps(win_findings, ensure_ascii=False, indent=2), "```"]
    (HERE / "WINDOW-20S-FINDINGS.md").write_text("\n".join(wf_md), encoding="utf-8")

    manifest = {
        "runCode": run_code,
        "video": "videos/vs9-final-repeat3-1440.webm",
        "totalSec": total_sec,
        "requiredCoverage": [
            {"key": k, "shot": s, "selector": sel, "desc": d,
             "atSec": next((t["atSec"] for t in timeline if t["shot"] == s.split(".")[0]), None)}
            for k, s, sel, d in REQUIRED_COVERAGE
        ],
        "shots": sorted(p.name for p in SHOTS.glob("*.png")),
        "checklist": {"pass": passed, "total": len(rows)},
        "windowVerdict": win_findings["verdict"],
    }
    (HERE / "film-manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"CHECKLIST {passed}/{len(rows)} PASS -> CHECKLIST.md")
    print(f"WINDOW VERDICT: {win_findings['verdict']}")


def diagnose_window(view: dict) -> dict:
    """只依据落盘 JSON 判断 20s 窗口是否足以支撑稳定、可判的演示。"""
    report = view.get("report") or {}
    rm = report.get("repeatMeasurement") or {}
    wi = report.get("workloadImpact") or {}
    s0 = (report.get("statements") or [{}])[0]
    recon = s0.get("reconstruction") or {}
    lines: list[str] = []
    severe: list[str] = []
    warnings: list[str] = []

    dur = wi.get("durationS")
    win_ms = float(dur) * 1000 if dur is not None else None
    ddl_s, ddl_e = wi.get("ddlStartOffsetMs"), wi.get("ddlEndOffsetMs")
    if ddl_e is not None and win_ms is not None:
        inside = float(ddl_e) <= win_ms
        lines.append(f"sysbench 窗口 {dur}s（{win_ms:.0f} ms）；DDL 偏移 {ddl_s}→{ddl_e} ms；"
                     f"DDL 结束{'在' if inside else '**超出**'}负载窗口"
                     + ("" if inside else f"（超出 {float(ddl_e) - win_ms:.0f} ms）——负载在 DDL 完成前结束"))
        if not inside:
            severe.append("DDL_END_AFTER_WORKLOAD_WINDOW")

    series = [p for p in (wi.get("series") or []) if p.get("qps") is not None]
    if series:
        after_ddl = [p for p in series if ddl_e is not None and p["offsetMs"] >= ddl_e]
        after_win = [p for p in series if win_ms is not None and p["offsetMs"] > win_ms]
        lines.append(f"服务端差分 QPS 采样 {len(series)} 点（{series[0]['offsetMs']}→{series[-1]['offsetMs']} ms）；"
                     f"DDL 结束后 {len(after_ddl)} 点，负载窗口结束后 {len(after_win)} 点")
        if after_win:
            qs = [p["qps"] for p in after_win]
            lines.append(f"窗口结束后的采样 QPS：min={min(qs):.2f} max={max(qs):.2f}（无 sysbench 客户端压力，"
                         "这些点若进入谷底/恢复计算会把跌幅推向 ~100% 并污染恢复判据）")
            if max(qs) < (wi.get("baselineQps") or 0) * 0.1:
                warnings.append("POST_WINDOW_IDLE_POINTS_NEAR_ZERO")

    attempts = rm.get("attempts") or []
    rec_pairs = [(a.get("runCode"), (a.get("metrics") or {}).get("recoverySeconds")) for a in attempts]
    observed_rec = [r for _, r in rec_pairs if r is not None]
    rec = wi.get("recoverySeconds")
    recovered = wi.get("recovered")
    lines.append(f"R1（父报告正文）恢复：recovered={recovered} recoverySeconds={rec}；"
                 f"跌幅 dropPct={wi.get('dropPct')} 谷底 troughQps={wi.get('troughQps')} 基线 baselineQps={wi.get('baselineQps')}")
    drops = [(a.get("runCode"), (a.get("metrics") or {}).get("dropPct"),
              (a.get("metrics") or {}).get("recoverySeconds"), a.get("status")) for a in attempts]
    lines.append("三轮 drop/recovery/status：" + "；".join(f"{c}: drop={d}, rec={r}, {s}" for c, d, r, s in drops))
    if rec is None:
        if observed_rec:
            warnings.append("PARENT_R1_RECOVERY_NULL_BUT_BATCH_HAS_SAMPLES")
            lines.append(f"R1 恢复检测器未给出 recoverySeconds（连续点/阈值判据未满足，前端按 null 诚实显示 —）；"
                         f"R2/R3 恢复样本={observed_rec}，批次 recoverySeconds 统计 n={len(observed_rec)}（n<3 不评估极差）。")
        else:
            severe.append("RECOVERY_NOT_OBSERVED_ANY_ROUND")
    if rm.get("comparabilityStatus") != "COMPARABLE":
        severe.append("REPEAT_INCOMPARABLE")
    if any(a.get("status") != "SUCCEEDED" for a in attempts):
        severe.append("ATTEMPT_NOT_SUCCEEDED")

    algo = recon.get("actualAlgorithm")
    nstage = len(recon.get("stageEvents") or [])
    lines.append(f"R1 算法判定：actualAlgorithm={algo} judgementStatus={recon.get('judgementStatus')} stageEvents={nstage} 条")
    if algo != "INPLACE_REBUILD":
        severe.append("ALGO_NOT_INPLACE_REBUILD")
    if nstage < 10:
        warnings.append(f"STAGE_COUNT_LOW({nstage})")

    drop_vals = [d for _, d, _, _ in drops if d is not None]
    if len(drop_vals) >= 2 and (max(drop_vals) - min(drop_vals)) > 15:
        warnings.append(f"DROP_SPREAD_WIDE({min(drop_vals)}-{max(drop_vals)})")
        lines.append(f"三轮跌幅极差 {max(drop_vals) - min(drop_vals):.1f} 个百分点，离散偏大（真实观测，不挑数）")

    if severe:
        verdict = "INVALID_FOR_DEMO" if any(x in severe for x in
                  ("DDL_END_AFTER_WORKLOAD_WINDOW", "RECOVERY_NOT_OBSERVED_ANY_ROUND", "REPEAT_INCOMPARABLE",
                   "ATTEMPT_NOT_SUCCEEDED", "ALGO_NOT_INPLACE_REBUILD")) else "DEGRADED"
    elif warnings:
        verdict = "USABLE_WITH_CAVEATS"
    else:
        verdict = "VALID"
    advice = []
    if "DDL_END_AFTER_WORKLOAD_WINDOW" in severe or "RECOVERY_NOT_OBSERVED_ANY_ROUND" in severe:
        advice.append("短窗口（durationS 为含 warmup 的总时长）短于 FORCE 重建实测约 21-29s 的 DDL 等待，"
                      "sysbench 在 DDL 完成前退出，恢复观察缺失/被空闲底噪污染（RH-20261218-0001 实测："
                      "20s/10s 配置 DDL 10.1→31.1s，跌幅被污染成 98.8%、recovery=null）。"
                      "建议把 durationS 放宽到 45（warmupS=10 不变；RH-20261218-0002 已验证 DDL 10.1→36.6s "
                      "完整落在窗口内、跌幅 45.0-51.5%、R2/R3 恢复 1.8s），或换更短的 DDL 类型"
                      "（但换 DDL 会失去 INPLACE_REBUILD 长重建与 stage 证据规模，且不得为画面挑选或篡改数据）。")
    if "PARENT_R1_RECOVERY_NULL_BUT_BATCH_HAS_SAMPLES" in warnings:
        advice.append("父报告正文取自 R1，其 recoverySeconds=null 是检测器在恢复阈值附近抖动的真实边界结果；"
                      "录制与核对必须保留该 null（UI 显示 —），同时在 RepeatSummary 呈现 R2/R3=1.8s 与批次中位数，"
                      "不得为了画面把 R2 的值挪用到 R1。")
    if "ALGO_NOT_INPLACE_REBUILD" in severe:
        advice.append("本轮未判出 INPLACE_REBUILD：按 H1-H4 保留判定不可用证据，检查 stage 采集，不得用 TABLE_ID 变化反推算法。")
    return {"verdict": verdict, "severe": severe, "warnings": warnings, "lines": lines, "advice": advice}


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("run_code", nargs="?")
    ap.add_argument("--base", default="http://localhost:18080")
    ap.add_argument("--smoke", action="store_true")
    ap.add_argument("--diagnose-only", metavar="RUN_CODE",
                    help="只从该 run 的落盘 JSON 生成 <RUN>-window-findings.*，不开浏览器")
    args = ap.parse_args()
    if args.smoke:
        run_smoke(args.base.rstrip("/"))
        return
    if args.diagnose_only:
        code = args.diagnose_only
        view = json.loads((HERE / f"{code}.json").read_text(encoding="utf-8"))
        wf = diagnose_window(view)
        (HERE / f"{code}-window-findings.json").write_text(
            json.dumps(wf, ensure_ascii=False, indent=2), encoding="utf-8")
        md = [f"# {code} 窗口诊断（机器事实 + 建议）", "", f"结论：**{wf['verdict']}**", ""]
        md += [f"- {x}" for x in wf["lines"]]
        if wf["advice"]:
            md += ["", "## 建议"] + [f"- {x}" for x in wf["advice"]]
        md += ["", "```json", json.dumps(wf, ensure_ascii=False, indent=2), "```"]
        (HERE / f"{code}-WINDOW-FINDINGS.md").write_text("\n".join(md), encoding="utf-8")
        print(f"{code} WINDOW VERDICT: {wf['verdict']}")
        for ln in wf["lines"]:
            print(" -", ln)
        return
    if not args.run_code:
        ap.error("需要 <RUN_CODE>（或使用 --smoke / --diagnose-only）")
    run_record(args.base.rstrip("/"), args.run_code)


if __name__ == "__main__":
    main()
