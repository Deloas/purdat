# -*- coding: utf-8 -*-
"""VS-10 构建产物烟雾验证：对回灌后的 static（经 serve_built.py 转发）跑
核心路径，确认 vite 产物（非 dev server）可用且无 console 错误。"""
import json
from pathlib import Path

from playwright.sync_api import sync_playwright

HERE = Path(__file__).parent
OUT = HERE / "after"
BASE = "http://127.0.0.1:8099"
URL = BASE + "/runs/RH-20261217-0020?fixture=1"

errors = []
checks = {}

with sync_playwright() as pw:
    b = pw.chromium.launch(headless=True)

    # 1440 报告页核心链路
    ctx = b.new_context(viewport={"width": 1440, "height": 900}, locale="zh-CN")
    pg = ctx.new_page()
    pg.on("console", lambda m: errors.append(f"console.{m.type}: {m.text}") if m.type == "error" else None)
    pg.on("pageerror", lambda e: errors.append(f"pageerror: {e}"))
    pg.goto(URL, wait_until="load")
    pg.wait_for_selector("nav.toc", timeout=15000)
    pg.wait_for_timeout(800)

    checks["built-toc-rendered"] = pg.locator(".toc__link").count() == 5
    pg.screenshot(path=str(OUT / "screenshots" / "built-1440-nav.png"))

    pg.click('a[href="#sec-statements"]')
    pg.wait_for_timeout(900)
    top = pg.evaluate(
        "() => document.getElementById('sec-statements').getBoundingClientRect().top"
    )
    active = pg.evaluate(
        "() => { const a=document.querySelector('.toc__link.is-active');"
        " return a ? a.getAttribute('href') : null; }"
    )
    checks["built-click-land"] = 55 <= top <= 185
    checks["built-spy-active"] = active == "#sec-statements"

    # 390 无横滚
    ctx2 = b.new_context(viewport={"width": 390, "height": 844}, locale="zh-CN")
    m = ctx2.new_page()
    m.on("console", lambda msg: errors.append(f"[390] console.{msg.type}: {msg.text}") if msg.type == "error" else None)
    m.goto(URL, wait_until="load")
    m.wait_for_selector("nav.toc", timeout=15000)
    m.wait_for_timeout(700)
    metrics = m.evaluate(
        "() => ({sw: document.documentElement.scrollWidth, cw: document.documentElement.clientWidth})"
    )
    checks["built-no-h-scroll-390"] = metrics["sw"] <= metrics["cw"] + 1
    m.screenshot(path=str(OUT / "screenshots" / "built-390-nav.png"))

    # 入口页（同一 bundle，路由切 EntryView）
    pe = ctx.new_page()
    pe.goto(BASE + "/", wait_until="load")
    pe.wait_for_selector(".entry__title", timeout=15000)
    checks["built-entry-renders"] = pe.locator(".app-header .brand").count() == 1

    checks["built-console-zero"] = len(errors) == 0
    result = {"passed": sum(checks.values()), "total": len(checks),
              "checks": checks, "errors": errors, "metrics390": metrics}
    (OUT / "built-checks.json").write_text(
        json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8"
    )
    print(json.dumps(result, ensure_ascii=False, indent=2))
    b.close()
