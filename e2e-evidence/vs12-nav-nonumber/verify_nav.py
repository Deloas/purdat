# -*- coding: utf-8 -*-
"""VS-12 导航去编号/方框 + 编号迁移节标题页边：构建产物真实验证。

被测对象：serve_built.py 提供的回灌构建包（http://127.0.0.1:8099），
报告 RH-20261217-0020 离线 fixture（无 repeatMeasurement -> 5 个导航项、
4 个渲染的 .section-num：01/02/03/04）。

断言覆盖：
- 导航 DOM/CSS 中编号与徽章式装饰彻底消失（.toc__index=0、链接仅含 label、
  无边框/底色/阴影/圆角块），当前节仅字重差 + 2px 指示线 + aria-current；
- 编号只出现在 .section-head .eyebrow .section-num（无框 mono），
  >=1200px 绝对定位到标题左页边，<1200px 行内；任何视口不产生横滚/越界；
- 三/四视口（1440/1280/768/390）无横滚，点击落位、scrollspy、键盘可达；
- console error / pageerror 全零；
- 顺带固定入口页 .entry__flow .num 的计算样式（排查用户所见“带框数字”）。

产物：after/checks.json、after/console.json、after/nav-computed.json、
      after/screenshots/*.png
用法：python verify_nav.py
"""
import json
from pathlib import Path

from playwright.sync_api import sync_playwright

HERE = Path(__file__).parent
OUT = HERE / "after"
SHOTS = OUT / "screenshots"
SHOTS.mkdir(parents=True, exist_ok=True)

BASE = "http://127.0.0.1:8099"
URL = BASE + "/runs/RH-20261217-0020?fixture=1"
ENTRY_URL = BASE + "/"
VIEWPORTS = [("1440", 1440, 900), ("1280", 1280, 800), ("768", 768, 1024), ("390", 390, 844)]

console_errors = []
page_errors = []
bad_responses = []
checks = {}
details = {"viewports": {}}


def attach(page, tag):
    page.on(
        "console",
        lambda m: console_errors.append(f"[{tag}] console.{m.type}: {m.text}")
        if m.type == "error"
        else None,
    )
    page.on("pageerror", lambda e: page_errors.append(f"[{tag}] pageerror: {e}"))
    page.on(
        "response",
        lambda r: bad_responses.append({"tag": tag, "status": r.status, "url": r.url})
        if r.status >= 400
        else None,
    )


def hscroll(page):
    return page.evaluate(
        "() => ({sw: document.documentElement.scrollWidth,"
        " cw: document.documentElement.clientWidth,"
        " bsw: document.body.scrollWidth})"
    )


def pin_nav(page):
    page.evaluate(
        """() => {
          const n = document.querySelector('nav.toc');
          const y = n.getBoundingClientRect().top + window.scrollY - 56;
          window.scrollTo(0, y);
        }"""
    )
    page.wait_for_timeout(450)


def park_first_head(page, offset=118):
    """把第一个 .section-head（批次结论 eyebrow+标题）停在吸顶头下方，
    以便同屏看到页边/行内编号。"""
    page.evaluate(
        """(off) => {
          const el = document.querySelector('.section-head');
          const y = el.getBoundingClientRect().top + window.scrollY - off;
          window.scrollTo(0, y);
        }""",
        offset,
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
        "() => { const a = document.querySelector('.toc__link.is-active');"
        " return a ? a.getAttribute('href') : null; }"
    )


with sync_playwright() as pw:
    browser = pw.chromium.launch(headless=True)

    # ---------- 1) 四视口：横滚 / 编号越界 / 截图 ----------
    page1440 = None
    for name, w, h in VIEWPORTS:
        ctx = browser.new_context(viewport={"width": w, "height": h}, locale="zh-CN")
        page = ctx.new_page()
        attach(page, f"report-{name}")
        page.goto(URL, wait_until="load")
        page.wait_for_selector("nav.toc", timeout=15000)
        page.wait_for_timeout(900)

        vp = {"resources": page.evaluate(
            "() => ({css: [...document.querySelectorAll('link[rel=stylesheet]')].map(l=>l.href),"
            " js: [...document.querySelectorAll('script[src]')].map(s=>s.src)})"
        )}

        m_top = hscroll(page)
        pin_nav(page)
        page.screenshot(path=str(SHOTS / f"report-{name}-nav.png"))
        m_pinned = hscroll(page)

        park_first_head(page)
        page.screenshot(path=str(SHOTS / f"report-{name}-eyebrow-nums.png"))
        nums = page.evaluate(
            """() => [...document.querySelectorAll('.section-num')].map((el) => {
              const r = el.getBoundingClientRect();
              const cs = getComputedStyle(el);
              return {text: el.textContent, left: Math.round(r.left*10)/10,
                      right: Math.round(r.right*10)/10, width: Math.round(r.width*10)/10,
                      position: cs.position, borderWidth: cs.borderLeftWidth,
                      background: cs.backgroundColor};
            })"""
        )
        vp["sectionNums"] = nums
        vp["numOverflow"] = [
            n for n in nums if n["left"] < -0.5 or n["right"] > w + 0.5
        ]

        page.evaluate("window.scrollTo(0, document.body.scrollHeight)")
        page.wait_for_timeout(500)
        m_bottom = hscroll(page)

        vp["hscroll"] = {"top": m_top, "pinned": m_pinned, "bottom": m_bottom}
        details["viewports"][name] = vp

        checks[f"no-hscroll-{name}-top"] = m_top["sw"] <= m_top["cw"] + 1
        checks[f"no-hscroll-{name}-pinned"] = m_pinned["sw"] <= m_pinned["cw"] + 1
        checks[f"no-hscroll-{name}-bottom"] = m_bottom["sw"] <= m_bottom["cw"] + 1
        checks[f"section-num-no-overflow-{name}"] = len(vp["numOverflow"]) == 0

        if name == "1440":
            page1440 = page
            ctx1440 = ctx
        else:
            ctx.close()

    # ---------- 2) 导航结构与“无徽章”计算样式（1440） ----------
    page = page1440
    page.evaluate("window.scrollTo(0, 0)")
    page.wait_for_timeout(300)

    structure = page.evaluate(
        """() => ({
          navCount: document.querySelectorAll('nav.toc[aria-label="报告目录"]').length,
          listTag: (document.querySelector('.toc__list') || {}).tagName || null,
          linkCount: document.querySelectorAll('.toc__link').length,
          indexCount: document.querySelectorAll('.toc__index').length,
          ariaCurrentCount: document.querySelectorAll('.toc__link[aria-current]').length,
          linkInner: [...document.querySelectorAll('.toc__link')].map((a) => ({
            href: a.getAttribute('href'),
            childTags: [...a.children].map((c) => c.tagName + '.' + c.className),
            text: a.textContent.trim(),
          })),
        })"""
    )
    details["structure"] = structure
    checks["nav-exists"] = structure["navCount"] == 1
    checks["nav-ordered-list"] = structure["listTag"] == "OL"
    checks["nav-five-items"] = structure["linkCount"] == 5
    checks["nav-zero-index-nodes"] = structure["indexCount"] == 0
    checks["nav-links-label-only"] = all(
        item["childTags"] == ["SPAN.toc__label"] for item in structure["linkInner"]
    )
    checks["exactly-one-aria-current"] = structure["ariaCurrentCount"] == 1

    # 链接与文字的盒子模型：无描边/底色/阴影（徽章感的客观判定）
    badge_styles = page.evaluate(
        """() => {
          const dump = (el) => {
            const cs = getComputedStyle(el);
            return {borderTop: cs.borderTopWidth, borderBottom: cs.borderBottomWidth,
              borderLeft: cs.borderLeftWidth, borderRight: cs.borderRightWidth,
              background: cs.backgroundColor, boxShadow: cs.boxShadow,
              borderRadius: cs.borderTopLeftRadius, padding: cs.padding};
          };
          const link = document.querySelector('.toc__link');
          const label = document.querySelector('.toc__label');
          const active = document.querySelector('.toc__link.is-active');
          const after = active ? getComputedStyle(active, '::after') : null;
          const inactive = document.querySelector('.toc__link:not(.is-active)');
          const afterInactive = inactive ? getComputedStyle(inactive, '::after') : null;
          return {link: dump(link), label: dump(label),
                  activeWeight: active ? getComputedStyle(active).fontWeight : null,
                  activeAfterTransform: after ? after.transform : null,
                  activeAfterHeight: after ? after.height : null,
                  inactiveAfterTransform: afterInactive ? afterInactive.transform : null};
        }"""
    )
    details["badgeStyles"] = badge_styles
    link_box = badge_styles["link"]
    label_box = badge_styles["label"]
    checks["nav-link-borderless"] = all(
        link_box[k] == "0px" for k in ("borderTop", "borderBottom", "borderLeft", "borderRight")
    )
    checks["nav-link-background-transparent"] = link_box["background"] in (
        "rgba(0, 0, 0, 0)", "transparent"
    )
    checks["nav-link-no-shadow"] = link_box["boxShadow"] == "none"
    checks["nav-label-borderless"] = all(
        label_box[k] == "0px" for k in ("borderTop", "borderBottom", "borderLeft", "borderRight")
    )
    checks["active-has-indicator-line"] = (
        badge_styles["activeAfterHeight"] == "2px"
        and badge_styles["activeAfterTransform"].startswith("matrix(1")
    )
    checks["inactive-indicator-collapsed"] = (
        badge_styles["inactiveAfterTransform"] == "matrix(0, 0, 0, 1, 0, 0)"
    )

    # 页边编号本身：4 个、文本 01-04、无框无底色；1440 下绝对定位进左页边
    nums1440 = details["viewports"]["1440"]["sectionNums"]
    checks["section-num-count-4"] = len(nums1440) == 4
    checks["section-num-texts"] = [n["text"] for n in nums1440] == ["01", "02", "03", "04"]
    checks["section-num-borderless"] = all(
        n["borderWidth"] == "0px" and n["background"] == "rgba(0, 0, 0, 0)" for n in nums1440
    )
    checks["section-num-absolute-on-wide"] = all(n["position"] == "absolute" for n in nums1440)
    nums390 = details["viewports"]["390"]["sectionNums"]
    checks["section-num-inline-on-narrow"] = all(n["position"] == "static" for n in nums390)

    # ---------- 3) 点击落位 + scrollspy（5 节全量） ----------
    hrefs = [item["href"] for item in structure["linkInner"]]
    click_results = {}
    for href in hrefs:
        page.click(f'a[href="{href}"]')
        page.wait_for_timeout(1000)
        sid = href.lstrip("#")
        top = section_top(page, sid)
        active = active_href(page)
        click_results[href] = {"sectionTop": top, "active": active}
        checks[f"click-land-{sid}"] = top is not None and 55 <= top <= 185
        checks[f"click-spy-{sid}"] = active == href
    details["clickResults"] = click_results
    page.screenshot(path=str(SHOTS / "after-click-last.png"))

    # 手动滚动联动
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
    details["scrollspyResults"] = spy_results

    # ---------- 4) 键盘可达：Tab 到导航 + 焦点环 + Enter 落位 ----------
    page.evaluate("window.scrollTo(0, 0)")
    page.wait_for_timeout(300)
    page.evaluate("document.activeElement && document.activeElement.blur()")
    reached = None
    tab_stops = 0
    for _ in range(30):
        page.keyboard.press("Tab")
        page.wait_for_timeout(60)
        tab_stops += 1
        info = page.evaluate(
            "() => { const a = document.activeElement;"
            " return a ? {tag: a.tagName, cls: a.className || '', href: a.getAttribute('href')} : null; }"
        )
        if info and info["tag"] == "A" and "toc__link" in info["cls"]:
            reached = info
            break
    details["keyboard"] = {"reached": reached, "tabStops": tab_stops}
    checks["keyboard-reaches-nav"] = reached is not None
    focus_style = page.evaluate(
        "() => { const cs = getComputedStyle(document.activeElement);"
        " return {width: cs.outlineWidth, style: cs.outlineStyle, color: cs.outlineColor}; }"
    )
    details["focusStyle"] = focus_style
    checks["focus-ring-visible"] = focus_style["style"] != "none" and focus_style["width"] != "0px"
    # 定格：焦点仍在该 toc 链接上（程序化滚动不夺焦）。先瞬时回顶解除 sticky 钉住态，
    # 再把第一节滚到判定线下方，此时 toc 必然吸顶且完整入镜，焦点环可见。
    # 注意不能在 nav 已钉住时用 rect.top+scrollY 反推文档坐标（会双重计数留在页底）。
    page.evaluate(
        """() => {
          document.documentElement.style.scrollBehavior = 'auto';
          window.scrollTo(0, 0);
          const el = document.getElementById('sec-conclusion');
          const y = el.getBoundingClientRect().top + window.scrollY - 112;
          window.scrollTo(0, y);
        }"""
    )
    page.wait_for_timeout(300)
    page.screenshot(path=str(SHOTS / "a11y-nav-focus.png"))
    if reached:
        target_href = reached["href"]
        page.keyboard.press("Enter")
        page.wait_for_timeout(900)
        sid = target_href.lstrip("#")
        top = section_top(page, sid)
        checks["keyboard-enter-lands"] = top is not None and 55 <= top <= 185
        details["keyboardEnterTop"] = top

    ctx1440.close()

    # ---------- 5) 入口页：截图 + .entry__flow .num 计算样式（排查“方框数字”来源） ----------
    for name, w, h in [("1440", 1440, 900), ("390", 390, 844)]:
        ctx_e = browser.new_context(viewport={"width": w, "height": h}, locale="zh-CN")
        pe = ctx_e.new_page()
        attach(pe, f"entry-{name}")
        pe.goto(ENTRY_URL, wait_until="load")
        pe.wait_for_selector(".entry__title", timeout=15000)
        pe.wait_for_timeout(700)
        flow_nums = pe.evaluate(
            """() => [...document.querySelectorAll('.entry__flow .num')].map((el) => {
              const cs = getComputedStyle(el);
              return {text: el.textContent, borderTop: cs.borderTopWidth,
                borderLeft: cs.borderLeftWidth, background: cs.backgroundColor,
                borderRadius: cs.borderTopLeftRadius, fontFamily: cs.fontFamily,
                fontSize: cs.fontSize};
            })"""
        )
        details.setdefault("entryFlowNums", {})[name] = flow_nums
        pe.screenshot(path=str(SHOTS / f"entry-{name}.png"), full_page=False)
        checks[f"entry-flow-three-nums-{name}"] = len(flow_nums) == 3
        checks[f"entry-flow-nums-borderless-{name}"] = all(
            n["borderTop"] == "0px" and n["borderLeft"] == "0px"
            and n["background"] in ("rgba(0, 0, 0, 0)", "transparent")
            for n in flow_nums
        )
        ctx_e.close()

    # ---------- 6) console / pageerror 判定 ----------
    # 报告页（本次改动面）必须严格零错误。入口页在无 API 的纯静态服务器下会请求
    # /api/target、/api/runs/recent（GET 404）与解析预览（POST 501），属于测试
    # 夹具缺后端的环境性噪音：要求全部失败请求都落在 /api/，且无任何 JS pageerror。
    all_problems = console_errors + page_errors
    report_problems = [e for e in all_problems if e.startswith("[report-")]
    entry_problems = [e for e in all_problems if e.startswith("[entry-")]
    api_failures = [r for r in bad_responses if "/api/" in r["url"]]
    non_api_failures = [r for r in bad_responses if "/api/" not in r["url"]]
    details["badResponses"] = bad_responses

    checks["report-console-zero-errors"] = len(report_problems) == 0
    checks["entry-no-javascript-pageerror"] = len(page_errors) == 0
    checks["entry-failures-only-missing-api-on-static-harness"] = (
        len(entry_problems) > 0
        and len(non_api_failures) == 0
        and len(api_failures) >= 3
    )

    (OUT / "console.json").write_text(
        json.dumps(
            {
                "reportProblems": report_problems,
                "entryProblems": entry_problems,
                "consoleErrors": console_errors,
                "pageErrors": page_errors,
                "badResponses": bad_responses,
                "note": "entry 页 /api/* 404/501 来自无后端的 serve_built.py 静态夹具，"
                        "真实后端 :18080 的复核见 backend-console.json",
            },
            ensure_ascii=False,
            indent=2,
        ),
        encoding="utf-8",
    )

    passed = sum(1 for v in checks.values() if v)
    summary = {
        "passed": passed,
        "total": len(checks),
        "checks": checks,
        "details": details,
        "consoleErrors": console_errors,
        "pageErrors": page_errors,
        "badResponses": bad_responses,
    }
    (OUT / "checks.json").write_text(
        json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8"
    )
    (OUT / "nav-computed.json").write_text(
        json.dumps({"badgeStyles": badge_styles, "structure": structure},
                   ensure_ascii=False, indent=2),
        encoding="utf-8",
    )
    print(f"[vs12] {passed}/{len(checks)} checks passed")
    for k, v in checks.items():
        if not v:
            print(f"  FAIL: {k}")
    if console_errors or page_errors:
        print("CONSOLE:", console_errors, page_errors)
    browser.close()
