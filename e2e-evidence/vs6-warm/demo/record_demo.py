# -*- coding: utf-8 -*-
"""
VS-6 两分钟真实演示录制（不是 fixture）。

严格按产品文档 §5.2 的镜头顺序操作真实 http://localhost:18080：
  入口页 -> 粘贴两条 ALTER（INSTANT 加列 + FORCE 真实重建）-> 解析反馈 ->
  目标/克隆方式 -> 高级参数 -> 提交 -> 运行阶段 -> 报告：批次结论 / 阶段轨迹 /
  负载影响（当前为真实空态）/ 语句证据 / 环境指纹 / Markdown 导出 -> 返回入口看最近运行。

产出（与本脚本同目录）：
  videos/vs6-demo-real-flow-1440.webm   1440x900 Playwright 录屏
  shots/*.png                           关键镜头截图
  timeline.json                         镜头时间轴（相对录制起点的秒数）
  facts.json                            从真实 DOM/API 采集的画面事实
  <runCode>-report.md                   页面「下载 Markdown」按钮真实导出

用法：
  python record_demo.py [--base http://localhost:18080]
"""
from __future__ import annotations

import argparse
import json
import shutil
import time
import urllib.request
from pathlib import Path

from playwright.sync_api import sync_playwright

HERE = Path(__file__).resolve().parent
SHOTS = HERE / "shots"
VIDEOS = HERE / "videos"
SHOTS.mkdir(exist_ok=True)
VIDEOS.mkdir(exist_ok=True)

# 与 §5.2 同为「两条 ALTER」：第 1 条预期 INSTANT 不重建，第 2 条在 10 万行上真实重建。
# 注意：这是真实系统当前数据规模（100k 行）下的确定性批次，不是文档旧稿虚构的 120 万行。
DEMO_SQL = (
    "ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';\n"
    "ALTER TABLE orders FORCE;"
)

# 每个镜头的计划停留（毫秒）。总时长目标约 120s，实际以 timeline.json 为准。
DWELL = {
    "entry": 4000,
    "paste": 5600,
    "clone": 4600,
    "advanced": 2400,
    "presubmit": 1400,
    "running_early": 1800,
    "running_mid": 3200,
    "hero": 7200,
    "conclusion": 4400,
    "track": 5200,
    "impact": 4000,
    "stmt1": 6200,
    "stmt2": 5600,
    "probes": 4000,
    "environment": 4400,
    "markdown": 3800,
    "recent": 3800,
}


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="http://localhost:18080")
    args = ap.parse_args()
    base = args.base.rstrip("/")

    timeline: list[dict] = []
    facts: dict = {"base": base, "sql": DEMO_SQL}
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
            accept_downloads=True,
        )
        context.grant_permissions(["clipboard-read", "clipboard-write"], origin=base)
        page = context.new_page()
        page.on("console", lambda m: errors.append(f"console.{m.type}: {m.text}") if m.type == "error" else None)
        page.on("pageerror", lambda e: errors.append(f"pageerror: {e}"))

        video_path: Path | None = None
        run_code = ""
        try:
            # ---------- 镜头 1（0:00）：入口页 ----------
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

            # ---------- 镜头 2（0:06）：粘贴两条 ALTER，真实解析预览 ----------
            page.evaluate("(t) => navigator.clipboard.writeText(t)", DEMO_SQL)
            page.click("#sql-input")
            page.keyboard.press("Control+A")
            page.keyboard.press("Control+V")
            page.wait_for_function(
                "document.querySelector('#parse-status .parse__count strong')?.textContent?.trim() === '2'",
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

            # ---------- 镜头 3（0:12）：目标指纹 + 克隆方式（默认 CLONE） ----------
            clone_fieldset = page.locator("fieldset.clone-group")
            clone_fieldset.scroll_into_view_if_needed()
            page.wait_for_timeout(700)
            checked = page.locator("input[name='cloneMethod']:checked").input_value()
            facts["cloneMethodBeforeSubmit"] = checked
            page.screenshot(path=str(SHOTS / "03-target-clone.png"))
            mark("03-target-clone", f"克隆方式选中值={checked}（空串=跟随服务端默认 CLONE）")
            page.wait_for_timeout(DWELL["clone"])

            # ---------- 镜头 4（0:16）：高级参数 ----------
            page.locator("details summary", has_text="高级参数").click()
            page.wait_for_timeout(600)
            page.locator("#title-input").fill("VS-6 两分钟演示：INSTANT 加列 + FORCE 重建")
            page.wait_for_timeout(500)
            page.screenshot(path=str(SHOTS / "04-advanced.png"))
            mark("04-advanced", "展开高级参数并填写标题")
            page.wait_for_timeout(DWELL["advanced"])

            # ---------- 镜头 5（0:18）：提交 ----------
            submit = page.locator("button.entry__submit")
            submit.scroll_into_view_if_needed()
            page.wait_for_timeout(400)
            page.screenshot(path=str(SHOTS / "05-presubmit.png"))
            mark("05-presubmit", "提交前最后一帧")
            page.wait_for_timeout(DWELL["presubmit"])
            with page.expect_navigation(url=lambda u: "/runs/" in u, wait_until="domcontentloaded", timeout=20000):
                submit.click()
            page.wait_for_url("**/runs/**", timeout=20000)
            run_code = page.url.rsplit("/", 1)[-1]
            facts["runCode"] = run_code
            mark("06-submitted", f"跳转运行页 {run_code}")

            # ---------- 镜头 6（0:18-0:30）：真实阶段轮询 ----------
            page.wait_for_selector(".rp", timeout=15000)
            page.wait_for_timeout(DWELL["running_early"])
            page.screenshot(path=str(SHOTS / "07-running-early.png"))
            mark("07-running-early", "运行早期阶段条")
            page.wait_for_timeout(DWELL["running_mid"])
            page.screenshot(path=str(SHOTS / "08-running-mid.png"))
            mark("08-running-mid", "运行中段（EXECUTE 窗口）")

            # ---------- 镜头 7（0:30+）：报告 hero ----------
            page.wait_for_selector(".report-hero", timeout=240000)
            page.wait_for_timeout(1400)  # 等 v-reveal 与数字渲染稳定
            page.screenshot(path=str(SHOTS / "09-hero.png"))
            facts["hero"] = page.evaluate(
                """() => ({
                    text: document.querySelector('.report-hero')?.innerText?.slice(0, 2500) || ''
                })"""
            )
            mark("09-hero", "报告 hero 与批次结论")
            page.wait_for_timeout(DWELL["hero"])

            # ---------- 镜头 8（0:34）：批次结论 ----------
            page.evaluate(
                "() => document.querySelector('#sec-conclusion')?.scrollIntoView({behavior:'smooth', block:'start'})"
            )
            page.wait_for_timeout(800)
            page.screenshot(path=str(SHOTS / "10-conclusion.png"))
            facts["conclusion"] = page.evaluate(
                "() => document.querySelector('#sec-conclusion')?.innerText?.slice(0, 3000) || ''"
            )
            mark("10-conclusion", "01 批次结论（halfApplied 警示）")
            page.wait_for_timeout(DWELL["conclusion"])

            # ---------- 镜头 9（0:42）：阶段轨迹（替代旧稿虚构的滚动行数） ----------
            page.evaluate(
                "() => document.querySelector('#sec-track')?.scrollIntoView({behavior:'smooth', block:'start'})"
            )
            page.wait_for_timeout(800)
            page.screenshot(path=str(SHOTS / "11-track.png"))
            facts["track"] = page.evaluate(
                "() => document.querySelector('#sec-track')?.innerText?.slice(0, 3500) || ''"
            )
            mark("11-track", "02 阶段轨迹（真实 stageTrack 耗时）")
            page.wait_for_timeout(DWELL["track"])

            # ---------- 镜头 10（0:52）：负载/QPS 影响——当前真实空态 ----------
            page.evaluate(
                "() => document.querySelector('#sec-impact')?.scrollIntoView({behavior:'smooth', block:'start'})"
            )
            page.wait_for_timeout(800)
            page.screenshot(path=str(SHOTS / "12-impact-empty.png"))
            facts["impact"] = page.evaluate(
                "() => document.querySelector('#sec-impact')?.innerText?.slice(0, 2500) || ''"
            )
            mark("12-impact-empty", "03 负载影响：当前入口未启用 QPS/MDL 场景，画面为真实空态")
            page.wait_for_timeout(DWELL["impact"])

            # ---------- 镜头 11（1:00）：语句 #1 INSTANT ----------
            stmt1 = page.locator("#sec-statements .statement").nth(0)
            stmt1.scroll_into_view_if_needed()
            page.wait_for_timeout(800)
            page.screenshot(path=str(SHOTS / "13-stmt1.png"))
            facts["stmt1"] = stmt1.inner_text()[:4000]
            mark("13-stmt1", "语句 #1：预期 INSTANT / 不重建 / TABLE_ID 不变")
            page.wait_for_timeout(DWELL["stmt1"])

            # ---------- 镜头 12（1:12）：语句 #2 真实重建 ----------
            stmt2 = page.locator("#sec-statements .statement").nth(1)
            stmt2.scroll_into_view_if_needed()
            page.wait_for_timeout(800)
            page.screenshot(path=str(SHOTS / "14-stmt2.png"))
            facts["stmt2"] = stmt2.inner_text()[:6000]
            mark("14-stmt2", "语句 #2：FORCE 真实重建（INPLACE_REBUILD + TABLE_ID 变化 + stage 序列）")
            page.wait_for_timeout(DWELL["stmt2"])

            # 探针证据链镜头（H1–H4 诚实判定）
            page.evaluate(
                """() => {
                    const blocks = document.querySelectorAll('#sec-statements .verdict-block--full');
                    const last = blocks[blocks.length - 1];
                    last?.scrollIntoView({behavior:'smooth', block:'center'});
                }"""
            )
            page.wait_for_timeout(800)
            page.screenshot(path=str(SHOTS / "15-probes.png"))
            mark("15-probes", "ALGORITHM 探针阶梯证据")
            page.wait_for_timeout(DWELL["probes"])

            # ---------- 镜头 13（1:38）：环境指纹 ----------
            page.evaluate(
                "() => document.querySelector('#sec-environment')?.scrollIntoView({behavior:'smooth', block:'start'})"
            )
            page.wait_for_timeout(800)
            page.screenshot(path=str(SHOTS / "16-environment.png"))
            facts["environment"] = page.evaluate(
                "() => document.querySelector('#sec-environment')?.innerText?.slice(0, 4000) || ''"
            )
            mark("16-environment", "04 环境指纹 / 克隆校验 / 报告指纹")
            page.wait_for_timeout(DWELL["environment"])

            # ---------- 镜头 14（1:46）：Markdown 导出 ----------
            copy_btn = page.locator("button", has_text="复制完整 Markdown 报告")
            copy_btn.scroll_into_view_if_needed()
            page.wait_for_timeout(500)
            copy_btn.click()
            page.wait_for_timeout(700)
            with page.expect_download(timeout=15000) as dl_info:
                page.locator("button", has_text="下载").first.click()
            download = dl_info.value
            md_path = HERE / f"{run_code}-report.md"
            download.save_as(str(md_path))
            facts["markdownFile"] = md_path.name
            facts["markdownBytes"] = md_path.stat().st_size
            page.screenshot(path=str(SHOTS / "17-markdown.png"))
            mark("17-markdown", f"复制 + 真实下载 {md_path.name}（{md_path.stat().st_size} B）")
            page.wait_for_timeout(DWELL["markdown"])

            # ---------- 镜头 15（1:54）：返回入口，最近运行 ----------
            page.goto(base + "/", wait_until="networkidle")
            page.wait_for_selector(".recent-item", timeout=15000)
            page.wait_for_function(
                f"Array.from(document.querySelectorAll('.recent-item__code')).some(e=>e.textContent.trim()==='{run_code}')",
                timeout=15000,
            )
            page.locator(".recent-list").scroll_into_view_if_needed()
            page.wait_for_timeout(900)
            page.screenshot(path=str(SHOTS / "18-recent.png"))
            facts["recent"] = page.evaluate(
                "() => Array.from(document.querySelectorAll('.recent-item')).slice(0,3).map(e=>e.innerText.trim())"
            )
            mark("18-recent", f"返回入口，最近运行首条为 {run_code}")
            page.wait_for_timeout(DWELL["recent"])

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

            # 拉取真实 API 报告作为画面事实底稿
            if run_code:
                try:
                    with urllib.request.urlopen(f"{base}/api/runs/{run_code}", timeout=20) as resp:
                        api_json = json.loads(resp.read().decode("utf-8"))
                    (HERE / f"{run_code}.json").write_text(
                        json.dumps(api_json, ensure_ascii=False, indent=2), encoding="utf-8"
                    )
                except Exception as exc:  # noqa: BLE001
                    errors.append(f"fetch-api-json: {exc!r}")

            video = page.video
            if video is not None:
                video_path = Path(video.path())
            context.close()
            browser.close()

    if video_path and video_path.exists():
        target = VIDEOS / "vs6-demo-real-flow-1440.webm"
        if target.exists():
            target.unlink()
        shutil.move(str(video_path), str(target))
        print(f"VIDEO={target} ({target.stat().st_size} B)", flush=True)
    print(f"TOTAL_SEC={time.monotonic() - t0:.1f}", flush=True)
    if errors:
        print("ERRORS:")
        for e in errors:
            print(" -", e)


if __name__ == "__main__":
    main()
