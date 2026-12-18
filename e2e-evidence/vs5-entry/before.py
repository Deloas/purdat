# -*- coding: utf-8 -*-
"""VS-5 改前证据：VS-1 原生粘贴页（:18080/）+ VS-4 报告页 03 节三个平铺深色日志块。

用法：
    python before.py
产物：before/screenshots/*.png、before/console-before.json
前置：后端已在 :18080 启动（静态资源为 207d3bf 构建产物）。
"""
import json
from pathlib import Path

from playwright.sync_api import sync_playwright

ROOT = Path(__file__).parent / "before"
SHOTS = ROOT / "screenshots"
SHOTS.mkdir(parents=True, exist_ok=True)

BASE = "http://localhost:18080"
errors = []

with sync_playwright() as pw:
    browser = pw.chromium.launch(headless=True)

    # 1) 原生 VS-1 入口页（桌面 + 移动）
    for width, height, label in [(1440, 900, "1440"), (390, 844, "390")]:
        ctx = browser.new_context(viewport={"width": width, "height": height}, locale="zh-CN")
        page = ctx.new_page()
        page.on("console", lambda m: errors.append(f"[{label}] console.{m.type}: {m.text}") if m.type == "error" else None)
        page.on("pageerror", lambda e: errors.append(f"[{label}] pageerror: {e}"))
        page.goto(f"{BASE}/", wait_until="domcontentloaded")
        page.wait_for_selector("#sql-input", timeout=15000)
        page.wait_for_selector("#recent-body tr", timeout=15000)
        page.wait_for_timeout(1800)  # 等 parse-preview / target 回填
        page.screenshot(path=str(SHOTS / f"entry-{label}-top.png"))
        if label == "1440":
            page.screenshot(path=str(SHOTS / "entry-1440-full.png"), full_page=True)
        ctx.close()

    # 2) 旧报告页 03 节：三个平铺的深色 EvidenceBlock
    ctx = browser.new_context(viewport={"width": 1440, "height": 1000}, locale="zh-CN")
    page = ctx.new_page()
    page.on("console", lambda m: errors.append(f"[report] console.{m.type}: {m.text}") if m.type == "error" else None)
    page.on("pageerror", lambda e: errors.append(f"[report] pageerror: {e}"))
    page.goto(f"{BASE}/runs/RH-20261217-0020?fixture=1", wait_until="domcontentloaded")
    page.wait_for_selector(".metric-row .metric__value", timeout=20000)
    page.wait_for_timeout(1200)
    grid = page.locator("#sec-impact .block-grid").last
    grid.scroll_into_view_if_needed()
    page.wait_for_timeout(900)
    grid.screenshot(path=str(SHOTS / "sec03-logs-flat.png"))
    page.locator("#sec-impact").screenshot(path=str(SHOTS / "sec03-full.png"))
    # 深色面积量化：三个 .evidence 块的 boundingBox 面积合计
    areas = page.evaluate(
        """() => [...document.querySelectorAll('#sec-impact .block-grid .evidence')]
           .map(el => { const r = el.getBoundingClientRect(); return {w: r.width, h: r.height, area: Math.round(r.width*r.height)}; })"""
    )
    (ROOT / "log-areas-before.json").write_text(json.dumps(areas, ensure_ascii=False, indent=2), encoding="utf-8")
    ctx.close()
    browser.close()

(ROOT / "console-before.json").write_text(json.dumps(errors, ensure_ascii=False, indent=2), encoding="utf-8")
print(f"before screenshots -> {SHOTS}")
print(f"console errors: {len(errors)}")
for e in errors:
    print(" ", e[:300])
