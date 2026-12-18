# -*- coding: utf-8 -*-
"""一次性探针：列出 390 视口下超出视口右边界的元素，定位横向滚动来源。"""
import json
from playwright.sync_api import sync_playwright

with sync_playwright() as pw:
    b = pw.chromium.launch(headless=True)
    pg = b.new_page(viewport={"width": 390, "height": 844}, locale="zh-CN")
    pg.goto("http://localhost:5173/runs/RH-20261217-0020?fixture=1", wait_until="load")
    pg.wait_for_selector(".toc", timeout=15000)
    pg.wait_for_timeout(1000)
    bad = pg.evaluate(
        """() => {
      const out = [];
      const vw = document.documentElement.clientWidth;
      document.querySelectorAll('body *').forEach((el) => {
        const r = el.getBoundingClientRect();
        if (r.width > 0 && (r.right > vw + 1 || r.left < -1)) {
          const cls = (el.className && el.className.baseVal !== undefined) ? el.className.baseVal : (el.className || '');
          out.push({ tag: el.tagName, cls: String(cls).slice(0, 90), id: el.id,
                     left: Math.round(r.left), right: Math.round(r.right), w: Math.round(r.width) });
        }
      });
      return { vw, sw: document.documentElement.scrollWidth, items: out.slice(0, 30) };
    }"""
    )
    print(json.dumps(bad, ensure_ascii=False, indent=1))
    b.close()
