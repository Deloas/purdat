# -*- coding: utf-8 -*-
"""VS-11 朴数 Purdat 品牌落地验收脚本。

被测对象：Vite dev server http://localhost:5173（?fixture=1 离线真实快照，不依赖后端/MySQL）。
验收项：
  1. 入口页 / 与报告页 /runs/RH-20261217-0020?fixture=1 的 title/品牌结构/文案断言；
  2. 390 / 768 / 1280 三视口两页均无横向滚动（文档级；数据表内部滚动除外）；
  3. 两页 console error / pageerror 为零；favicon 全套资源 HTTP 200 且 <link> 齐备；
  4. 页头/页脚品牌位、三视口页头同框截图，输出 after/screenshots/。
16/24/32/48 像素级证据与深浅底/模拟标签页证据见 shots/06-favicon-png-proof.png（export_assets.py）。

用法：python verify_brand.py
产物：after/checks.json、after/console.json、after/screenshots/*.png
"""
import json
from pathlib import Path

from playwright.sync_api import sync_playwright

HERE = Path(__file__).parent
OUT = HERE / "after"
SHOTS = OUT / "screenshots"
SHOTS.mkdir(parents=True, exist_ok=True)

BASE = "http://localhost:5173"
ENTRY_URL = BASE + "/"
REPORT_URL = BASE + "/runs/RH-20261217-0020?fixture=1"
RUN_CODE = "RH-20261217-0020"
VIEWPORTS = [("390", 390, 844), ("768", 768, 1024), ("1280", 1280, 900)]

FAVICON_ASSETS = [
    "/favicon.svg",
    "/favicon.ico",
    "/favicon-16.png",
    "/favicon-32.png",
    "/favicon-48.png",
    "/apple-touch-icon.png",
    "/brand/purdat-lockup-horizontal.svg",
    "/brand/purdat-lockup-horizontal-reverse.svg",
]

console_errors = []
page_errors = []
checks = {}
details = {"viewports": {}, "assets": {}}


def attach(page, tag):
    def on_console(m):
        if m.type == "error":
            console_errors.append(f"[{tag}] console.{m.type}: {m.text}")

    page.on("console", on_console)
    page.on("pageerror", lambda e: page_errors.append(f"[{tag}] pageerror: {e}"))


def hscroll_metrics(page):
    return page.evaluate(
        "() => ({ sw: document.documentElement.scrollWidth,"
        " cw: document.documentElement.clientWidth, bsw: document.body.scrollWidth,"
        " innerW: window.innerWidth })"
    )


with sync_playwright() as pw:
    browser = pw.chromium.launch(headless=True)

    # ---------- 1) favicon / 品牌资产 HTTP 可达性（独立 request 上下文） ----------
    req_ctx = browser.new_context(locale="zh-CN")
    request = req_ctx.request
    for path in FAVICON_ASSETS:
        resp = request.get(BASE + path)
        body = resp.body()
        details["assets"][path] = {
            "status": resp.status,
            "contentType": resp.headers.get("content-type", ""),
            "bytes": len(body),
        }
        checks[f"asset-200 {path}"] = resp.status == 200 and len(body) > 0
    req_ctx.close()

    # ---------- 2) 三视口：报告页 + 入口页截图 / 横滚 / 基础断言 ----------
    desktop_report = None
    desktop_entry = None

    for name, w, h in VIEWPORTS:
        ctx = browser.new_context(viewport={"width": w, "height": h}, locale="zh-CN")

        # ---- 报告页 ----
        rp = ctx.new_page()
        attach(rp, f"report-{name}")
        rp.goto(REPORT_URL, wait_until="load")
        rp.wait_for_selector(".app-header .brand__mark", timeout=15000)
        rp.wait_for_selector(".hero-kicker__run", timeout=15000)
        rp.wait_for_timeout(1000)  # 字体/reveal 稳定

        rp.evaluate("window.scrollTo(0, 0)")
        rp.wait_for_timeout(300)
        rp.screenshot(path=str(SHOTS / f"report-{name}-top.png"))
        rp.locator(".app-header").screenshot(path=str(SHOTS / f"header-report-{name}.png"))

        m_top = hscroll_metrics(rp)
        rp.evaluate("window.scrollTo(0, document.body.scrollHeight)")
        rp.wait_for_timeout(600)  # reveal 终态/图表
        m_bottom = hscroll_metrics(rp)
        details["viewports"][f"report-{name}"] = {"top": m_top, "bottom": m_bottom}
        checks[f"no-hscroll-report-{name}"] = (
            m_top["sw"] <= m_top["innerW"] + 1 and m_bottom["sw"] <= m_bottom["innerW"] + 1
        )

        if name == "1280":
            rp.evaluate("window.scrollTo(0, 0)")
            rp.wait_for_timeout(300)
            rp.locator(".site-footer__brand").screenshot(path=str(SHOTS / "footer-brand-1280.png"))
            desktop_report = rp

        # ---- 入口页（同一视口上下文，新开 page） ----
        ep = ctx.new_page()
        attach(ep, f"entry-{name}")
        ep.goto(ENTRY_URL, wait_until="load")
        ep.wait_for_selector(".entry__title", timeout=15000)
        ep.wait_for_selector(".app-header .brand__mark", timeout=15000)
        ep.wait_for_timeout(900)

        ep.evaluate("window.scrollTo(0, 0)")
        ep.wait_for_timeout(300)
        ep.screenshot(path=str(SHOTS / f"entry-{name}-top.png"))
        ep.locator(".app-header").screenshot(path=str(SHOTS / f"header-entry-{name}.png"))

        e_top = hscroll_metrics(ep)
        ep.evaluate("window.scrollTo(0, document.body.scrollHeight)")
        ep.wait_for_timeout(500)
        e_bottom = hscroll_metrics(ep)
        details["viewports"][f"entry-{name}"] = {"top": e_top, "bottom": e_bottom}
        checks[f"no-hscroll-entry-{name}"] = (
            e_top["sw"] <= e_top["innerW"] + 1 and e_bottom["sw"] <= e_bottom["innerW"] + 1
        )

        if name == "1280":
            ep.evaluate("window.scrollTo(0, 0)")
            ep.wait_for_timeout(200)
            desktop_entry = ep

        if name != "1280":
            ctx.close()

    # ---------- 3) 桌面端结构/文案/一致性断言（复用 1280 上下文） ----------
    assert desktop_report is not None and desktop_entry is not None
    rp, ep = desktop_report, desktop_entry

    title_r = rp.title()
    title_e = ep.title()
    details["titles"] = {"report": title_r, "entry": title_e}
    checks["title-report-branded"] = "朴数 Purdat" in title_r
    checks["title-entry-branded"] = "朴数 Purdat" in title_e

    brand_r = rp.evaluate(
        """() => {
          const link = document.querySelector('.app-header a.brand');
          const mark = document.querySelector('.app-header .brand__mark');
          return {
            ariaLabel: link ? link.getAttribute('aria-label') : null,
            zh: (document.querySelector('.app-header .brand__zh') || {}).textContent || null,
            en: (document.querySelector('.app-header .brand__en') || {}).textContent || null,
            tag: (document.querySelector('.app-header .brand__tag') || {}).textContent || null,
            markTag: mark ? mark.tagName.toLowerCase() : null,
            markPaths: document.querySelectorAll('.app-header .brand__mark path').length,
            markEllipses: document.querySelectorAll('.app-header .brand__mark ellipse').length,
            markColor: mark ? getComputedStyle(mark).color : null,
            markBox: mark ? (() => { const r = mark.getBoundingClientRect();
              return { w: Math.round(r.width), h: Math.round(r.height) }; })() : null,
            href: link ? link.getAttribute('href') : null,
          };
        }"""
    )
    details["header-brand-report"] = brand_r
    checks["header-aria-label"] = brand_r["ariaLabel"] == "朴数 Purdat，返回新建预演页"
    checks["header-zh"] = brand_r["zh"] == "朴数"
    checks["header-en"] = brand_r["en"] == "Purdat"
    checks["header-tag-kept"] = brand_r["tag"] == "变更预演 · 证据报告"
    checks["header-mark-geometry"] = brand_r["markTag"] == "svg" and brand_r["markPaths"] == 10 and brand_r["markEllipses"] == 1
    checks["header-mark-ink-color"] = brand_r["markColor"] in ("rgb(29, 26, 20)", "rgba(29, 26, 20, 1)")
    checks["header-brand-href"] = brand_r["href"] == "/"

    # 两页页头品牌结构一致（同一 AppHeader 组件）
    brand_e_html = ep.evaluate(
        "() => document.querySelector('.app-header a.brand').innerHTML.replace(/\\s+/g, ' ').trim()"
    )
    brand_r_html = rp.evaluate(
        "() => document.querySelector('.app-header a.brand').innerHTML.replace(/\\s+/g, ' ').trim()"
    )
    details["brand-html-identical"] = brand_e_html == brand_r_html
    checks["header-brand-identical-across-pages"] = brand_e_html == brand_r_html

    # favicon link 标签齐备
    links = rp.evaluate(
        """() => Array.from(document.querySelectorAll('link[rel~="icon"], link[rel="apple-touch-icon"]'))
                  .map(l => ({ rel: l.getAttribute('rel'), sizes: l.getAttribute('sizes'),
                               type: l.getAttribute('type'), href: l.getAttribute('href') }))"""
    )
    details["favicon-links"] = links
    hrefs = {l["href"] for l in links}
    for required in ["/favicon.ico", "/favicon.svg", "/favicon-16.png", "/favicon-32.png",
                     "/favicon-48.png", "/apple-touch-icon.png"]:
        checks[f"link-tag {required}"] = required in hrefs

    # 报告页 kicker / 页脚
    kicker = rp.locator(".hero-kicker__run").inner_text()
    footer = rp.locator(".site-footer__brand").inner_text()
    details["kicker"] = kicker
    details["footer-brand"] = footer
    checks["kicker-purdat-report"] = kicker.startswith("PURDAT REPORT") and RUN_CODE in kicker
    checks["footer-branded"] = "朴数" in footer and "Purdat" in footer
    checks["footer-has-mark"] = rp.locator(".site-footer__brand .site-footer__mark path").count() == 10

    # 入口页 eyebrow
    eyebrow = ep.locator(".entry__eyebrow").inner_text()
    details["entry-eyebrow"] = eyebrow
    checks["entry-eyebrow"] = eyebrow.strip() == "PURDAT · 新建预演"

    # 界面可见文案不得残留旧品牌名（代码注释/属性除外）
    body_text_r = rp.locator("body").inner_text()
    body_text_e = ep.locator("body").inner_text()
    checks["no-visible-db-rehearsal-report"] = "DB Rehearsal" not in body_text_r
    checks["no-visible-db-rehearsal-entry"] = "DB Rehearsal" not in body_text_e
    checks["no-visible-rehearsal-report-en"] = "REHEARSAL REPORT" not in body_text_r
    checks["no-visible-new-rehearsal"] = "NEW REHEARSAL" not in body_text_e

    # 页头高度两页一致（粘性不跳）
    hdr = rp.evaluate(
        "() => { const a = document.querySelector('.app-header').getBoundingClientRect();"
        " const b = document.querySelector('.app-header'); return { h: a.height } }"
    )
    hdr_e = ep.evaluate(
        "() => document.querySelector('.app-header').getBoundingClientRect().height"
    )
    details["header-height"] = {"report": hdr["h"], "entry": hdr_e}
    checks["header-height-match"] = abs(hdr["h"] - hdr_e) <= 1

    # ---------- 4) console 零错误 ----------
    (OUT / "console.json").write_text(
        json.dumps({"consoleErrors": console_errors, "pageErrors": page_errors},
                   ensure_ascii=False, indent=2),
        encoding="utf-8",
    )
    checks["console-zero-errors"] = len(console_errors) == 0 and len(page_errors) == 0

    browser.close()

passed = sum(1 for v in checks.values() if v)
summary = {
    "passed": passed,
    "total": len(checks),
    "checks": checks,
    "details": details,
    "consoleErrors": console_errors,
    "pageErrors": page_errors,
}
(OUT / "checks.json").write_text(
    json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8"
)
print(f"[vs11-brand] {passed}/{len(checks)} checks passed")
for k, v in checks.items():
    if not v:
        print(f"  FAIL: {k}")
if console_errors or page_errors:
    print("CONSOLE:", json.dumps(console_errors + page_errors, ensure_ascii=False, indent=2))
