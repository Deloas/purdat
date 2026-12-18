# -*- coding: utf-8 -*-
"""
VS-11 品牌资产导出（权威栅格产物全部由本脚本从 frontend/public 下的 SVG 生成）：
  frontend/public/favicon-16.png / favicon-32.png / favicon-48.png
  frontend/public/favicon.ico            （PNG 压缩条目 16+32+48）
  frontend/public/apple-touch-icon.png   （180×180 纸底满铺）
  frontend/public/brand/purdat-lockup-horizontal.png          （@3x 透明底）
  frontend/public/brand/purdat-lockup-horizontal-reverse.png  （@3x 透明底反白）
另出证据图 shots/05-lockup-sheet.png 并打印字标 bbox 核对 viewBox。
"""
import base64
import struct
from pathlib import Path
from playwright.sync_api import sync_playwright

HERE = Path(__file__).parent
ROOT = HERE.parents[1]
PUB = ROOT / "frontend" / "public"
BRAND = PUB / "brand"
SHOTS = HERE / "shots"
SHOTS.mkdir(parents=True, exist_ok=True)

LOCKUP = (BRAND / "purdat-lockup-horizontal.svg").read_text(encoding="utf-8")
LOCKUP_REV = (BRAND / "purdat-lockup-horizontal-reverse.svg").read_text(encoding="utf-8")
FAV = (PUB / "favicon.svg").read_text(encoding="utf-8")
FAV_FULL = (BRAND / "purdat-favicon-full.svg").read_text(encoding="utf-8")
MARK_INK = (BRAND / "purdat-mark-ink.svg").read_text(encoding="utf-8")

newsreader = next((ROOT / "frontend" / "node_modules" / "@fontsource" / "newsreader").glob(
    "files/newsreader-latin-500-normal.woff2"
))
font_b64 = base64.b64encode(newsreader.read_bytes()).decode("ascii")

FONT_CSS = f"""
@font-face {{
  font-family:'Newsreader';
  font-style:normal;
  font-weight:500;
  font-display:block;
  src:url(data:font/woff2;base64,{font_b64}) format('woff2');
}}
"""

SHEET_HTML = f"""<!doctype html><html><head><meta charset="utf-8"><style>{FONT_CSS}
  body {{ margin:0; background:#e7dfca; padding:30px; font-family:"Microsoft YaHei",sans-serif; }}
  .panel {{ border-radius:10px; padding:26px 28px; margin-bottom:20px; }}
  .paper {{ background:#f6f3ea; border:1px solid #c7bda2; }}
  .dark {{ background:#201d17; border:1px solid #38332a; }}
  h3 {{ margin:0 0 18px; font-size:13px; letter-spacing:.12em; color:#6e6858; font-weight:600; }}
  .dark h3 {{ color:#a79e89; }}
  .l {{ width:565px; height:160px; }}
  .l svg {{ width:100%; height:100%; display:block; }}
  .spec {{ font-size:12px; color:#6e6858; margin-top:14px; font-family:Consolas,monospace; }}
</style></head><body>
  <div class="panel paper"><h3>HORIZONTAL LOCKUP · 纸底（导出 @3x PNG）</h3>
    <div class="l" id="lockup">{LOCKUP}</div>
    <p class="spec" id="measure">measuring…</p>
  </div>
  <div class="panel dark"><h3>REVERSE LOCKUP · 深色证物块 #201d17</h3>
    <div class="l" id="lockup-rev">{LOCKUP_REV}</div>
  </div>
</body></html>"""


def data_uri(svg: str) -> str:
    return "data:image/svg+xml;base64," + base64.b64encode(svg.encode("utf-8")).decode("ascii")


def pack_ico(images):
    """images: [(size, png_bytes)] → 含 PNG 条目的 ICO（Vista+ / 全现代浏览器支持）。"""
    header = struct.pack("<HHH", 0, 1, len(images))
    offset = 6 + 16 * len(images)
    entries = bytearray()
    payload = bytearray()
    for size, blob in images:
        wh = 0 if size >= 256 else size
        entries += struct.pack("<BBBBHHII", wh, wh, 0, 0, 1, 32, len(blob), offset)
        payload += blob
        offset += len(blob)
    return header + bytes(entries) + bytes(payload)


def standalone_svg_page(page, svg: str, css_w: int, css_h: int):
    """独立无底色页，把内联 SVG 按 css 像素铺满，供透明底精确截图。必须注入同一套
    @font-face，否则回退字体度量更宽会导致文字被 viewBox 裁切。"""
    page.set_content(
        f'<!doctype html><meta charset="utf-8"><style>{FONT_CSS}'
        f'html,body{{margin:0;padding:0;background:transparent}}'
        f'svg{{display:block;width:{css_w}px;height:{css_h}px}}</style>{svg}'
    )
    page.evaluate("document.fonts.ready")
    page.wait_for_timeout(400)


with sync_playwright() as p:
    browser = p.chromium.launch()

    # ---------- 锁版接触印样（DSF1 证据整页，纸/深两块） ----------
    ctx1 = browser.new_context(viewport={"width": 1200, "height": 800}, device_scale_factor=1)
    pg1 = ctx1.new_page()
    pg1.set_content(SHEET_HTML)
    pg1.evaluate("document.fonts.ready")
    pg1.wait_for_timeout(400)
    bbox = pg1.evaluate(
        """() => {
          const out = {};
          for (const id of ['lockup','lockup-rev']) {
            const texts = [...document.querySelectorAll('#'+id+' text')].map(t => {
              const b = t.getBBox();
              return {text: t.textContent, x: Math.round(b.x*10)/10, right: Math.round((b.x+b.width)*10)/10,
                       y: Math.round(b.y*10)/10, bottom: Math.round((b.y+b.height)*10)/10};
            });
            out[id] = texts;
          }
          return out;
        }"""
    )
    print("TEXT BBOX:", bbox)
    pg1.screenshot(path=str(SHOTS / "05-lockup-sheet.png"), full_page=True)

    # ---------- 锁版 @3x 透明底 PNG（独立页 + omit_background） ----------
    ctx3 = browser.new_context(viewport={"width": 900, "height": 300}, device_scale_factor=3)
    pg3 = ctx3.new_page()
    standalone_svg_page(pg3, LOCKUP, 226, 64)
    pg3.locator("svg").first.screenshot(path=str(BRAND / "purdat-lockup-horizontal.png"), omit_background=True)
    standalone_svg_page(pg3, LOCKUP_REV, 226, 64)
    pg3.locator("svg").first.screenshot(path=str(BRAND / "purdat-lockup-horizontal-reverse.png"), omit_background=True)
    ctx3.close()

    # ---------- favicon 16/32/48 PNG（精确像素；16 用简化 G，32/48 用全细节 C） ----------
    pngs = {}
    fav_sources = {16: FAV, 32: FAV_FULL, 48: FAV_FULL}
    for size in (16, 32, 48):
        html = (
            f'<body style="margin:0;background:transparent">'
            f'<img id="f" src="{data_uri(fav_sources[size])}" width="{size}" height="{size}" '
            f'style="display:block;width:{size}px;height:{size}px"></body>'
        )
        pg1.set_content(html)
        pg1.wait_for_timeout(120)
        target = PUB / f"favicon-{size}.png"
        pg1.locator("#f").screenshot(path=str(target))
        pngs[size] = target.read_bytes()
        print("wrote", target.name, target.stat().st_size)

    # ---------- apple-touch-icon 180 纸底满铺 + 主标 ----------
    apple_html = f"""<body style="margin:0">
      <div id="apple" style="width:180px;height:180px;background:#f6f3ea;display:grid;place-items:center">
        <div style="width:112px;height:112px">{MARK_INK}</div>
      </div></body>"""
    pg1.set_content(apple_html)
    pg1.wait_for_timeout(200)
    pg1.locator("#apple").screenshot(path=str(PUB / "apple-touch-icon.png"))
    print("wrote apple-touch-icon.png")

    # ---------- 证据图：实际 PNG 像素 + 标签页模拟 + 锁版透明底 ----------
    def png_uri(path: Path) -> str:
        return "data:image/png;base64," + base64.b64encode(path.read_bytes()).decode("ascii")

    f16, f32, f48 = (png_uri(PUB / f"favicon-{s}.png") for s in (16, 32, 48))
    lock_png = png_uri(BRAND / "purdat-lockup-horizontal.png")
    lock_rev_png = png_uri(BRAND / "purdat-lockup-horizontal-reverse.png")
    apple_png = png_uri(PUB / "apple-touch-icon.png")

    proof_html = f"""<!doctype html><html><head><meta charset="utf-8"><style>
      *{{box-sizing:border-box}} body{{margin:0;background:#e7dfca;padding:28px;
        font-family:"Microsoft YaHei","Segoe UI",sans-serif;color:#1d1a14}}
      .panel{{background:#fbf9f3;border:1px solid #c7bda2;border-radius:10px;padding:20px 24px;margin-bottom:18px}}
      .panel h3{{margin:0 0 16px;font-size:13px;letter-spacing:.12em;color:#6e6858;font-weight:600}}
      .row{{display:flex;gap:26px;align-items:flex-end;flex-wrap:wrap}}
      .cell{{display:flex;flex-direction:column;align-items:center;gap:8px}}
      .cell span{{font-size:11px;color:#6e6858;font-family:Consolas,monospace}}
      .chip{{display:grid;place-items:center;border-radius:6px}}
      .chip.paper{{background:#f6f3ea;border:1px solid #ddd3ba;width:72px;height:72px}}
      .chip.dark{{background:#201d17;width:72px;height:72px}}
      .nn{{image-rendering:pixelated}}
      .tabstrip{{display:flex;align-items:flex-end;gap:6px;padding:10px 12px 0;border-radius:8px 8px 0 0}}
      .tabstrip.light{{background:#dee1e6}}
      .tabstrip.dark{{background:#202124;margin-top:14px}}
      .tab{{display:flex;align-items:center;gap:8px;padding:8px 14px;border-radius:8px 8px 0 0;font-size:13px;max-width:280px}}
      .tab.active.l{{background:#fff;color:#202124}}
      .tab.inactive.l{{color:#5f6368}}
      .tab.active.d{{background:#35363a;color:#e8eaed}}
      .tab.inactive.d{{color:#9aa0a6}}
      .tab img{{width:16px;height:16px;display:block;flex:none}}
      .dot{{width:16px;height:16px;border-radius:50%;background:#9aa0a6;flex:none}}
      .lockwrap{{display:flex;gap:18px;flex-wrap:wrap;align-items:center}}
      .lockchip{{padding:18px 22px;border-radius:8px}}
      .lockchip.p{{background:#f6f3ea;border:1px solid #ddd3ba}}
      .lockchip.d{{background:#201d17}}
      .lockchip img{{display:block;width:339px;height:96px}}
      .apple{{width:120px;height:120px;border-radius:22px;box-shadow:0 0 0 1px #c7bda2}}
    </style></head><body>
      <div class="panel"><h3>FAVICON PNG 实际像素（16=简化 G 变体；32/48=全细节 C；含最近邻放大）</h3>
        <div class="row">
          <div class="cell"><div class="chip paper"><img src="{f16}" width="16" height="16"></div><span>16 on paper</span></div>
          <div class="cell"><div class="chip paper"><img src="{f32}" width="32" height="32"></div><span>32</span></div>
          <div class="cell"><div class="chip paper"><img src="{f48}" width="48" height="48"></div><span>48</span></div>
          <div class="cell"><div class="chip dark"><img src="{f16}" width="16" height="16"></div><span>16 on dark</span></div>
          <div class="cell"><img class="nn" src="{f16}" width="160" height="160"><span>16 ×10 nearest</span></div>
          <div class="cell"><img class="nn" src="{f32}" width="192" height="192"><span>32 ×6 nearest</span></div>
        </div>
      </div>
      <div class="panel"><h3>浏览器标签页模拟（真实 favicon-16.png）</h3>
        <div class="tabstrip light">
          <div class="tab active l"><img src="{f16}"><span>朴数 Purdat · 新建预演</span></div>
          <div class="tab inactive l"><span class="dot"></span><span>新标签页</span></div>
        </div>
        <div class="tabstrip dark">
          <div class="tab active d"><img src="{f16}"><span>朴数 Purdat · 预演报告 RH-…</span></div>
          <div class="tab inactive d"><span class="dot"></span><span>New Tab</span></div>
        </div>
      </div>
      <div class="panel"><h3>锁版 PNG 透明底检查（@3x 导出，按 1.5× 显示）</h3>
        <div class="lockwrap">
          <div class="lockchip p"><img src="{lock_png}"></div>
          <div class="lockchip d"><img src="{lock_rev_png}"></div>
        </div>
      </div>
      <div class="panel"><h3>APPLE TOUCH ICON 180</h3>
        <img class="apple" src="{apple_png}" width="120" height="120">
      </div>
    </body></html>"""
    pg1.set_content(proof_html)
    pg1.wait_for_timeout(300)
    pg1.screenshot(path=str(SHOTS / "06-favicon-png-proof.png"), full_page=True)

    ctx1.close()

    # ---------- ICO 打包 ----------
    ico = pack_ico([(16, pngs[16]), (32, pngs[32]), (48, pngs[48])])
    (PUB / "favicon.ico").write_bytes(ico)
    print("wrote favicon.ico", len(ico))

    browser.close()

print("DONE")
