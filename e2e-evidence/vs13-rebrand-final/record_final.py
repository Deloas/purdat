# -*- coding: utf-8 -*-
"""
VS-13 新品牌（朴数 Purdat）定稿重录主编排器。

片子结构（最终 ~2:30，单文件 videos/vs13-final-purdat-repeat3-1440.webm）：
  A 段 clip-a-entry-wait.webm（~25-30s，本脚本录制）：
      入口页 -> 粘贴 ALTER TABLE exp3.orders FORCE; -> 解析为 1 条/表 orders
      -> repeat=3 -> 开启 sysbench 负载（45/10/8）-> 填标题 -> 真实 POST 提交
      -> /runs/<code> 诚实等待态（阶段 + 轮询时钟，两个采样镜头）。
      关闭录制浏览器不会取消服务端批次；随后用 API 轮询到终态并落盘全部 JSON。
  B 段 clip-b-report-replay.webm（~120s，调用同目录 record_vs9.py，只读重放）：
      hero -> 可比性 -> QPS 曲线 -> INPLACE_REBUILD + stage 证据 -> 三次重复汇总 -> 环境指纹。
  最后用完整 ffmpeg（imageio-ffmpeg 自带；Playwright 精简版无 concat）拼接 A+B。

核对：
  - B 段画面 DOM ↔ 落盘 JSON 的 ~80 项由 record_vs9.build_checks 完成（原样复用，含 stats 独立复算）；
  - 本脚本增补：入口/POST 请求体/等待态、新品牌与「无编号目录导航」DOM 断言、
    cache-headers.txt 真实响应头断言、成片时长/覆盖、A/B 时间线合并；
  - 重新渲染 CHECKLIST.md / checklist.json / film-manifest.json / entry-facts.json / brand-nav.json。

测量纪律（AGENTS 规则 1/2 + 任务授权）：一次脚本运行只产生一个 repeat=3 批次，串行；
不挑 run、不重跑到好看。若批次非 SUCCEEDED，本脚本退出码 2 且不录制 B 段，由人决定是否使用唯一一次重试，
重试时用 --retry-reason 记录原因（第一次批次的 JSON 原样保留）。

用法（在本目录）：
  python record_final.py --entry-check            # 只验证入口选择器/表单填充，不提交、不起测量
  python record_final.py                          # 完整 A+轮询+B+拼接+核对
  python record_final.py --retry-reason "..."    # 授权的唯一一次重试（原因入 CHECKLIST）
"""
from __future__ import annotations

import argparse
import json
import re
import shutil
import subprocess
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

from playwright.sync_api import sync_playwright

try:
    sys.stdout.reconfigure(encoding="utf-8")  # type: ignore[attr-defined]
except Exception:
    pass

HERE = Path(__file__).resolve().parent
SHOTS = HERE / "shots"
VIDEOS = HERE / "videos"
SHOTS.mkdir(exist_ok=True)
VIDEOS.mkdir(exist_ok=True)

BASE_DEFAULT = "http://localhost:18080"
ENTRY_SQL = "ALTER TABLE exp3.orders FORCE;"
ENTRY_TITLE = (
    "VS-13 新品牌定稿重录：repeat=3 · FORCE 重建 · durationS=45 / warmupS=10"
    "（画面数字以本批次落盘 JSON 为准）"
)
FINAL_VIDEO = VIDEOS / "vs13-final-purdat-repeat3-1440.webm"
CLIP_A = VIDEOS / "clip-a-entry-wait.webm"
CLIP_B = VIDEOS / "clip-b-report-replay.webm"
B_SCRIPT = HERE / "record_vs9.py"
CACHE_EVIDENCE = HERE / "cache-headers.txt"

TERMINAL_STATUSES = {"SUCCEEDED", "FAILED", "TIMEOUT"}

# 与 record_vs9.py 同一组 zh-CN 归一化口径。
def norm(s) -> str:
    if s is None:
        return ""
    return re.sub(r"\s+", " ", str(s).replace(",", "").replace("−", "-")).strip()


def get_ffmpeg() -> str:
    """优先 imageio-ffmpeg 的完整二进制（含 concat/libvpx），否则回退 PATH ffmpeg。"""
    try:
        import imageio_ffmpeg  # type: ignore

        exe = imageio_ffmpeg.get_ffmpeg_exe()
        if Path(exe).exists():
            return exe
    except Exception:
        pass
    found = shutil.which("ffmpeg")
    return found or "ffmpeg"


FFMPEG = get_ffmpeg()


# --------------------------------------------------------------------------- 入口表单
def fill_entry_form(page, *, submit_ready_check: bool = True) -> dict:
    """按 VS-7 已验证路径粘贴 + 配置；返回提交前 DOM 快照。"""
    page.goto(BASE_DEFAULT + "/", wait_until="networkidle")
    page.wait_for_selector("#sql-input", timeout=30000)
    page.wait_for_function(
        "fetch('/api/target').then(r=>r.json()).then(t=>t.reachable===true).catch(()=>false)",
        timeout=30000,
    )
    page.wait_for_timeout(1200)

    # 真实粘贴路径（剪贴板），失败时退回 fill（同样触发 input 事件，Vue v-model 一致）。
    page.evaluate("(t) => navigator.clipboard.writeText(t)", ENTRY_SQL)
    page.click("#sql-input")
    page.keyboard.press("Control+A")
    page.keyboard.press("Control+V")
    page.wait_for_timeout(300)
    value = page.input_value("#sql-input")
    if value.strip() != ENTRY_SQL.strip():
        page.fill("#sql-input", ENTRY_SQL)

    page.wait_for_function(
        "() => document.querySelector('#parse-status .parse__count strong')?.textContent === '1'",
        timeout=15000,
    )
    page.wait_for_function(
        "() => Array.from(document.querySelectorAll('#parse-status .parse__table'))"
        ".some(e => e.textContent.trim() === 'exp3.orders' || e.textContent.trim() === 'orders')",
        timeout=15000,
    )
    page.wait_for_timeout(500)

    # repeat=3（默认即 3，显式选择一次，画面能看到控件值）。
    page.locator('[data-testid="repeat-group"]').scroll_into_view_if_needed()
    page.wait_for_timeout(200)
    page.select_option("#repeat-select", "3")

    # 负载面板：开关 + 显式填 45/10/8（组件默认值相同，显式填保证提交体确定）。
    page.locator("#workload-panel").scroll_into_view_if_needed()
    page.wait_for_timeout(300)
    page.click("label.wl-switch")
    page.wait_for_selector("#workload-fields", state="visible", timeout=10000)
    page.fill("#wl-duration", "45")
    page.fill("#wl-warmup", "10")
    page.fill("#wl-threads", "8")
    page.wait_for_timeout(400)

    # 高级参数标题。
    page.locator(".panel--advanced summary").click()
    page.wait_for_timeout(300)
    page.fill("#title-input", ENTRY_TITLE)

    if submit_ready_check:
        page.wait_for_selector("button.entry__submit:not([disabled])", timeout=10000)

    return page.evaluate(
        """() => ({
            title: document.title,
            headerBrand: document.querySelector('.app-header .brand')?.innerText?.replace(/\\s+/g,' ').trim() || null,
            headerAria: document.querySelector('.app-header .brand')?.getAttribute('aria-label') || null,
            documentHasRehearsalWord: /Rehearsal/i.test(document.body.innerText),
            parseCount: document.querySelector('#parse-status .parse__count strong')?.textContent.trim() || null,
            parseTables: Array.from(document.querySelectorAll('#parse-status .parse__table')).map(e=>e.textContent.trim()),
            repeatValue: document.querySelector('#repeat-select')?.value || null,
            workload: {
                enabled: document.querySelector('#workload-enabled')?.checked ?? null,
                duration: document.querySelector('#wl-duration')?.value || null,
                warmup: document.querySelector('#wl-warmup')?.value || null,
                threads: document.querySelector('#wl-threads')?.value || null,
                fixed: document.querySelector('.wl-fixed')?.innerText?.replace(/\\s+/g,' ').trim() || null
            },
            target: document.querySelector('.target-card__grid')?.innerText?.replace(/\\s+/g,' ').trim().slice(0,600) || null,
            submitDisabled: document.querySelector('button.entry__submit')?.disabled ?? null
        })"""
    )


def run_entry_check(base: str) -> None:
    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True)
        context = browser.new_context(
            viewport={"width": 1440, "height": 900},
            locale="zh-CN",
            timezone_id="Asia/Shanghai",
            permissions=["clipboard-read", "clipboard-write"],
        )
        page = context.new_page()
        errors: list[str] = []
        page.on("console", lambda m: errors.append(f"console.{m.type}: {m.text}") if m.type == "error" else None)
        page.on("pageerror", lambda e: errors.append(f"pageerror: {e}"))
        snap = fill_entry_form(page)
        page.screenshot(path=str(SHOTS / "entry-check-config.png"), full_page=True)
        out = {"base": base, "snapshot": snap, "consoleErrors": errors}
        (HERE / "entry-check.json").write_text(json.dumps(out, ensure_ascii=False, indent=2), encoding="utf-8")
        print(json.dumps(snap, ensure_ascii=False, indent=2))
        print("CONSOLE_ERRORS:", errors)
        context.close()
        browser.close()
    print("ENTRY_CHECK_DONE -> shots/entry-check-config.png, entry-check.json（未提交、未产生测量）")


# --------------------------------------------------------------------------- A 段录制
def record_entry_phase(base: str) -> dict:
    timeline: list[dict] = []
    errors: list[str] = []
    t0 = time.monotonic()

    def mark(shot: str, note: str = "") -> None:
        timeline.append({"shot": shot, "atSec": round(time.monotonic() - t0, 2), "note": note})
        print(f"[A {time.monotonic() - t0:6.1f}s] {shot} {note}", flush=True)

    captured: dict = {"requestBody": None, "responseStatus": None}

    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True)
        context = browser.new_context(
            viewport={"width": 1440, "height": 900},
            record_video_dir=str(VIDEOS),
            record_video_size={"width": 1440, "height": 900},
            locale="zh-CN",
            timezone_id="Asia/Shanghai",
            permissions=["clipboard-read", "clipboard-write"],
        )
        page = context.new_page()
        page.on("console", lambda m: errors.append(f"console.{m.type}: {m.text}") if m.type == "error" else None)
        page.on("pageerror", lambda e: errors.append(f"pageerror: {e}"))

        def on_request(req):
            if req.method == "POST" and req.url.rstrip("/").endswith("/api/runs"):
                try:
                    captured["requestBody"] = req.post_data_json
                except Exception:
                    captured["requestRaw"] = req.post_data

        def on_response(resp):
            if resp.request.method == "POST" and resp.url.rstrip("/").endswith("/api/runs"):
                captured["responseStatus"] = resp.status

        page.on("request", on_request)
        page.on("response", on_response)
        video_obj = page.video

        # 1) 入口 + 粘贴 + 配置（含断言）
        snap = fill_entry_form(page)
        assert snap["parseCount"] == "1", f"解析条数不是 1: {snap['parseCount']}"
        assert snap["repeatValue"] == "3", f"repeat 不是 3: {snap['repeatValue']}"
        wl = snap["workload"]
        assert wl["enabled"] is True and (wl["duration"], wl["warmup"], wl["threads"]) == ("45", "10", "8"), wl
        page.wait_for_timeout(900)
        page.screenshot(path=str(SHOTS / "00a-entry-paste.png"))
        mark("00a-entry-paste", f"粘贴解析 1 条/表 {snap['parseTables']}；repeat=3；负载 45/10/8")
        page.wait_for_timeout(2600)

        page.screenshot(path=str(SHOTS / "00b-entry-config.png"), full_page=True)
        mark("00b-entry-config", "入口整页：品牌头 + 解析 + repeat + 负载面板 + 标题")
        page.wait_for_timeout(2200)

        # 2) 真实提交
        submit = page.locator("button.entry__submit")
        submit.scroll_into_view_if_needed()
        page.wait_for_timeout(400)
        page.screenshot(path=str(SHOTS / "00b2-presubmit.png"))
        submit.click()
        page.wait_for_url(re.compile(r"/runs/RH-"), timeout=30000)
        run_code = page.url.rstrip("/").rsplit("/", 1)[-1]
        page.wait_for_selector(".rp, .report-hero", timeout=20000)
        mark("00-submitted", f"POST 提交成功 status={captured['responseStatus']} runCode={run_code}")

        # 3) 诚实等待态（两个采样镜头；随后关闭录制，服务端批次继续）
        waiting: list[dict] = []
        if page.locator(".rp").count() > 0:
            page.wait_for_selector(".rp__title", timeout=15000)
            page.wait_for_timeout(3600)
            w1 = page.evaluate(
                """() => ({
                    phase: 'early',
                    eyebrow: document.querySelector('.rp__eyebrow')?.innerText?.replace(/\\s+/g,' ').trim() || null,
                    title: document.querySelector('.rp__title')?.innerText?.replace(/\\s+/g,' ').trim() || null,
                    stage: document.querySelector('.rp__server-stage')?.textContent?.trim() || null,
                    elapsed: document.querySelector('.rp__elapsed-clock')?.textContent?.trim() || null,
                    elapsedNote: document.querySelector('.rp__elapsed-note')?.textContent?.trim() || null,
                    honest: document.querySelector('.rp__honest')?.innerText?.replace(/\\s+/g,' ').trim() || null
                })"""
            )
            waiting.append(w1)
            page.screenshot(path=str(SHOTS / "00c-waiting-early.png"))
            mark("00c-waiting-early", f"等待早期 stage={w1['stage']} elapsed={w1['elapsed']}")
            page.wait_for_timeout(5200)
            w2 = page.evaluate(
                """() => ({
                    phase: 'mid',
                    stage: document.querySelector('.rp__server-stage')?.textContent?.trim() || null,
                    elapsed: document.querySelector('.rp__elapsed-clock')?.textContent?.trim() || null,
                    rawRows: document.querySelectorAll('.rp__raw-table tbody tr').length
                })"""
            )
            waiting.append(w2)
            page.screenshot(path=str(SHOTS / "00d-waiting-mid.png"))
            mark("00d-waiting-mid", f"等待中段 stage={w2['stage']} elapsed={w2['elapsed']}")
        else:
            errors.append("waiting-page-skipped: 提交后直接出现 report-hero（批次可能已终态，异常过快）")

        entry_facts = {
            "runCode": run_code,
            "base": BASE_DEFAULT,
            "entrySnapshot": snap,
            "submitted": captured,
            "waitingSamples": waiting,
            "consoleErrors": errors,
        }
        (HERE / "entry-facts.json").write_text(
            json.dumps(entry_facts, ensure_ascii=False, indent=2), encoding="utf-8"
        )
        (HERE / "entry-timeline.json").write_text(
            json.dumps(timeline, ensure_ascii=False, indent=2), encoding="utf-8"
        )

        raw_video: Path | None = None
        try:
            raw_video = Path(video_obj.path()) if video_obj else None
        except Exception:
            raw_video = None
        context.close()
        browser.close()

    # context 关闭后视频才 finalize；移动到固定 A 段文件名。
    if raw_video and raw_video.exists():
        if CLIP_A.exists():
            CLIP_A.unlink()
        shutil.move(str(raw_video), str(CLIP_A))
    else:
        candidates = sorted(VIDEOS.glob("*.webm"), key=lambda p: p.stat().st_mtime, reverse=True)
        if candidates:
            if CLIP_A.exists():
                CLIP_A.unlink()
            shutil.move(str(candidates[0]), str(CLIP_A))
        else:
            errors.append("clip-a-missing")
    print(f"CLIP_A={CLIP_A} exists={CLIP_A.exists()} size={CLIP_A.stat().st_size if CLIP_A.exists() else 0}", flush=True)
    return entry_facts


# --------------------------------------------------------------------------- 轮询落盘
def fetch_json(code: str) -> dict:
    import urllib.request

    with urllib.request.urlopen(f"{BASE_DEFAULT}/api/runs/{code}", timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))


def poll_and_save(run_code: str) -> dict:
    t0 = time.time()
    view: dict | None = None
    polls = 0
    while time.time() - t0 < 600:
        time.sleep(2)
        polls += 1
        view = fetch_json(run_code)
        status = view.get("status")
        if polls % 5 == 0 or status in TERMINAL_STATUSES:
            print(f"[poll +{time.time() - t0:5.0f}s] #{polls} status={status} stage={view.get('currentStage') or ''}", flush=True)
        if status in TERMINAL_STATUSES:
            break
    if not view or view.get("status") not in TERMINAL_STATUSES:
        raise TimeoutError(f"600s 内未到终态: {run_code} last={view and view.get('status')}")

    (HERE / f"{run_code}.json").write_text(json.dumps(view, ensure_ascii=False, indent=2), encoding="utf-8")
    children: dict[str, str] = {}
    attempts = ((view.get("report") or {}).get("repeatMeasurement") or {}).get("attempts") or []
    for a in attempts:
        code = a.get("runCode")
        if not code:
            continue
        try:
            cv = fetch_json(code)
            (HERE / f"{code}.json").write_text(json.dumps(cv, ensure_ascii=False, indent=2), encoding="utf-8")
            children[code] = cv.get("status")
            print(f"saved child {code} status={cv.get('status')}", flush=True)
        except Exception as e:  # noqa: BLE001
            children[code] = f"FETCH_ERROR: {e}"
            print(f"WARN child {code}: {e}", flush=True)

    meta = {
        "runCode": run_code,
        "base": BASE_DEFAULT,
        "finalStatus": view.get("status"),
        "errorCode": view.get("errorCode"),
        "errorMessage": view.get("errorMessage"),
        "wallSec": round(time.time() - t0, 1),
        "pollCount": polls,
        "finishedAt": datetime.now(timezone.utc).isoformat(),
        "childStatus": children,
    }
    (HERE / "run-meta.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
    return view


# --------------------------------------------------------------------------- 品牌/导航只读核对
BRAND_JS = r"""
() => {
    const q = (s) => document.querySelector(s);
    const links = Array.from(document.querySelectorAll('.toc__link')).map(a => ({
        text: (a.innerText || '').replace(/\s+/g, ' ').trim(),
        label: (a.querySelector('.toc__label')?.textContent || '').trim(),
        href: a.getAttribute('href')
    }));
    const body = document.body.innerText || '';
    return {
        url: location.pathname,
        title: document.title,
        headerBrand: q('.app-header .brand')?.innerText?.replace(/\s+/g, ' ').trim() || null,
        headerAria: q('.app-header .brand')?.getAttribute('aria-label') || null,
        kicker: q('.hero-kicker')?.innerText?.replace(/\s+/g, ' ').trim() || null,
        footerBrand: q('.site-footer__brand')?.innerText?.replace(/\s+/g, ' ').trim() || null,
        navCaption: q('.toc__caption')?.textContent?.trim() || null,
        navIndexCount: document.querySelectorAll('.toc__index').length,
        navLinkCount: links.length,
        navLinks: links,
        navHasDigitPrefix: links.some(l => /^\s*\d{1,2}\s*[\/·.]/.test(l.text)),
        // 大小写敏感的独立品牌词 Rehearsal（旧 wordmark / REHEARSAL REPORT 等）；
        // 小写连字符 token（如明确保留的容器名 rehearsal-meta）是基础设施标识，单独归类，不算品牌残留。
        brandWordMatches: (body.match(/.{0,18}Rehearsal.{0,18}/g) || []).slice(0, 10),
        infraIdentifierMatches: Array.from(new Set(body.match(/[A-Za-z0-9-]*rehearsal-[A-Za-z0-9-]+/gi) || [])).slice(0, 10),
        bodyRehearsalMatches: (body.match(/.{0,18}rehearsal.{0,18}/gi) || []).slice(0, 10),
        purdatOccurrences: (body.match(/Purdat/g) || []).length,
        zhBrandOccurrences: (body.match(/朴数/g) || []).length
    };
}
"""

ENV_VIEW_JS = r"""
() => {
    const el = document.querySelector('#sec-environment');
    if (!el) return false;
    document.documentElement.style.scrollBehavior = 'auto';
    const top = el.getBoundingClientRect().top + window.scrollY - 170;
    window.scrollTo(0, Math.max(0, top));
    return true;
}
"""

VIEWPORT_BRAND_JS = r"""
() => {
    const legacy = /rehearse|rehearsal/i;
    const matches = [];
    for (const el of document.querySelectorAll('body *')) {
        if (el.children.length !== 0) continue;
        const text = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
        if (!text || !legacy.test(text)) continue;
        const r = el.getBoundingClientRect();
        const visible = r.width > 0 && r.height > 0 && r.bottom > 0 && r.top < window.innerHeight;
        if (visible) {
            matches.push({
                tag: el.tagName.toLowerCase(),
                text: text.slice(0, 180),
                top: Math.round(r.top),
                bottom: Math.round(r.bottom)
            });
        }
    }
    return {
        scrollY: Math.round(window.scrollY),
        viewportH: window.innerHeight,
        legacyVisibleMatches: matches,
        environmentHeadingVisible: (() => {
            const h = document.querySelector('#h-environment');
            if (!h) return false;
            const r = h.getBoundingClientRect();
            return r.top >= 0 && r.bottom <= window.innerHeight;
        })()
    };
}
"""


def collect_brand_nav(run_code: str) -> dict:
    out: dict = {"report": None, "entry": None, "consoleErrors": []}
    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True)
        context = browser.new_context(
            viewport={"width": 1440, "height": 900}, locale="zh-CN", timezone_id="Asia/Shanghai"
        )
        page = context.new_page()
        page.on("console", lambda m: out["consoleErrors"].append(f"console.{m.type}: {m.text}") if m.type == "error" else None)
        page.on("pageerror", lambda e: out["consoleErrors"].append(f"pageerror: {e}"))

        page.goto(f"{BASE_DEFAULT}/runs/{run_code}", wait_until="networkidle")
        page.wait_for_selector(".report-hero", timeout=60000)
        page.wait_for_timeout(1500)
        out["report"] = page.evaluate(BRAND_JS)
        page.evaluate(ENV_VIEW_JS)
        page.wait_for_timeout(600)
        out["reportEnvironmentViewport"] = page.evaluate(VIEWPORT_BRAND_JS)
        page.evaluate("() => document.querySelector('.site-footer')?.scrollIntoView({block:'center'})")
        page.wait_for_timeout(700)
        page.screenshot(path=str(SHOTS / "12-brand-footer.png"))

        page.goto(BASE_DEFAULT + "/", wait_until="networkidle")
        page.wait_for_selector("#sql-input", timeout=30000)
        page.wait_for_timeout(900)
        out["entry"] = page.evaluate(BRAND_JS)
        context.close()
        browser.close()
    (HERE / "brand-nav.json").write_text(json.dumps(out, ensure_ascii=False, indent=2), encoding="utf-8")
    return out


# --------------------------------------------------------------------------- ffmpeg 拼接
def probe_duration(path: Path) -> float | None:
    if not path.exists():
        return None
    proc = subprocess.run([FFMPEG, "-hide_banner", "-i", str(path)], capture_output=True, text=True, errors="replace")
    m = re.search(r"Duration:\s*(\d+):(\d+):(\d+(?:\.\d+)?)", proc.stderr or "")
    if not m:
        return None
    h, mm, ss = int(m.group(1)), int(m.group(2)), float(m.group(3))
    return h * 3600 + mm * 60 + ss


def concat_clips() -> float:
    if not CLIP_A.exists() or not CLIP_B.exists():
        raise FileNotFoundError(f"缺少片段 A={CLIP_A.exists()} B={CLIP_B.exists()}")
    if FINAL_VIDEO.exists():
        FINAL_VIDEO.unlink()
    fc = (
        "[0:v]fps=25,scale=1440:900:force_original_aspect_ratio=decrease,"
        "pad=1440:900:-1:-1:color=black,setsar=1,setpts=PTS-STARTPTS[a];"
        "[1:v]fps=25,scale=1440:900:force_original_aspect_ratio=decrease,"
        "pad=1440:900:-1:-1:color=black,setsar=1,setpts=PTS-STARTPTS[b];"
        "[a][b]concat=n=2:v=1:a=0[v]"
    )
    cmd = [
        FFMPEG, "-y", "-i", str(CLIP_A), "-i", str(CLIP_B),
        "-filter_complex", fc, "-map", "[v]", "-an",
        "-c:v", "libvpx", "-crf", "30", "-b:v", "0",
        "-deadline", "good", "-cpu-used", "4", str(FINAL_VIDEO),
    ]
    log = (HERE / "concat-ffmpeg.log").open("w", encoding="utf-8")
    proc = subprocess.run(cmd, stdout=log, stderr=subprocess.STDOUT, text=True, errors="replace")
    log.close()
    if proc.returncode != 0 or not FINAL_VIDEO.exists():
        raise RuntimeError(f"ffmpeg concat 失败 rc={proc.returncode}，见 concat-ffmpeg.log")
    return probe_duration(FINAL_VIDEO) or 0.0


# --------------------------------------------------------------------------- 缓存头证据解析
def parse_cache_evidence() -> dict[str, list[str]]:
    if not CACHE_EVIDENCE.exists():
        return {}
    blocks: dict[str, list[str]] = {}
    cur: str | None = None
    for line in CACHE_EVIDENCE.read_text(encoding="utf-8").splitlines():
        m = re.match(r"===== GET (.+?) =====", line.strip())
        if m:
            cur = m.group(1)
            blocks[cur] = []
        elif cur and line.strip():
            blocks[cur].append(line.strip())
    return blocks


# --------------------------------------------------------------------------- 核对增补 + MD 渲染
def augment_and_render(run_code: str, view: dict, entry_facts: dict, brand: dict,
                       final_sec: float, a_sec: float | None, b_sec: float | None,
                       retry_reason: str | None) -> dict:
    payload_path = HERE / "checklist.json"
    payload = json.loads(payload_path.read_text(encoding="utf-8"))
    rows: list[dict] = payload["rows"]

    def add(item, json_path, json_value, ui_source, ui_text, ok, found=None):
        rows.append({
            "item": item, "jsonPath": json_path,
            "jsonValue": (json_value if isinstance(json_value, (str, int, float, bool)) or json_value is None
                          else json.dumps(json_value, ensure_ascii=False)),
            "uiSource": ui_source, "uiExcerpt": norm(ui_text)[:300],
            "match": "PASS" if ok else "FAIL", "matchedToken": found,
        })

    # 1) 修正 B 脚本按 B 段时长打的片长行（最终片是 A+B）。
    for r in rows:
        if r.get("item", "").startswith("片长目标"):
            ok = 135 <= final_sec <= 185
            r.update({
                "item": "成片总时长目标约 150s（135-185s 可接受，A+B 拼接）",
                "jsonPath": "videos/vs13-final-purdat-repeat3-1440.webm",
                "jsonValue": f"final={final_sec:.1f}s A={a_sec}s B={b_sec}s",
                "uiSource": "ffmpeg Duration 探测",
                "uiExcerpt": f"clipA={a_sec} clipB={b_sec}",
                "match": "PASS" if ok else "FAIL",
                "matchedToken": f"{final_sec:.1f}s",
            })

    # 2) 入口 / 请求体 / 等待态。
    body = (entry_facts.get("submitted") or {}).get("requestBody") or {}
    snap = entry_facts.get("entrySnapshot") or {}
    add("入口粘贴 SQL 与提交体一致", "POST /api/runs.sql", ENTRY_SQL,
        "#sql-input -> request 拦截", json.dumps(body.get("sql"), ensure_ascii=False),
        body.get("sql", "").strip() == ENTRY_SQL.strip(), body.get("sql"))
    add("提交体 repeat=3", "POST /api/runs.repeat", 3,
        "#repeat-select + request 拦截", f"ui={snap.get('repeatValue')} body={body.get('repeat')}",
        body.get("repeat") == 3 and snap.get("repeatValue") == "3", str(body.get("repeat")))
    scen = body.get("scenario") or {}
    wl_req = (scen.get("workload") or {})
    add("提交体 QPS_IMPACT 场景", "scenario.type", "QPS_IMPACT",
        "#workload-panel + request", json.dumps(scen, ensure_ascii=False)[:400],
        scen.get("type") == "QPS_IMPACT", scen.get("type"))
    add("提交体目标表 exp3.orders", "scenario.targetSchema/targetTable", "exp3/orders",
        "解析表标签 + .wl-fixed", f"{scen.get('targetSchema')}.{scen.get('targetTable')} / {snap.get('workload', {}).get('fixed')}",
        scen.get("targetSchema") == "exp3" and scen.get("targetTable") == "orders",
        f"{scen.get('targetSchema')}.{scen.get('targetTable')}")
    add("提交体负载 45/10/8 + 协议参数", "scenario.workload",
        "threads=8 durationS=45 warmupS=10 script=orders_read_write interval=1 seed=42",
        "#wl-duration/#wl-warmup/#wl-threads", json.dumps(wl_req, ensure_ascii=False),
        wl_req.get("threads") == 8 and wl_req.get("durationS") == 45 and wl_req.get("warmupS") == 10
        and wl_req.get("script") == "orders_read_write" and wl_req.get("reportIntervalS") == 1
        and wl_req.get("seed") == 42,
        f"{wl_req.get('durationS')}/{wl_req.get('warmupS')}/{wl_req.get('threads')}")
    add("POST 返回 2xx 且 runCode 跳转一致", "POST /api/runs -> runCode", run_code,
        "response 状态 + 地址栏 /runs/<code>",
        f"status={(entry_facts.get('submitted') or {}).get('responseStatus')} urlCode={run_code}",
        (entry_facts.get("submitted") or {}).get("responseStatus") in (200, 201, 202)
        and run_code == entry_facts.get("runCode"), run_code)
    waiting = entry_facts.get("waitingSamples") or []
    add("诚实等待态至少 2 个采样", "（过程观测，非 run JSON）", f"samples={len(waiting)}",
        ".rp__server-stage/.rp__elapsed-clock", json.dumps(waiting, ensure_ascii=False)[:500],
        len(waiting) >= 2 and all(w.get("elapsed") for w in waiting), f"{len(waiting)} samples")
    if waiting:
        add("等待态明示轮询口径（非伪造进度）", "RunProgress 文案常量",
            "浏览器按 N 秒轮询观测，非服务端进度", ".rp__elapsed-note/.rp__honest",
            waiting[0].get("elapsedNote") or waiting[0].get("honest") or "",
            "轮询" in ((waiting[0].get("elapsedNote") or "") + (waiting[0].get("honest") or "")),
            "poll-disclaimer")

    # 3) 提交体 ↔ 落盘 JSON 配置一致性。
    report = view.get("report") or {}
    wi = report.get("workloadImpact") or {}
    rm = report.get("repeatMeasurement") or {}
    add("落盘 run 终态 SUCCEEDED", "status", view.get("status"), "轮询 GET /api/runs/<code>",
        (view.get("errorMessage") or "")[:200], view.get("status") == "SUCCEEDED", view.get("status"))
    add("JSON repeatMeasurement.requestedRepeats=3", "report.repeatMeasurement.requestedRepeats",
        3, "repeat 汇总节（B 段核对）", str(rm.get("requestedRepeats")),
        rm.get("requestedRepeats") == 3, str(rm.get("requestedRepeats")))
    add("JSON 负载参数=提交体", "report.workloadImpact.durationS/warmupS/threads",
        "45/10/8", "#sec-environment + impact dgrid",
        f"{wi.get('durationS')}/{wi.get('warmupS')}/{wi.get('threads')} script={wi.get('script')}",
        wi.get("durationS") == 45 and wi.get("warmupS") == 10 and wi.get("threads") == 8,
        f"{wi.get('durationS')}/{wi.get('warmupS')}/{wi.get('threads')}")

    # 4) 品牌与无编号目录导航。
    rb = brand.get("report") or {}
    eb = brand.get("entry") or {}
    add("报告页 <title> 为朴数 Purdat", "static/report.html <title>",
        "朴数 Purdat · 数据库变更预演报告", "document.title", rb.get("title"),
        "朴数 Purdat" in (rb.get("title") or ""), rb.get("title"))
    add("报告页头部品牌=朴数 Purdat", "AppHeader .brand", "朴数 / Purdat",
        ".app-header .brand", rb.get("headerBrand"),
        "朴数" in (rb.get("headerBrand") or "") and "Purdat" in (rb.get("headerBrand") or ""),
        rb.get("headerBrand"))
    add("报告页 kicker=PURDAT REPORT · code（无 REHEARSAL REPORT）", "ReportView hero-kicker",
        f"PURDAT REPORT · {run_code}", ".hero-kicker", rb.get("kicker"),
        (rb.get("kicker") or "").startswith("PURDAT REPORT") and run_code in (rb.get("kicker") or "")
        and "REHEARSAL REPORT" not in (rb.get("kicker") or "").upper().replace("PURDAT", ""),
        rb.get("kicker"))
    add("报告页 footer 品牌=朴数 Purdat", "ReportView site-footer", "朴数 Purdat",
        ".site-footer__brand", rb.get("footerBrand"),
        "朴数" in (rb.get("footerBrand") or "") and "Purdat" in (rb.get("footerBrand") or ""),
        rb.get("footerBrand"))
    add("报告页可见文本无独立旧品牌词 Rehearsal", "（DOM innerText 大小写敏感扫描）",
        "0 处独立品牌词（小写连字符基础设施标识单列）", "document.body.innerText",
        json.dumps(rb.get("brandWordMatches"), ensure_ascii=False),
        rb.get("brandWordMatches") == [], str(rb.get("brandWordMatches")))
    add("报告页 rehearsal-* 小写 token 仅为基础设施标识", "容器/卷真名（允许项）",
        "全部匹配均为小写连字符标识符", "document.body.innerText",
        json.dumps(rb.get("infraIdentifierMatches"), ensure_ascii=False),
        all(re.fullmatch(r"[A-Za-z0-9-]*rehearsal-[A-Za-z0-9-]+", m.strip())
            for m in (rb.get("infraIdentifierMatches") or [])),
        str(rb.get("infraIdentifierMatches")))
    add("入口页头部品牌=朴数 Purdat", "AppHeader .brand", "朴数 / Purdat",
        "/ .app-header .brand", eb.get("headerBrand"),
        "朴数" in (eb.get("headerBrand") or "") and "Purdat" in (eb.get("headerBrand") or ""),
        eb.get("headerBrand"))
    add("入口页可见文本无独立旧品牌词 Rehearsal", "（DOM innerText 大小写敏感扫描）",
        "0 处独立品牌词", "document.body.innerText",
        json.dumps(eb.get("brandWordMatches"), ensure_ascii=False),
        eb.get("brandWordMatches") == [], str(eb.get("brandWordMatches")))
    add("入口页 rehearsal-* 小写 token 仅为基础设施标识（rehearsal-meta 为明确保留容器名）",
        "容器/卷真名（任务要求保留）", "全部匹配均为小写连字符标识符", "document.body.innerText",
        json.dumps(eb.get("infraIdentifierMatches"), ensure_ascii=False),
        all(re.fullmatch(r"[A-Za-z0-9-]*rehearsal-[A-Za-z0-9-]+", m.strip())
            for m in (eb.get("infraIdentifierMatches") or [])),
        str(eb.get("infraIdentifierMatches")))
    nav_links = rb.get("navLinks") or []
    add("目录导航无编号节点（.toc__index=0）", "VS-12 SectionNav 模板", 0,
        ".toc .toc__index 元素数", f"navIndexCount={rb.get('navIndexCount')}",
        rb.get("navIndexCount") == 0, str(rb.get("navIndexCount")))
    add("目录导航无 01/ 数字前缀文案", "VS-12 去编号", "所有 .toc__link 文案",
        ".toc__link", json.dumps(nav_links, ensure_ascii=False)[:600],
        rb.get("navHasDigitPrefix") is False and len(nav_links) >= 5,
        f"{len(nav_links)} links, digitPrefix={rb.get('navHasDigitPrefix')}")
    add("目录条目均为纯文字标签且锚点 #sec-*", "SectionNav items",
        "批次结论/阶段轨道/[重复测量]/QPS 影响/语句与证据/环境指纹", ".toc__link",
        json.dumps(nav_links, ensure_ascii=False)[:700],
        all(l.get("label") and l.get("text") == l.get("label") and (l.get("href") or "").startswith("#sec-")
            for l in nav_links) and any("QPS" in (l.get("label") or "") for l in nav_links),
        " | ".join(l.get("label") or "" for l in nav_links))

    env_vp = brand.get("reportEnvironmentViewport") or {}
    visible_legacy = env_vp.get("legacyVisibleMatches") or []
    add("片尾环境取景视口内无 rehearse/Rehearsal 字样", "画面可见品牌巡检",
        "[]（DOM/JSON 技术复现命令不进入录制视口）", "VIEWPORT_BRAND_JS 叶元素 rect 相交判定",
        json.dumps(visible_legacy, ensure_ascii=False)[:700],
        env_vp.get("environmentHeadingVisible") is True and not visible_legacy,
        f"heading={env_vp.get('environmentHeadingVisible')}, matches={len(visible_legacy)}")

    # 5) 缓存头真实证据。
    blocks = parse_cache_evidence()
    for route in ["/", "/index.html", "/report.html", "/runs/RH-20261218-0002"]:
        lines = blocks.get(route, [])
        add(f"缓存头 {route} → no-cache", "WebConfig HTML_CACHE_CONTROL", "no-cache",
            "curl -D- 真实响应头（cache-headers.txt）", " / ".join(lines),
            any(l.lower() == "cache-control: no-cache" for l in lines)
            and any(l.startswith("HTTP/") and " 200" in l for l in lines),
            "no-cache")
    for route in ["/report-assets/main-yM925ue0.js", "/report-assets/main-BoAztBcK.css"]:
        lines = blocks.get(route, [])
        add(f"缓存头 {route.split('/')[-1]} → immutable 一年",
            "WebConfig FINGERPRINTED_ASSET_CACHE_CONTROL",
            "public, max-age=31536000, immutable", "curl -D- 真实响应头（cache-headers.txt）",
            " / ".join(lines),
            any("public, max-age=31536000, immutable" in l for l in lines), "immutable")
    api_lines = blocks.get("/api/runs/RH-20261218-0002", [])
    add("缓存头不触碰 /api/**", "WebConfig Filter 路径分类", "无 Cache-Control 头",
        "curl /api/runs/RH-20261218-0002", " / ".join(api_lines),
        not any(l.lower().startswith("cache-control:") for l in api_lines), "untouched")
    cache_txt = CACHE_EVIDENCE.read_text(encoding="utf-8") if CACHE_EVIDENCE.exists() else ""
    add("no-cache 配合条件请求返回 304", "Last-Modified 再验证", "HTTP 304",
        "curl -H If-Modified-Since", [l for l in cache_txt.splitlines() if "304" in l],
        "HTTP 304" in cache_txt, "304")

    # 6) 成片文件与必需镜头。
    required_shots = [
        "00a-entry-paste.png", "00b-entry-config.png", "00c-waiting-early.png", "00d-waiting-mid.png",
        "01-hero.png", "02-comparability.png", "03-impact-curve.png", "05-algo-stage.png",
        "07-stage-full.png", "10-repeat-stats.png", "11-environment.png", "12-brand-footer.png",
    ]
    missing = [s for s in required_shots if not (SHOTS / s).exists()]
    add("关键镜头截图齐全（入口/等待/报告/品牌）", "shots/*.png", f"{len(required_shots)} 张必需",
        "Playwright 截图", f"missing={missing}", not missing,
        f"{len(required_shots) - len(missing)}/{len(required_shots)}")
    add("A/B 片段与成片均落盘", "videos/", "clip-a + clip-b + final",
        "文件系统", f"final={FINAL_VIDEO.exists()} a={CLIP_A.exists()} b={CLIP_B.exists()}",
        FINAL_VIDEO.exists() and CLIP_A.exists() and CLIP_B.exists(), FINAL_VIDEO.name)

    passed = sum(1 for r in rows if r["match"] == "PASS")
    payload.update({
        "runCode": run_code,
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "passCount": passed,
        "totalCount": len(rows),
        "vs13": {
            "finalVideo": str(FINAL_VIDEO.relative_to(HERE)),
            "finalSec": round(final_sec, 1),
            "clipASec": a_sec,
            "clipBSec": b_sec,
            "retryReason": retry_reason,
            "ffmpeg": FFMPEG,
            "brand": {
                "report": rb,
                "entry": eb,
                "reportEnvironmentViewport": env_vp,
            },
            "entry": entry_facts,
        },
    })
    payload_path.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")

    # ---------------- 重新渲染 CHECKLIST.md（VS-13 口径，覆盖 B 脚本的 VS-9 标题版） ----------------
    tl_b = json.loads((HERE / "timeline.json").read_text(encoding="utf-8")) if (HERE / "timeline.json").exists() else []
    tl_a = json.loads((HERE / "entry-timeline.json").read_text(encoding="utf-8")) if (HERE / "entry-timeline.json").exists() else []
    md: list[str] = []
    md += [
        f"# VS-13 新品牌定稿重录 × 画面/响应头 ↔ JSON 核对表（{run_code}，repeat=3 / "
        f"durationS={wi.get('durationS')} / warmupS={wi.get('warmupS')} / threads={wi.get('threads')}）",
        "",
        f"- 生成时间（UTC）：{payload['generatedAt']}",
        f"- 核对结果：**{passed}/{len(rows)} PASS**；B 段 console/pageerror：{len(payload.get('consoleErrors', []))} 条；"
        f"品牌巡检 console：{len(brand.get('consoleErrors', []))} 条",
        f"- 成片：`videos/{FINAL_VIDEO.name}`，时长 **{final_sec:.1f}s**"
        f"（A 段入口+等待 {a_sec if a_sec is not None else '?'}s + B 段报告重放 {b_sec if b_sec is not None else '?'}s，ffmpeg concat 拼接）。",
        "- 测量纪律：最终成片与全部画面核对只采用一个连贯的 repeat=3 批次 `" + run_code
        + "`（3 个一次性独立克隆轮次，串行）；整个录制会话曾因残留编排器被重复启动而额外产生 "
        "`RH-20261218-0005`，该批次原始 JSON、截图、首版视频与 CHECKLIST 完整归档于 `run-0005-superseded/`，"
        "未删除、未用其数字替换本批次，也未因结果不好而挑 run。A 段录制真实 POST 与真实等待态，"
        "关闭录制浏览器不影响服务端批次；B 段是对已终态 run 的只读重放，不再产生负载。全部数字绑定本目录 `"
        + run_code + ".json` 及 R1/R2/R3 子 run JSON，未挑选、未补造；null 指标在画面以「—/未」表达并在下表保留。",
        "- 缓存头：`cache-headers.txt` 为重启 :18080（含本轮 WebConfig 改动）后对真实路由的 curl 头断言；"
        "`/`、`/index.html`、`/report.html`、`/runs/**` 为 `no-cache`（条件请求实测 304），"
        "`/report-assets/**` 指纹资源为 `public, max-age=31536000, immutable`，`/api/**` 不加头。",
        "- 品牌：视频与 DOM 断言均为「朴数 Purdat」卡尺量柱标一套；报告/入口 DOM 无独立大写旧品牌词「Rehearsal」"
        "（Java 类名/代码注释/历史证据目录中的 Rehearsal 不属于画面）。入口侧栏出现的小写 `rehearsal-meta` "
        "是任务明确要求保留的真实容器名（基础设施标识符，非品牌字样）；环境区 DOM/JSON 另保留后端真实复现命令 "
        "`rehearse --run ...`，但录制取景把该证物块放在视口外，`VIEWPORT_BRAND_JS` 对最终环境取景的叶元素 "
        "rect 相交扫描为 0。目录导航为纯文字锚点（VS-12 去编号），无 `.toc__index`/数字前缀。",
    ]
    if retry_reason:
        md += [f"- ⚠️ **额外批次/重复启动说明（非因测量结果不佳而挑 run 重跑）**：{retry_reason}"]
    md += [
        "- 比对方法：zh-CN 归一化（去逗号/U+2212），允许格式化容差；repeat stats 由 record_vs9 从 attempts 原始值独立复算；"
        "入口/品牌/导航/缓存为本脚本增补的真实 DOM 与 HTTP 头采集。",
        "",
        "## 逐项核对（含 VS-9 原有 DOM↔JSON 项与 VS-13 增补项）",
        "",
        "| # | 核对项 | JSON/证据字段 | 期望值 | 画面/证据来源 | 摘录 | 结果 |",
        "|---:|---|---|---|---|---|---|",
    ]
    for i, r in enumerate(rows, 1):
        def cell(x) -> str:
            return str(x if x is not None else "—").replace("|", "\\|").replace("\n", " ")
        md.append(f"| {i} | {cell(r['item'])} | `{cell(r['jsonPath'])}` | `{cell(r['jsonValue'])[:180]}` "
                  f"| {cell(r['uiSource'])} | {cell(r['uiExcerpt'])[:240]} | **{r['match']}** |")
    md += ["", "## A 段时间线（入口 → 提交 → 诚实等待）", "", "| atSec | 镜头 | 说明 |", "|---:|---|---|"]
    for t in tl_a:
        md.append(f"| {t['atSec']} | {t['shot']} | {t.get('note', '').replace('|', '\\|')} |")
    offset = a_sec or 0
    md += ["", "## B 段时间线（报告只读重放；下表 atSec 已加上 A 段偏移得到成片时间）", "",
           "| 成片 atSec | B 段 atSec | 镜头 | 说明 |", "|---:|---:|---|---|"]
    for t in tl_b:
        md.append(f"| {round(float(t['atSec']) + offset, 1)} | {t['atSec']} | {t['shot']} | "
                  f"{t.get('note', '').replace('|', '\\|')} |")
    md += ["", "## 缓存头原始证据", "", "```text"]
    md += CACHE_EVIDENCE.read_text(encoding="utf-8").splitlines() if CACHE_EVIDENCE.exists() else ["(missing)"]
    md += ["```", ""]
    (HERE / "CHECKLIST.md").write_text("\n".join(md), encoding="utf-8")

    manifest = {
        "runCode": run_code,
        "generatedAt": payload["generatedAt"],
        "finalVideo": f"videos/{FINAL_VIDEO.name}",
        "durationsSec": {"final": round(final_sec, 1), "clipA": a_sec, "clipB": b_sec},
        "clips": {"a": str(CLIP_A.relative_to(HERE)), "b": str(CLIP_B.relative_to(HERE))},
        "shots": sorted(p.name for p in SHOTS.glob("*.png")),
        "checklist": {"pass": passed, "total": len(rows)},
        "retryReason": retry_reason,
        "brand": {
            "reportTitle": rb.get("title"),
            "headerBrand": rb.get("headerBrand"),
            "kicker": rb.get("kicker"),
            "footerBrand": rb.get("footerBrand"),
            "navLinkCount": rb.get("navLinkCount"),
            "navIndexCount": rb.get("navIndexCount"),
            "navLabels": [l.get("label") for l in (rb.get("navLinks") or [])],
            "brandWordMatches": rb.get("brandWordMatches"),
            "infraIdentifierMatches": rb.get("infraIdentifierMatches"),
        },
    }
    (HERE / "film-manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"CHECKLIST {passed}/{len(rows)} PASS -> CHECKLIST.md")
    return payload


# --------------------------------------------------------------------------- main
def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default=BASE_DEFAULT)
    ap.add_argument("--entry-check", action="store_true", help="只验证入口表单，不提交")
    ap.add_argument("--retry-reason", default=None, help="授权重试时记录原因（首个批次证据保留）")
    args = ap.parse_args()
    base = args.base.rstrip("/")
    globals()["BASE_DEFAULT"] = base

    if args.entry_check:
        run_entry_check(base)
        return

    # 1) A 段：真实提交 + 等待态录制。
    entry_facts = record_entry_phase(base)
    run_code = entry_facts["runCode"]
    print(f"PHASE_A_DONE runCode={run_code}", flush=True)

    # 2) 轮询落盘（测量在服务端串行执行；本脚本不并发任何基准）。
    view = poll_and_save(run_code)
    if view.get("status") != "SUCCEEDED":
        print(f"MEASUREMENT_NOT_SUCCEEDED status={view.get('status')} "
              f"error={view.get('errorCode')} {view.get('errorMessage')}")
        print("保留全部证据，不自动重跑；由人核对后用 --retry-reason 决定唯一一次重试。")
        sys.exit(2)

    # 3) B 段：复用 VS-9 脚本做只读重放录制 + 基础核对（子进程，其 sys.exit 不影响本进程）。
    env = dict(**__import__("os").environ)
    env["PYTHONIOENCODING"] = "utf-8"
    b_proc = subprocess.run(
        [sys.executable, str(B_SCRIPT), run_code, "--base", base],
        cwd=str(HERE), env=env,
    )
    if not CLIP_B.exists():
        print(f"PHASE_B_VIDEO_MISSING record_vs9 rc={b_proc.returncode}")
        sys.exit(3)

    # 4) 品牌/导航只读巡检。
    brand = collect_brand_nav(run_code)

    # 5) 拼接 + 时长。
    a_sec = probe_duration(CLIP_A)
    b_sec = probe_duration(CLIP_B)
    final_sec = concat_clips()
    print(f"CONCAT_DONE final={final_sec:.1f}s A={a_sec} B={b_sec}", flush=True)

    # 6) 增补核对 + 重渲染。
    payload = augment_and_render(run_code, view, entry_facts, brand, final_sec, a_sec, b_sec,
                                 args.retry_reason)
    failed = [r for r in payload["rows"] if r["match"] != "PASS"]
    print(f"DONE {payload['passCount']}/{payload['totalCount']} PASS, final={final_sec:.1f}s")
    if failed:
        print("FAILED ROWS:")
        for r in failed:
            print(" -", r["item"], "|", r.get("matchedToken"))
        sys.exit(4)


if __name__ == "__main__":
    main()
