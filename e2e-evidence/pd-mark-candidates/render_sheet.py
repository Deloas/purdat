# -*- coding: utf-8 -*-
"""VS-12 P+D 候选标：渲染 pd-candidates.html 对比大图，并导出候选独立 SVG。

产物：
  pd-candidates-sheet@2x.png   整页对比大图（DPR 2，评审用）
  pd-matrix-light-1x.png       浅色矩阵 DPR 1 元素截图（核对 16px 真实像素）
  pd-matrix-dark-1x.png        深底反白矩阵 DPR 1
  svg/pd-1..4-ink.svg          候选独立矢量（墨色 currentColor 包装为显式色）
  svg/pd-1..4-reverse.svg      反白版
  svg/current-mark.svg         现行卡尺标副本（仅同框来源留档，不改 public/brand）
"""
from pathlib import Path

from playwright.sync_api import sync_playwright

HERE = Path(__file__).parent
HTML = HERE / "pd-candidates.html"
SVG_DIR = HERE / "svg"
SVG_DIR.mkdir(exist_ok=True)

INK = "#1d1a14"
REVERSE = "#ece4d3"

with sync_playwright() as pw:
    browser = pw.chromium.launch(headless=True)

    # 1) 整页 @2x
    ctx = browser.new_context(
        viewport={"width": 1256, "height": 1000},
        device_scale_factor=2,
        locale="zh-CN",
    )
    page = ctx.new_page()
    page.goto(HTML.as_uri(), wait_until="load")
    page.evaluate("() => document.fonts.ready")
    page.wait_for_timeout(400)
    page.screenshot(path=str(HERE / "pd-candidates-sheet@2x.png"), full_page=True)
    ctx.close()

    # 2) 矩阵 @1x（真实 CSS px，核对 16px 糊化）
    ctx1 = browser.new_context(
        viewport={"width": 1256, "height": 900},
        device_scale_factor=1,
        locale="zh-CN",
    )
    p1 = ctx1.new_page()
    p1.goto(HTML.as_uri(), wait_until="load")
    p1.evaluate("() => document.fonts.ready")
    p1.wait_for_timeout(300)
    p1.locator("#matrix-light").screenshot(path=str(HERE / "pd-matrix-light-1x.png"))
    p1.locator("#matrix-dark").screenshot(path=str(HERE / "pd-matrix-dark-1x.png"))

    # 3) 导出独立 SVG（g 外层包装成完整 svg，色值显式化，脱离本页也能看）
    ids = p1.evaluate(
        "() => Array.from(document.querySelectorAll('#defs svg defs g, svg defs g'))"
        ".map(g => g.id).filter(Boolean)"
    )
    for gid in ids:
        inner = p1.evaluate(
            "(id) => { const g = document.getElementById(id);"
            " return { attrs: g.getAttributeNames().reduce((a,n)=> (a[n]=g.getAttribute(n),a), {}),"
            " inner: g.innerHTML }; }",
            gid,
        )
        attrs = " ".join(f'{k}="{v}"' for k, v in inner["attrs"].items())
        for flavor, color in (("ink", INK), ("reverse", REVERSE)):
            svg = (
                '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32" '
                f'color="{color}" role="img" aria-label="{gid} {flavor}">\n'
                f"  <g {attrs}>\n{inner['inner']}\n  </g>\n</svg>\n"
            )
            (SVG_DIR / f"{gid}-{flavor}.svg").write_text(svg, encoding="utf-8")
    ctx1.close()
    browser.close()

print("OK ->", HERE)
