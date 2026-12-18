# -*- coding: utf-8 -*-
"""VS-11 品牌资产：渲染 logo 接触印样（16/24/32/48/96，纸底+深底）供人工核对几何。"""
import base64
from pathlib import Path
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parents[2]
PUB = ROOT / "frontend" / "public"
OUT = Path(__file__).parent / "shots"
OUT.mkdir(parents=True, exist_ok=True)

MARK = (PUB / "brand" / "purdat-mark-ink.svg").read_text(encoding="utf-8")
MARK_REV = (PUB / "brand" / "purdat-mark-reverse.svg").read_text(encoding="utf-8")
FAV = (PUB / "favicon.svg").read_text(encoding="utf-8")

# 去掉 XML 声明/注释以外，直接内联即可；给内联 svg 明确尺寸由 CSS 控制
def sized(svg: str, px: int) -> str:
    return svg.replace("<svg ", f'<svg style="width:{px}px;height:{px}px;display:block" ', 1)

cells_master = "".join(
    f'<div class="cell">{sized(MARK, s)}<span>{s}</span></div>' for s in (16, 24, 32, 48, 96)
)
cells_rev = "".join(
    f'<div class="cell">{sized(MARK_REV, s)}<span>{s}</span></div>' for s in (16, 24, 32, 48, 96)
)
cells_fav = "".join(
    f'<div class="cell">{sized(FAV, s)}<span>{s}</span></div>' for s in (16, 24, 32, 48)
)

html = f"""<!doctype html><html><head><meta charset="utf-8"><style>
  * {{ box-sizing:border-box; }}
  body {{ margin:0; background:#e7dfca; font-family:"Microsoft YaHei",sans-serif; padding:28px; }}
  .sheet {{ display:grid; grid-template-columns:1fr 1fr; gap:20px; }}
  .panel {{ border-radius:10px; padding:22px 24px; }}
  .paper {{ background:#f6f3ea; border:1px solid #c7bda2; }}
  .dark {{ background:#201d17; border:1px solid #38332a; }}
  h3 {{ margin:0 0 16px; font-size:13px; letter-spacing:.12em; color:#6e6858; font-weight:600; }}
  .dark h3 {{ color:#a79e89; }}
  .row {{ display:flex; align-items:flex-end; gap:22px; flex-wrap:wrap; }}
  .cell {{ display:flex; flex-direction:column; align-items:center; gap:8px; }}
  .cell span {{ font-size:11px; color:#6e6858; font-family:Consolas,monospace; }}
  .dark .cell span {{ color:#a79e89; }}
  .tile {{ background:#f6f3ea; border-radius:6px; width:64px; height:64px; display:grid; place-items:center; }}
  .pixel {{ width:256px !important; height:256px !important; image-rendering:pixelated; }}
</style></head><body>
<div class="sheet">
  <div class="panel paper"><h3>MASTER MARK · 纸底 ink · 16/24/32/48/96</h3><div class="row">{cells_master}</div></div>
  <div class="panel dark"><h3>REVERSE · 深底 #201d17 · 16/24/32/48/96</h3><div class="row">{cells_rev}</div></div>
  <div class="panel paper"><h3>FAVICON VARIANT · 16 网格简化（自带纸底）</h3><div class="row">{cells_fav}
    <div class="cell"><div class="tile">{sized(FAV, 32)}</div><span>on tile</span></div>
  </div></div>
  <div class="panel paper"><h3>PIXEL PEEP · 16px 放大 16×（检查像素对齐）</h3>
    <div class="row">
      <div class="cell">{MARK.replace('<svg ', '<svg class="pixel" ', 1)}<span>master 缩放至 16</span></div>
      <div class="cell">{FAV.replace('<svg ', '<svg class="pixel" ', 1)}<span>favicon 原生 16 网格</span></div>
    </div>
  </div>
</div>
</body></html>"""

def data_uri(svg: str) -> str:
    return "data:image/svg+xml;base64," + base64.b64encode(svg.encode("utf-8")).decode("ascii")

pixel_master = f'<img src="{data_uri(MARK)}" width="16" height="16" style="width:256px;height:256px;image-rendering:pixelated" alt="">'
pixel_fav = f'<img src="{data_uri(FAV)}" width="16" height="16" style="width:256px;height:256px;image-rendering:pixelated" alt="">'

html = html.replace(
    '<div class="cell">' + MARK.replace('<svg ', '<svg class="pixel" ', 1) + '<span>master 缩放至 16</span></div>',
    f'<div class="cell">{pixel_master}<span>master @16 位图放大</span></div>',
).replace(
    '<div class="cell">' + FAV.replace('<svg ', '<svg class="pixel" ', 1) + '<span>favicon 原生 16 网格</span></div>',
    f'<div class="cell">{pixel_fav}<span>favicon @16 位图放大</span></div>',
)

out_html = OUT / "contact-sheet.html"
out_html.write_text(html, encoding="utf-8")

with sync_playwright() as p:
    browser = p.chromium.launch()
    page = browser.new_page(viewport={"width": 1280, "height": 900}, device_scale_factor=1)
    page.goto(out_html.as_uri())
    page.wait_for_timeout(300)
    page.screenshot(path=str(OUT / "01-mark-contact-sheet.png"), full_page=True)
    browser.close()
print("OK")
