# -*- coding: utf-8 -*-
"""候选 logo 方向对比：v1 现版 / v2 非对称卡尺 / v3 对称脚尖 / v4 斜置。"""
import base64
from pathlib import Path
from playwright.sync_api import sync_playwright

HERE = Path(__file__).parent
PUB = HERE.parents[1] / "frontend" / "public"
OUT = HERE / "shots"

variants = {
    "v1 current": (PUB / "brand" / "purdat-mark-ink.svg").read_text(encoding="utf-8"),
    "v2 asym caliper": (HERE / "variants" / "v2.svg").read_text(encoding="utf-8"),
    "v3 symmetric toes": (HERE / "variants" / "v3.svg").read_text(encoding="utf-8"),
    "v4 diagonal": (HERE / "variants" / "v4.svg").read_text(encoding="utf-8"),
}

def data_uri(svg: str) -> str:
    return "data:image/svg+xml;base64," + base64.b64encode(svg.encode("utf-8")).decode("ascii")

rows = []
for name, svg in variants.items():
    cells = "".join(
        f'<div class="cell"><img src="{data_uri(svg)}" width="{s}" height="{s}" style="width:{s}px;height:{s}px"><span>{s}</span></div>'
        for s in (16, 24, 32, 48, 96)
    )
    peep = f'<div class="cell"><img src="{data_uri(svg)}" width="16" height="16" style="width:192px;height:192px;image-rendering:pixelated"><span>@16 ×12</span></div>'
    rows.append(f'<div class="row"><h3>{name}</h3><div class="cells">{cells}{peep}</div></div>')

html = f"""<!doctype html><html><head><meta charset="utf-8"><style>
  body {{ margin:0; background:#f6f3ea; padding:28px; font-family:"Microsoft YaHei",sans-serif; }}
  .row {{ margin-bottom:26px; padding-bottom:22px; border-bottom:1px solid #e1d9c4; }}
  h3 {{ margin:0 0 14px; font-size:14px; color:#1d1a14; }}
  .cells {{ display:flex; align-items:flex-end; gap:24px; }}
  .cell {{ display:flex; flex-direction:column; align-items:center; gap:8px; }}
  .cell span {{ font-size:11px; color:#6e6858; font-family:Consolas,monospace; }}
</style></head><body>{''.join(rows)}</body></html>"""

with sync_playwright() as p:
    b = p.chromium.launch()
    pg = b.new_page(viewport={"width": 1200, "height": 1000})
    pg.set_content(html)
    pg.wait_for_timeout(300)
    pg.screenshot(path=str(OUT / "02-variants.png"), full_page=True)
    b.close()
print("OK")
