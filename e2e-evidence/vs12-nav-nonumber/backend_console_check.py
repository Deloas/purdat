# -*- coding: utf-8 -*-
"""VS-12 真实后端复核：mvn test 已把新构建资源复制进 target/classes，
:18080 运行实例按请求读盘即服务新 hash 包。本脚本对真实后端（非静态夹具）
验证入口页 / 与报告页 ?fixture=1 的 console/pageerror/HTTP 状态，
补齐 verify_nav.py 中静态服务器无法响应 /api/* 的环境性缺口。

产物：after/backend-console.json、after/screenshots/backend-entry-1440.png、
      after/screenshots/backend-report-1440.png
用法：python backend_console_check.py
"""
import json
from pathlib import Path

from playwright.sync_api import sync_playwright

HERE = Path(__file__).parent
OUT = HERE / "after"
SHOTS = OUT / "screenshots"
BASE = "http://127.0.0.1:18080"

problems = []
bad_responses = []
checks = {}

with sync_playwright() as pw:
    b = pw.chromium.launch(headless=True)
    ctx = b.new_context(viewport={"width": 1440, "height": 900}, locale="zh-CN")
    pg = ctx.new_page()
    pg.on("console", lambda m: problems.append(f"console.{m.type}: {m.text}") if m.type == "error" else None)
    pg.on("pageerror", lambda e: problems.append(f"pageerror: {e}"))
    pg.on("response", lambda r: bad_responses.append({"status": r.status, "url": r.url}) if r.status >= 400 else None)

    # 入口页：真实 /api/target、/api/runs、POST /api/parse-preview
    pg.goto(BASE + "/", wait_until="load")
    pg.wait_for_selector(".entry__title", timeout=15000)
    pg.wait_for_timeout(1800)  # 等 target/recent/preview 防抖请求落定
    entry_assets = pg.evaluate(
        "() => ({css:[...document.querySelectorAll('link[rel=stylesheet]')].map(l=>l.href),"
        "js:[...document.querySelectorAll('script[src]')].map(s=>s.src)})"
    )
    checks["entry-title-rendered"] = pg.locator(".entry__title").count() == 1
    pg.screenshot(path=str(SHOTS / "backend-entry-1440.png"))

    # 报告页：离线 fixture 渲染，console 必须零错误
    pg.goto(BASE + "/runs/RH-20261217-0020?fixture=1", wait_until="load")
    pg.wait_for_selector("nav.toc", timeout=15000)
    pg.wait_for_timeout(1000)
    report_assets = pg.evaluate(
        "() => ({css:[...document.querySelectorAll('link[rel=stylesheet]')].map(l=>l.href),"
        "js:[...document.querySelectorAll('script[src]')].map(s=>s.src),"
        "tocLinks:document.querySelectorAll('.toc__link').length,"
        "tocIndex:document.querySelectorAll('.toc__index').length})"
    )
    checks["report-toc-5-links"] = report_assets["tocLinks"] == 5
    checks["report-toc-zero-index"] = report_assets["tocIndex"] == 0
    checks["served-new-hash-assets"] = (
        any("main-yM925ue0" in u for u in report_assets["js"])
        and any("main-BoAztBcK" in u for u in report_assets["css"])
    )
    pg.screenshot(path=str(SHOTS / "backend-report-1440.png"))
    b.close()

api_bad = [r for r in bad_responses if "/api/" in r["url"]]
non_api_bad = [r for r in bad_responses if "/api/" not in r["url"]]
checks["zero-console-page-errors"] = len(problems) == 0
checks["zero-non-api-http-errors"] = len(non_api_bad) == 0
checks["api-responded"] = len(api_bad) == 0  # 真实后端下 /api/* 不应有 4xx/5xx

result = {
    "base": BASE,
    "passed": sum(checks.values()),
    "total": len(checks),
    "checks": checks,
    "problems": problems,
    "badResponses": bad_responses,
    "entryAssets": entry_assets,
    "reportAssets": report_assets,
}
(OUT / "backend-console.json").write_text(
    json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8"
)
print(json.dumps(result, ensure_ascii=False, indent=2))
