# -*- coding: utf-8 -*-
"""VS-10 顶部导航去 Tab 化（tab 条 -> 粘性目录索引）证据脚本。

用法：
  python nav_check.py before   # 改前：三视口导航/入口页截图 + 旧导航计算样式
  python nav_check.py after    # 改后：同名截图 + 全量 Playwright 断言 + 对照图

被测对象：Vite dev server http://localhost:5173（?fixture=1 离线真实快照，不依赖后端）。
产物：before|after/screenshots/*.png、before/nav-styles.json、after/checks.json、
      after/console.json、compare-*-nav.png（改前/改后上下拼接）。
"""
import json
import sys
from pathlib import Path

from playwright.sync_api import sync_playwright

MODE = sys.argv[1] if len(sys.argv) > 1 else "after"
HERE = Path(__file__).parent
OUT = HERE / MODE
SHOTS = OUT / "screenshots"
SHOTS.mkdir(parents=True, exist_ok=True)

BASE = "http://localhost:5173"
URL = BASE + "/runs/RH-20261217-0020?fixture=1"
ENTRY_URL = BASE + "/"
VIEWPORTS = [("1440", 1440, 900), ("768", 768, 1024), ("390", 390, 844)]

NAV_SEL = ".toc, .subnav"
LINK_SEL = ".toc__link, .subnav__link"
ACTIVE_SEL = ".toc__link.is-active, .subnav__link.is-active"

console_errors = []
page_errors = []
checks = {}
details = {}


def shot(page, name):
    try:
        page.screenshot(path=str(SHOTS / name))
    except Exception as e:  # 截图失败不吞掉后续断言
        console_errors.append(f"[screenshot:{name}] {e}")


def pin_nav(page):
    """滚到导航刚好吸顶在 app-header(56) 下方。"""
    page.evaluate(
        """() => {
          const n = document.querySelector('.toc') || document.querySelector('.subnav');
          const y = n.getBoundingClientRect().top + window.scrollY - 56;
          window.scrollTo(0, y);
        }"""
    )
    page.wait_for_timeout(450)


def section_top(page, sid):
    return page.evaluate(
        "(id) => { const el = document.getElementById(id);"
        " return el ? el.getBoundingClientRect().top : null; }",
        sid,
    )


def active_href(page):
    return page.evaluate(
        "() => { const a = document.querySelector('.toc__link.is-active,.subnav__link.is-active');"
        " return a ? a.getAttribute('href') : null; }"
    )


def h_scroll_metrics(page):
    return page.evaluate(
        "() => ({ sw: document.documentElement.scrollWidth,"
        " cw: document.documentElement.clientWidth, bsw: document.body.scrollWidth })"
    )


def attach(page, tag):
    page.on(
        "console",
        lambda m: console_errors.append(f"[{tag}] console.{m.type}: {m.text}")
        if m.type == "error"
        else None,
    )
    page.on("pageerror", lambda e: page_errors.append(f"[{tag}] pageerror: {e}"))


with sync_playwright() as pw:
    browser = pw.chromium.launch(headless=True)
    pages = {}

    # ---------- 三视口截图 + 横滚检查 ----------
    for name, w, h in VIEWPORTS:
        ctx = browser.new_context(viewport={"width": w, "height": h}, locale="zh-CN")
        page = ctx.new_page()
        attach(page, f"report-{name}")
        page.goto(URL, wait_until="load")
        page.wait_for_selector(NAV_SEL, timeout=15000)
        page.wait_for_timeout(900)  # 字体/reveal/布局稳定

        if name == "1440":
            page.evaluate("window.scrollTo(0, 0)")
            page.wait_for_timeout(400)
            shot(page, "report-1440-top.png")

        pin_nav(page)
        shot(page, f"report-{name}-nav.png")

        m_top = h_scroll_metrics(page)
        # 滚到页底再测一次（reveal 终态/长证物块）
        page.evaluate("window.scrollTo(0, document.body.scrollHeight)")
        page.wait_for_timeout(500)
        m_bottom = h_scroll_metrics(page)
        details[f"hscroll-{name}-top"] = m_top
        details[f"hscroll-{name}-bottom"] = m_bottom
        checks[f"no-h-scroll-{name}"] = (
            m_top["sw"] <= m_top["cw"] + 1 and m_bottom["sw"] <= m_bottom["cw"] + 1
        )

        if MODE == "after":
            pages[name] = page
        else:
            if name == "1440":
                # 改前：导出旧导航计算样式，证明 tab 视觉特征（整块 padding/底边激活条）
                styles = page.evaluate(
                    """() => {
                      const pick = (sel, ps) => {
                        const el = document.querySelector(sel);
                        if (!el) return null;
                        const cs = getComputedStyle(el);
                        const o = {};
                        ps.forEach((p) => (o[p] = cs.getPropertyValue(p)));
                        return o;
                      };
                      return {
                        nav: pick('.subnav', ['position','top','height','background-color','border-bottom-width']),
                        inner: pick('.subnav__inner', ['display','gap','overflow-x']),
                        link: pick('.subnav__link', ['padding','font-size','font-weight','color','border-bottom-width','background-color']),
                        active: pick('.subnav__link.is-active', ['color','border-bottom-color','border-bottom-width','font-weight']),
                        index: pick('.subnav__index', ['font-size','color','letter-spacing','margin-right']),
                      };
                    }"""
                )
                (OUT / "nav-styles.json").write_text(
                    json.dumps(styles, ensure_ascii=False, indent=2), encoding="utf-8"
                )
            ctx.close()

    # ---------- 入口页页头对照（两模式都截图） ----------
    ctx_e = browser.new_context(viewport={"width": 1440, "height": 900}, locale="zh-CN")
    pe = ctx_e.new_page()
    attach(pe, "entry-1440")
    pe.goto(ENTRY_URL, wait_until="load")
    pe.wait_for_selector(".entry__title", timeout=15000)
    pe.wait_for_timeout(700)
    shot(pe, "entry-1440-top.png")

    if MODE == "after":
        # ============ 全量功能断言（after） ============
        page = pages["1440"]
        page.evaluate("window.scrollTo(0, 0)")
        page.wait_for_timeout(300)

        # 1) 语义结构：nav 唯一 + aria-label + 有序列表目录
        structure = page.evaluate(
            """() => ({
              navCount: document.querySelectorAll('nav[aria-label="报告目录"]').length
                        + document.querySelectorAll('nav[aria-label="报告小节导航"]').length,
              tocNav: !!document.querySelector('nav.toc'),
              listTag: (document.querySelector('.toc__list') || {}).tagName || null,
              linkCount: document.querySelectorAll('.toc__link').length,
              ariaCurrent: document.querySelectorAll('.toc__link[aria-current]').length,
            })"""
        )
        details["structure"] = structure
        checks["nav-exists"] = structure["navCount"] == 1
        checks["nav-is-ordered-toc"] = structure["tocNav"] and structure["listTag"] == "OL"
        checks["five-items"] = structure["linkCount"] == 5
        checks["exactly-one-current"] = structure["ariaCurrent"] == 1

        hrefs = page.eval_on_selector_all(
            LINK_SEL, "els => els.map((a) => a.getAttribute('href'))"
        )
        details["hrefs"] = hrefs

        # 2) 点击每一节：平滑滚动落位正确 + scrollspy 跟随
        click_results = {}
        for href in hrefs:
            page.click(f'a[href="{href}"]')
            page.wait_for_timeout(1000)  # 平滑滚动 + rAF spy
            sid = href.lstrip("#")
            top = section_top(page, sid)
            active = active_href(page)
            click_results[href] = {"sectionTop": top, "active": active}
            checks[f"click-land-{sid}"] = top is not None and 55 <= top <= 185
            checks[f"click-spy-{sid}"] = active == href
        details["click-results"] = click_results
        shot(page, "after-click-last.png")

        # 3) 手动滚动联动（绕过点击，逐节把节头滚到判定线附近）
        spy_results = {}
        for href in hrefs:
            sid = href.lstrip("#")
            page.evaluate(
                """([id]) => {
                  const el = document.getElementById(id);
                  const y = el.getBoundingClientRect().top + window.scrollY - 112;
                  window.scrollTo(0, y);
                }""",
                [sid],
            )
            page.wait_for_timeout(350)
            spy_results[href] = active_href(page)
            checks[f"scrollspy-{sid}"] = active_href(page) == href
        details["scrollspy-results"] = spy_results
        pin_nav(page)
        shot(page, "report-1440-nav-active.png")

        # 4) 键盘可达：Tab 到导航链接，焦点环可见，Enter 可落位
        page.evaluate("window.scrollTo(0, 0)")
        page.wait_for_timeout(300)
        page.evaluate("document.activeElement && document.activeElement.blur()")
        reached = None
        tab_path = []
        for _ in range(30):
            page.keyboard.press("Tab")
            page.wait_for_timeout(60)
            info = page.evaluate(
                "() => { const a = document.activeElement;"
                " return a ? { tag: a.tagName, cls: a.className || '', href: a.getAttribute('href') } : null; }"
            )
            tab_path.append(info)
            if info and info["tag"] == "A" and ("toc__link" in info["cls"] or "subnav__link" in info["cls"]):
                reached = info
                break
        details["keyboard"] = {"reached": reached, "tabStops": len(tab_path)}
        checks["keyboard-reaches-nav"] = reached is not None
        focus_style = page.evaluate(
            "() => { const cs = getComputedStyle(document.activeElement);"
            " return { width: cs.outlineWidth, style: cs.outlineStyle, color: cs.outlineColor }; }"
        )
        details["focus-style"] = focus_style
        checks["focus-ring-visible"] = focus_style["width"] not in ("0px", "medium") or (
            focus_style["style"] not in ("none",) and focus_style["width"] != "0px"
        )
        shot(page, "a11y-nav-focus.png")
        if reached:
            target_href = reached["href"]
            page.keyboard.press("Enter")
            page.wait_for_timeout(900)
            sid = target_href.lstrip("#")
            top = section_top(page, sid)
            checks["keyboard-enter-lands"] = top is not None and 55 <= top <= 185
            details["keyboard-enter-top"] = top

        # 5) prefers-reduced-motion：scroll-behavior 直接 auto，点击瞬时落位
        ctx_rm = browser.new_context(
            viewport={"width": 1440, "height": 900},
            locale="zh-CN",
            reduced_motion="reduce",
        )
        pr = ctx_rm.new_page()
        attach(pr, "reduced-motion")
        pr.goto(URL, wait_until="load")
        pr.wait_for_selector(NAV_SEL, timeout=15000)
        pr.wait_for_timeout(600)
        behavior = pr.evaluate("getComputedStyle(document.documentElement).scrollBehavior")
        pr.click('a[href="#sec-statements"]')
        pr.wait_for_timeout(350)
        rm_top = section_top(pr, "sec-statements")
        details["reduced-motion"] = {"scrollBehavior": behavior, "sectionTop": rm_top}
        checks["reduced-motion-behavior-auto"] = behavior == "auto"
        checks["reduced-motion-instant-land"] = rm_top is not None and 55 <= rm_top <= 185
        pr.screenshot(path=str(SHOTS / "reduced-motion-land.png"))
        ctx_rm.close()

        # 6) 入口页 vs 报告页页头一致性（同一个 AppHeader 组件）
        header_report = page.evaluate(
            """() => {
              const h = document.querySelector('.app-header');
              const b = document.querySelector('.app-header .brand');
              const cs = getComputedStyle(h);
              return { count: document.querySelectorAll('.app-header').length,
                       height: h.getBoundingClientRect().height,
                       bg: cs.backgroundColor, border: cs.borderBottom,
                       brandHref: b ? b.getAttribute('href') : null };
            }"""
        )
        pe.goto(ENTRY_URL, wait_until="load")
        pe.wait_for_selector(".app-header", timeout=15000)
        pe.wait_for_timeout(400)
        header_entry = pe.evaluate(
            """() => {
              const h = document.querySelector('.app-header');
              const b = document.querySelector('.app-header .brand');
              const cs = getComputedStyle(h);
              return { count: document.querySelectorAll('.app-header').length,
                       height: h.getBoundingClientRect().height,
                       bg: cs.backgroundColor, border: cs.borderBottom,
                       brandHref: b ? b.getAttribute('href') : null };
            }"""
        )
        details["header-report"] = header_report
        details["header-entry"] = header_entry
        checks["header-same-component"] = (
            header_report["count"] == 1
            and header_entry["count"] == 1
            and header_report["brandHref"] == header_entry["brandHref"] == "/"
            and abs(header_report["height"] - header_entry["height"]) <= 1
            and header_report["bg"] == header_entry["bg"]
        )

        # 7) console 零错误
        (OUT / "console.json").write_text(
            json.dumps({"consoleErrors": console_errors, "pageErrors": page_errors},
                       ensure_ascii=False, indent=2),
            encoding="utf-8",
        )
        checks["console-zero-errors"] = len(console_errors) == 0 and len(page_errors) == 0

        passed = sum(1 for v in checks.values() if v)
        summary = {
            "mode": MODE,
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
        print(f"[after] {passed}/{len(checks)} checks passed")
        for k, v in checks.items():
            if not v:
                print(f"  FAIL: {k}")
        if console_errors or page_errors:
            print("CONSOLE:", console_errors, page_errors)

        # ---------- 改前/改后对照图 ----------
        try:
            from PIL import Image, ImageDraw

            pairs = [
                ("report-1440-nav.png", "compare-1440-nav.png"),
                ("report-768-nav.png", "compare-768-nav.png"),
                ("report-390-nav.png", "compare-390-nav.png"),
                ("entry-1440-top.png", "compare-entry-1440.png"),
            ]
            before_dir = HERE / "before" / "screenshots"
            for src_name, out_name in pairs:
                bp = before_dir / src_name
                ap = SHOTS / src_name
                if not (bp.exists() and ap.exists()):
                    continue
                bim = Image.open(bp).convert("RGB")
                aim = Image.open(ap).convert("RGB")
                w = max(bim.width, aim.width)
                label_h = 34
                canvas = Image.new("RGB", (w, bim.height + aim.height + label_h * 2 + 8), "white")
                draw = ImageDraw.Draw(canvas)
                draw.text((12, 10), "BEFORE (tab 条)", fill=(120, 60, 30))
                canvas.paste(bim, (0, label_h))
                y2 = label_h + bim.height + 8
                draw.text((12, y2 + 10), "AFTER (目录索引)", fill=(40, 90, 50))
                canvas.paste(aim, (0, y2 + label_h))
                canvas.save(HERE / out_name)
                print("compare ->", out_name)
        except Exception as e:
            print("compare image skipped:", e)

    browser.close()

if MODE == "before":
    print("[before] screenshots + nav-styles.json done")
