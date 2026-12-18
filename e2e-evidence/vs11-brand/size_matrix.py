# -*- coding: utf-8 -*-
"""VS-11 验收补充：16/24/32/48 四档尺寸映射矩阵（任务点名证据）。

映射契约（与 docs/design-system.md §15.2 一致）：
  16px -> favicon.svg 简化变体 G（以及 favicon-16.png 真实栅格）
  24px -> 主标 M（BrandMark 同源 purdat-mark-current.svg）
  32px -> 全细节精缩 C / favicon-32.png
  48px -> 全细节精缩 C / favicon-48.png
另出深色底反白行与 PNG 最近邻放大像素行。
"""
import base64
from pathlib import Path

from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parents[2]
PUB = ROOT / "frontend" / "public"
OUT = Path(__file__).parent / "shots" / "15-size-matrix-16-24-32-48.png"


def data_uri(path: Path, mime: str) -> str:
    b64 = base64.b64encode(path.read_bytes()).decode("ascii")
    return f"data:{mime};base64,{b64}"


assets = {
    "g16_svg": data_uri(PUB / "favicon.svg", "image/svg+xml"),
    "m_svg": data_uri(PUB / "brand" / "purdat-mark-current.svg", "image/svg+xml"),
    "c_svg": data_uri(PUB / "brand" / "purdat-favicon-full.svg", "image/svg+xml"),
    "m_rev": data_uri(PUB / "brand" / "purdat-mark-reverse.svg", "image/svg+xml"),
    "png16": data_uri(PUB / "favicon-16.png", "image/png"),
    "png32": data_uri(PUB / "favicon-32.png", "image/png"),
    "png48": data_uri(PUB / "favicon-48.png", "image/png"),
}

html = f"""<!doctype html><html><head><meta charset="utf-8"><style>
* {{ box-sizing: border-box; }}
body {{ margin:0; background:#e7dfca; font-family:'IBM Plex Sans','Microsoft YaHei',sans-serif; color:#1d1a14; }}
.sheet {{ width:1060px; margin:26px auto; display:flex; flex-direction:column; gap:18px; }}
.card {{ background:#f6f3ea; border:1px solid #c7bda2; border-radius:10px; padding:22px 26px; }}
.card.dark {{ background:#201d17; border-color:#38332a; color:#ece4d3; }}
h2 {{ font-size:13px; letter-spacing:.14em; margin:0 0 18px; font-weight:600; }}
.row {{ display:flex; align-items:flex-end; gap:34px; }}
.cell {{ display:flex; flex-direction:column; align-items:center; gap:10px; width:120px; }}
.cell .box {{ height:56px; display:flex; align-items:center; justify-content:center; }}
.cell .lab {{ font-size:11px; color:#6e6858; text-align:center; line-height:1.5; }}
.dark .cell .lab {{ color:#a79e89; }}
.zoom {{ image-rendering: pixelated; }}
.zoom-cell {{ display:flex; flex-direction:column; align-items:center; gap:8px; }}
.zoom-cell .lab {{ font-size:11px; color:#6e6858; }}
</style></head><body><div class="sheet">
  <div class="card">
    <h2>尺寸 → 资产映射：16 G 简化 / 24 主标 M / 32·48 精缩 C（SVG 矢量实渲染）</h2>
    <div class="row">
      <div class="cell"><div class="box"><img src="{assets['g16_svg']}" width="16" height="16"></div><div class="lab">16px<br>变体 G</div></div>
      <div class="cell"><div class="box"><img src="{assets['m_svg']}" width="24" height="24"></div><div class="lab">24px<br>主标 M</div></div>
      <div class="cell"><div class="box"><img src="{assets['c_svg']}" width="32" height="32"></div><div class="lab">32px<br>精缩 C</div></div>
      <div class="cell"><div class="box"><img src="{assets['c_svg']}" width="48" height="48"></div><div class="lab">48px<br>精缩 C</div></div>
    </div>
  </div>
  <div class="card">
    <h2>出货 PNG 真实像素：favicon-16 / 32 / 48（原始尺寸）</h2>
    <div class="row">
      <div class="cell"><div class="box"><img src="{assets['png16']}" width="16" height="16"></div><div class="lab">favicon-16.png<br>419 B</div></div>
      <div class="cell"><div class="box"><img src="{assets['png32']}" width="32" height="32"></div><div class="lab">favicon-32.png<br>865 B</div></div>
      <div class="cell"><div class="box"><img src="{assets['png48']}" width="48" height="48"></div><div class="lab">favicon-48.png<br>1327 B</div></div>
    </div>
  </div>
  <div class="card">
    <h2>PNG 最近邻放大（检查像素网格，非平滑放大）</h2>
    <div class="row">
      <div class="zoom-cell"><img class="zoom" src="{assets['png16']}" width="128" height="128"><div class="lab">16 ×8 nearest</div></div>
      <div class="zoom-cell"><img class="zoom" src="{assets['png32']}" width="128" height="128"><div class="lab">32 ×4 nearest</div></div>
      <div class="zoom-cell"><img class="zoom" src="{assets['png48']}" width="144" height="144"><div class="lab">48 ×3 nearest</div></div>
    </div>
  </div>
  <div class="card dark">
    <h2>深底反白：16 G 自带纸底瓦片 / 24·32·48 主标反白</h2>
    <div class="row">
      <div class="cell"><div class="box"><img src="{assets['g16_svg']}" width="16" height="16"></div><div class="lab">16 on paper tile</div></div>
      <div class="cell"><div class="box"><img src="{assets['m_rev']}" width="24" height="24"></div><div class="lab">24 reverse</div></div>
      <div class="cell"><div class="box"><img src="{assets['m_rev']}" width="32" height="32"></div><div class="lab">32 reverse</div></div>
      <div class="cell"><div class="box"><img src="{assets['m_rev']}" width="48" height="48"></div><div class="lab">48 reverse</div></div>
    </div>
  </div>
</div></body></html>"""

with sync_playwright() as pw:
    b = pw.chromium.launch(headless=True)
    page = b.new_page(viewport={"width": 1120, "height": 900}, device_scale_factor=2)
    page.set_content(html, wait_until="load")
    page.wait_for_timeout(300)
    page.screenshot(path=str(OUT), full_page=True)
    b.close()
print("written:", OUT)
