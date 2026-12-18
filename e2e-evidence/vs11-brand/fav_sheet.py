# -*- coding: utf-8 -*-
"""favicon 候选 A/B/C/D + 主标 16px 实测对比；输出 16/32/48 实际尺寸与放大。"""
import base64
from pathlib import Path
from playwright.sync_api import sync_playwright

HERE = Path(__file__).parent
V = HERE / "variants"
PUB = HERE.parents[1] / "frontend" / "public"
OUT = HERE / "shots"

def uri_from_svg(svg: str) -> str:
    return "data:image/svg+xml;base64," + base64.b64encode(svg.encode("utf-8")).decode("ascii")

cands = {
    "A 极简柱笔": (V / "fav-a.svg").read_text(encoding="utf-8"),
    "B 微型柱体密": (V / "fav-b.svg").read_text(encoding="utf-8"),
    "C 主标全细节缩": (V / "fav-c.svg").read_text(encoding="utf-8"),
    "D 加粗透气": (V / "fav-d.svg").read_text(encoding="utf-8"),
    "master v6 直接缩": (PUB / "brand" / "purdat-mark-ink.svg").read_text(encoding="utf-8"),
}

rows = []
for name, svg in cands.items():
    u = uri_from_svg(svg)
    actual = "".join(
        f'<div class="cell"><img src="{u}" width="{s}" height="{s}" style="width:{s}px;height:{s}px"><span>{s}px</span></div>'
        for s in (16, 24, 32, 48)
    )
    peeps = "".join(
        f'<div class="cell"><img src="{u}" width="{s}" height="{s}" style="width:{s*8}px;height:{s*8}px;image-rendering:pixelated"><span>{s}×8</span></div>'
        for s in (16, 32)
    )
    rows.append(f'<div class="row"><h3>{name}</h3><div class="cells">{actual}{peeps}</div></div>')

html = f"""<!doctype html><html><head><meta charset="utf-8"><style>
  body {{ margin:0; background:#e7dfca; padding:26px; font-family:"Microsoft YaHei",sans-serif; }}
  .row {{ margin-bottom:18px; padding:16px 18px; border:1px solid #c7bda2; border-radius:10px; background:#fbf9f3; }}
  h3 {{ margin:0 0 12px; font-size:14px; color:#1d1a14; }}
  .cells {{ display:flex; align-items:flex-end; gap:22px; flex-wrap:wrap; }}
  .cell {{ display:flex; flex-direction:column; align-items:center; gap:7px; }}
  .cell span {{ font-size:11px; color:#6e6858; font-family:Consolas,monospace; }}
</style></head><body>{''.join(rows)}</body></html>"""

with sync_playwright() as p:
    b = p.chromium.launch()
    pg = b.new_page(viewport={"width": 1200, "height": 900})
    pg.set_content(html)
    pg.wait_for_timeout(300)
    pg.screenshot(path=str(OUT / "04-favicon-candidates.png"), full_page=True)
    b.close()
print("OK")
