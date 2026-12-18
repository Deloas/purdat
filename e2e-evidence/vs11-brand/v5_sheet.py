# -*- coding: utf-8 -*-
"""v5 定稿候选 + favicon A/B 核对。"""
import base64
from pathlib import Path
from playwright.sync_api import sync_playwright

HERE = Path(__file__).parent
V = HERE / "variants"
OUT = HERE / "shots"

def uri(name: str) -> str:
    svg = (V / name).read_text(encoding="utf-8")
    return "data:image/svg+xml;base64," + base64.b64encode(svg.encode("utf-8")).decode("ascii")

v5, fa, fb = uri("v5.svg"), uri("fav-a.svg"), uri("fav-b.svg")

def row(uri_: str, sizes, label: str, peep: int = 192):
    cells = "".join(
        f'<div class="cell"><img src="{uri_}" width="{s}" height="{s}" style="width:{s}px;height:{s}px"><span>{s}</span></div>'
        for s in sizes
    )
    peep_cell = f'<div class="cell"><img src="{uri_}" width="16" height="16" style="width:{peep}px;height:{peep}px;image-rendering:pixelated"><span>@16 ×12</span></div>'
    return f'<div class="row"><h3>{label}</h3><div class="cells">{cells}{peep_cell}</div></div>'

# 反白 v5：替换颜色
v5_rev_svg = (V / "v5.svg").read_text(encoding="utf-8").replace("#1d1a14", "#ece4d3")
v5r = "data:image/svg+xml;base64," + base64.b64encode(v5_rev_svg.encode("utf-8")).decode("ascii")

html = f"""<!doctype html><html><head><meta charset="utf-8"><style>
  body {{ margin:0; background:#f6f3ea; padding:28px; font-family:"Microsoft YaHei",sans-serif; }}
  .row {{ margin-bottom:24px; padding:18px 20px; border:1px solid #e1d9c4; border-radius:10px; background:#fbf9f3; }}
  .row.dark {{ background:#201d17; border-color:#38332a; }}
  h3 {{ margin:0 0 14px; font-size:14px; color:#1d1a14; }}
  .dark h3 {{ color:#ece4d3; }}
  .cells {{ display:flex; align-items:flex-end; gap:24px; flex-wrap:wrap; }}
  .cell {{ display:flex; flex-direction:column; align-items:center; gap:8px; }}
  .cell span {{ font-size:11px; color:#6e6858; font-family:Consolas,monospace; }}
  .dark .cell span {{ color:#a79e89; }}
</style></head><body>
{row(v5, (16, 24, 32, 48, 96), "v5 master ink")}
{row(v5r, (16, 24, 32, 48, 96), "v5 reverse")}
{row(fa, (16, 24, 32, 48), "favicon A 极简柱笔")}
{row(fb, (16, 24, 32, 48), "favicon B 微型柱体")}
</body></html>"""

with sync_playwright() as p:
    b = p.chromium.launch()
    pg = b.new_page(viewport={"width": 1200, "height": 900})
    pg.set_content(html)
    pg.wait_for_timeout(300)
    pg.screenshot(path=str(OUT / "03-v5.png"), full_page=True)
    b.close()
print("OK")
