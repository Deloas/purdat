# -*- coding: utf-8 -*-
"""VS-11 补充证据：真实页面页头/页脚品牌位 @3x 像素特写（判断小尺寸识别性）。"""
from pathlib import Path
from playwright.sync_api import sync_playwright

HERE = Path(__file__).parent
OUT = HERE / "after" / "screenshots"
OUT.mkdir(parents=True, exist_ok=True)

with sync_playwright() as pw:
    browser = pw.chromium.launch(headless=True)
    ctx = browser.new_context(
        viewport={"width": 1280, "height": 900},
        device_scale_factor=3,
        locale="zh-CN",
    )
    page = ctx.new_page()
    page.goto("http://localhost:5173/runs/RH-20261217-0020?fixture=1", wait_until="load")
    page.wait_for_selector(".app-header .brand__mark", timeout=15000)
    page.wait_for_timeout(1200)
    page.locator(".app-header .brand").screenshot(path=str(OUT / "closeup-brand-header@3x.png"))
    page.locator(".app-header .brand__mark").screenshot(path=str(OUT / "closeup-mark-header@3x.png"))
    page.locator(".site-footer__brand").screenshot(path=str(OUT / "closeup-brand-footer@3x.png"))

    # 390 移动档 @3x
    mctx = browser.new_context(
        viewport={"width": 390, "height": 844}, device_scale_factor=3, locale="zh-CN"
    )
    mp = mctx.new_page()
    mp.goto("http://localhost:5173/", wait_until="load")
    mp.wait_for_selector(".app-header .brand__mark", timeout=15000)
    mp.wait_for_timeout(1000)
    mp.locator(".app-header .brand").screenshot(path=str(OUT / "closeup-brand-header-390@3x.png"))
    browser.close()
print("closeups ->", OUT)
