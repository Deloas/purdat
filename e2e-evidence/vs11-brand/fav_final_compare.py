# -*- coding: utf-8 -*-
"""最终 favicon 三选一：C 全细节 / E 四笔极简 / G 简化柱体。真实 16/32 + 标签模拟。"""
import base64
from pathlib import Path
from playwright.sync_api import sync_playwright

HERE = Path(__file__).parent
V = HERE / "variants"
PUB = HERE.parents[1] / "frontend" / "public"
OUT = HERE / "shots"

def uri(svg: str) -> str:
    return "data:image/svg+xml;base64," + base64.b64encode(svg.encode("utf-8")).decode("ascii")

cands = {
    "C full-detail 16grid": (PUB / "favicon.svg").read_text(encoding="utf-8"),
    "E minimal 4-stroke": (V / "fav-e.svg").read_text(encoding="utf-8"),
    "G simplified cylinder": (V / "fav-g.svg").read_text(encoding="utf-8"),
}

blocks = []
for name, svg in cands.items():
    u = uri(svg)
    blocks.append(f"""
    <div class="block">
      <h3>{name}</h3>
      <div class="line">
        <div class="cell"><img src="{u}" width="16" height="16" style="width:16px;height:16px"><span>16</span></div>
        <div class="cell"><img src="{u}" width="32" height="32" style="width:32px;height:32px"><span>32</span></div>
        <div class="cell"><img src="{u}" width="48" height="48" style="width:48px;height:48px"><span>48</span></div>
        <div class="cell"><img class="nn" src="{u}" width="128" height="128"><span>16×8</span></div>
        <div class="tabs">
          <div class="strip l"><div class="tab a l"><img src="{u}"><span>朴数 Purdat · 新建预演</span></div></div>
          <div class="strip d"><div class="tab a d"><img src="{u}"><span>朴数 Purdat · 预演报告</span></div></div>
        </div>
      </div>
    </div>""")

html = f"""<!doctype html><html><head><meta charset="utf-8"><style>
  body{{margin:0;background:#e7dfca;padding:26px;font-family:"Microsoft YaHei","Segoe UI",sans-serif}}
  .block{{background:#fbf9f3;border:1px solid #c7bda2;border-radius:10px;padding:18px 22px;margin-bottom:16px}}
  h3{{margin:0 0 14px;font-size:14px;color:#1d1a14}}
  .line{{display:flex;align-items:flex-end;gap:22px;flex-wrap:wrap}}
  .cell{{display:flex;flex-direction:column;align-items:center;gap:7px}}
  .cell span{{font-size:11px;color:#6e6858;font-family:Consolas,monospace}}
  .nn{{image-rendering:pixelated;width:128px;height:128px}}
  .tabs{{display:flex;flex-direction:column;gap:8px}}
  .strip{{display:flex;padding:7px 10px 0;border-radius:8px 8px 0 0}}
  .strip.l{{background:#dee1e6}} .strip.d{{background:#202124}}
  .tab{{display:flex;align-items:center;gap:8px;padding:7px 13px;border-radius:8px 8px 0 0;font-size:13px}}
  .tab.a.l{{background:#fff;color:#202124}} .tab.a.d{{background:#35363a;color:#e8eaed}}
  .tab img{{width:16px;height:16px}}
</style></head><body>{''.join(blocks)}</body></html>"""

with sync_playwright() as p:
    b = p.chromium.launch()
    pg = b.new_page(viewport={"width": 1180, "height": 900})
    pg.set_content(html)
    pg.wait_for_timeout(300)
    pg.screenshot(path=str(OUT / "07-favicon-final3.png"), full_page=True)
    b.close()
print("OK")
