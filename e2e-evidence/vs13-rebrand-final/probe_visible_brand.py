# -*- coding: utf-8 -*-
"""定位页面可见文本中所有 /Rehearsal/i 匹配的具体元素（区分 UI 品牌残留 vs 历史 run 数据）。"""
import json
import sys
from pathlib import Path
from playwright.sync_api import sync_playwright

try:
    sys.stdout.reconfigure(encoding="utf-8")
except Exception:
    pass

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:18080"
PATHS = sys.argv[2:] or ["/"]

JS = r"""
() => {
  const hits = [];
  const re = /Rehearsal/i;
  const all = document.querySelectorAll('body *');
  for (const el of all) {
    // 只看叶子/近叶子：自身直接文本命中，避免每个祖先都报。
    const own = Array.from(el.childNodes).filter(n => n.nodeType === 3).map(n => n.textContent).join(' ');
    const text = (el.innerText || '');
    if (re.test(own) || (el.children.length <= 2 && re.test(text))) {
      const rect = el.getBoundingClientRect();
      const visible = rect.width > 0 && rect.height > 0;
      hits.push({
        tag: el.tagName.toLowerCase(),
        id: el.id || null,
        className: typeof el.className === 'string' ? el.className : null,
        visible,
        ownText: own.replace(/\s+/g, ' ').trim().slice(0, 300),
        innerText: text.replace(/\s+/g, ' ').trim().slice(0, 300),
        href: el.getAttribute && el.getAttribute('href')
      });
    }
  }
  return {url: location.pathname, title: document.title, count: hits.length, hits: hits.slice(0, 25)};
}
"""

out = []
with sync_playwright() as p:
    browser = p.chromium.launch(headless=True)
    page = browser.new_page(viewport={"width": 1440, "height": 900}, locale="zh-CN")
    for path in PATHS:
        page.goto(BASE + path, wait_until="networkidle")
        page.wait_for_timeout(1800)
        if path.startswith("/runs/"):
            try:
                page.wait_for_selector(".report-hero", timeout=30000)
            except Exception:
                pass
        res = page.evaluate(JS)
        out.append(res)
        print(json.dumps(res, ensure_ascii=False, indent=2))
    browser.close()

Path(__file__).with_name("brand-probe.json").write_text(
    json.dumps(out, ensure_ascii=False, indent=2), encoding="utf-8"
)
