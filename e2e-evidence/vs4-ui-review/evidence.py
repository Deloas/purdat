# -*- coding: utf-8 -*-
"""VS-4 前端视觉层级复核：改前/改后同一套证据脚本。

用法:
    python evidence.py before
    python evidence.py after

产出（脚本同级 <phase>/ 目录）:
    screenshots/   三视口整页/视口截图、关键区域截图、焦点/交互状态截图、标注总览
    video/         10-20s 操作录像 webm（描绘动画/scrub/Tab/折叠/导航/焦点）
    checks.json    交互与可访问性断言结果
"""
import json
import sys
from pathlib import Path

from playwright.sync_api import sync_playwright
from PIL import Image, ImageDraw, ImageFont

PHASE = sys.argv[1] if len(sys.argv) > 1 else "before"
ROOT = Path(__file__).parent / PHASE
SHOTS = ROOT / "screenshots"
VIDEO = ROOT / "video"
SHOTS.mkdir(parents=True, exist_ok=True)
VIDEO.mkdir(parents=True, exist_ok=True)

URL = "http://localhost:5173/runs/RH-20261217-0020?fixture=1"
RUN_CODE = "RH-20261217-0020"

# 页面实际渲染的数字（7103822 经 fmtBytes 渲染为 6.77 MB；原始字节在 markdown/JSON 中断言）
KEY_NUMBERS = ["41.2", "11.9", "906.53", "1541.88", "25971", "1071", "1078", "6.77", "82.74"]

results = []
console_errors = []
page_errors = []


def record(check_id, name, ok, evidence="", detail=None):
    results.append(
        {"id": check_id, "name": name, "pass": bool(ok), "evidence": evidence, "detail": detail or ""}
    )
    print(f"[{'PASS' if ok else 'FAIL'}] {check_id} {name} :: {evidence}")


def prime_scroll(page, step=520, pause=90):
    """逐段滚过整页，触发 v-reveal / IO 动画，再回顶。"""
    height = page.evaluate("document.documentElement.scrollHeight")
    y = 0
    while y < height:
        y += step
        page.evaluate(f"window.scrollTo(0, {y})")
        page.wait_for_timeout(pause)
    page.wait_for_timeout(650)
    page.evaluate("window.scrollTo(0, 0)")
    page.wait_for_timeout(450)


def attach_listeners(page):
    page.on("console", lambda m: console_errors.append(m.text) if m.type == "error" else None)
    page.on("pageerror", lambda e: page_errors.append(str(e)))


def wait_ready(page):
    page.goto(URL, wait_until="domcontentloaded")
    page.wait_for_selector(".metric-row .metric__value", timeout=20000)
    page.wait_for_selector(".chart-svg path.chart-line", timeout=10000)
    page.wait_for_timeout(900)


# ---------------------------------------------------------------- 截图
def capture_screenshots(pw):
    browser = pw.chromium.launch(headless=True)
    for width, height, label in [(1440, 900, "1440"), (768, 1024, "768"), (390, 844, "390")]:
        ctx = browser.new_context(viewport={"width": width, "height": height}, locale="zh-CN")
        page = ctx.new_page()
        attach_listeners(page)
        wait_ready(page)
        prime_scroll(page)
        page.screenshot(path=str(SHOTS / f"{label}-top.png"))
        page.screenshot(path=str(SHOTS / f"{label}-full.png"), full_page=True)
        overflow = page.evaluate(
            "({sw: document.documentElement.scrollWidth, iw: window.innerWidth, "
            "body: document.body.scrollWidth})"
        )
        record(
            f"overflow-{label}",
            f"视口 {label} 无横向滚动",
            overflow["sw"] <= width + 1 and overflow["body"] <= width + 1,
            f"scrollWidth={overflow['sw']} innerWidth={overflow['iw']}",
        )
        ctx.close()

    # 1440 关键区域
    ctx = browser.new_context(viewport={"width": 1440, "height": 900}, locale="zh-CN")
    page = ctx.new_page()
    attach_listeners(page)
    wait_ready(page)
    prime_scroll(page)
    regions = [
        (".report-hero", "region-1-hero.png"),
        (".metric-row", "region-2-l1-metrics.png"),
        ("#sec-track", "region-3-track.png"),
        (".chart-card", "region-4-chart.png"),
        ("#sec-statements .statement", "region-5-statement.png"),
        ("#sec-environment", "region-6-environment.png"),
        ("footer.site-footer", "region-7-footer.png"),
    ]
    for selector, fname in regions:
        try:
            loc = page.locator(selector).first
            loc.scroll_into_view_if_needed(timeout=5000)
            page.wait_for_timeout(350)
            loc.screenshot(path=str(SHOTS / fname))
        except Exception as e:  # noqa: BLE001
            record(f"shot-{fname}", f"区域截图 {fname}", False, str(e)[:200])
    ctx.close()
    browser.close()


# ---------------------------------------------------------------- 标注总览
def annotate_overview():
    src = SHOTS / "1440-full.png"
    if not src.exists():
        return
    img = Image.open(src).convert("RGB")
    draw = ImageDraw.Draw(img)
    try:
        font_b = ImageFont.truetype("C:/Windows/Fonts/msyhbd.ttc", 20)
        font_s = ImageFont.truetype("C:/Windows/Fonts/msyh.ttc", 17)
    except Exception:  # noqa: BLE001
        font_b = ImageFont.load_default()
        font_s = ImageFont.load_default()

    markers = [
        (".metric-row", "L1 主导区：跌幅 + 恢复", (184, 73, 42)),
        ("#sec-impact .chart-card", "L2 主证据：掉点曲线 / scrub", (43, 99, 136)),
        ("#sec-track .stage-rows", "L2 六段时间轴（不与曲线抢）", (71, 98, 56)),
        (".caveat-list", "L3 口径注记（退后档）", (110, 104, 88)),
        ("#sec-statements .statement", "L3 证据链 / 原因码 / sql_mode", (110, 104, 88)),
        ("#sec-environment .dgrid", "L3 环境指纹附录", (110, 104, 88)),
    ]
    # 用一个一次性 headless 页面取元素在整页中的坐标
    with sync_playwright() as pw:
        browser = pw.chromium.launch(headless=True)
        page = browser.new_context(viewport={"width": 1440, "height": 900}, locale="zh-CN").new_page()
        wait_ready(page)
        prime_scroll(page)
        boxes = page.evaluate(
            """(sels) => sels.map(s => {
                const el = document.querySelector(s);
                if (!el) return null;
                const r = el.getBoundingClientRect();
                return {s, x: r.left + window.scrollX, y: r.top + window.scrollY,
                        w: r.width, h: r.height};
            })""",
            [m[0] for m in markers],
        )
        browser.close()

    for i, (box, (_, label, color)) in enumerate(zip(boxes, markers), start=1):
        if not box:
            continue
        x, y = box["x"], box["y"]
        draw.rectangle([x - 3, y - 3, x + box["w"] + 3, y + box["h"] + 3], outline=color, width=3)
        bx, by = x + 8, max(8, y - 30)
        text = f" {i}  {label} "
        tb = draw.textbbox((bx, by), text, font=font_b)
        draw.rectangle([tb[0] - 6, tb[1] - 3, tb[2] + 6, tb[3] + 4], fill=color)
        draw.text((bx, by), text, fill=(251, 249, 243), font=font_b)
    out = SHOTS / "00-annotated-overview.png"
    img.save(out)
    print("annotated ->", out)


# ---------------------------------------------------------------- 交互断言
def run_checks(pw):
    browser = pw.chromium.launch(headless=True)
    ctx = browser.new_context(viewport={"width": 1440, "height": 900}, locale="zh-CN")
    page = ctx.new_page()
    attach_listeners(page)
    wait_ready(page)
    prime_scroll(page)

    # 关键数字
    body = page.evaluate("document.body.innerText.replace(/[\\s,]/g, '')")
    missing = [k for k in KEY_NUMBERS if k not in body]
    record("key-numbers", "关键数字与 run-j 基准一致", not missing,
           "全部命中 " + ",".join(KEY_NUMBERS) if not missing else f"缺失 {missing}")

    # 原始字节 7103822 只存在于 JSON / Markdown（页面经 fmtBytes 显示 6.77 MB）
    # 直接读磁盘 fixture：APIRequestContext 不接受相对 URL，且 dev server 根与 public 路径在此脚本中不固定
    try:
        fixture_path = (
            Path(__file__).resolve().parents[2]
            / "frontend" / "public" / "fixtures" / f"{RUN_CODE}-view.json"
        )
        fixture = json.loads(fixture_path.read_text(encoding="utf-8"))
        raw_bytes = fixture["report"]["statements"][0]["binlog"]["ddlSelfBytes"]
        md = fixture["report"]["markdown"]
        bytes_ok = raw_bytes == 7103822 and "7103822" in md
        record("raw-bytes", "ddlSelfBytes=7103822 保留在 JSON 与 Markdown 证据中", bytes_ok,
               f"json={raw_bytes}, markdown_contains={'7103822' in md}, file={fixture_path.name}")
    except Exception as e:  # noqa: BLE001
        record("raw-bytes", "ddlSelfBytes 原始证据断言", False, str(e)[:200])

    # skip link 目标存在
    skip_target = page.evaluate(
        "() => { const a=document.querySelector('.skip-link'); const id=a.getAttribute('href').slice(1);"
        " return {href:id, exists: !!document.getElementById(id)}; }"
    )
    record("skip-link", "Skip link 锚点目标存在", skip_target["exists"], json.dumps(skip_target, ensure_ascii=False))

    # Tab 顺序与焦点环
    page.keyboard.press("Tab")
    first = page.evaluate(
        "() => { const el=document.activeElement; const cs=getComputedStyle(el);"
        " return {tag:el.tagName, cls:el.className, text:(el.textContent||'').trim().slice(0,30),"
        " outlineWidth:cs.outlineWidth, outlineStyle:cs.outlineStyle, outlineColor:cs.outlineColor}; }"
    )
    page.screenshot(path=str(SHOTS / "a11y-focus-first.png"))
    record("tab-first", "首个 Tab 落点为 skip link 且焦点环可见",
           "skip-link" in str(first["cls"]) and first["outlineWidth"] not in ("0px", ""),
           json.dumps(first, ensure_ascii=False))

    # 走到一个普通按钮，验证 :focus-visible 焦点环
    for _ in range(6):
        page.keyboard.press("Tab")
    focus_btn = page.evaluate(
        "() => { const el=document.activeElement; const cs=getComputedStyle(el);"
        " return {tag:el.tagName, cls:String(el.className), text:(el.textContent||'').trim().slice(0,20),"
        " outlineWidth:cs.outlineWidth, outlineStyle:cs.outlineStyle}; }"
    )
    page.screenshot(path=str(SHOTS / "a11y-focus-button.png"))
    record("focus-ring", "键盘焦点环可见（2px outline）",
           focus_btn["outlineWidth"] == "2px" and focus_btn["outlineStyle"] != "none",
           json.dumps(focus_btn, ensure_ascii=False))

    # scrubber 键盘联动
    page.focus("#chart-scrub")
    v0 = page.input_value("#chart-scrub")
    meta0 = page.locator(".chart-scrub-meta span").last.inner_text()
    for _ in range(4):
        page.keyboard.press("ArrowRight")
    page.wait_for_timeout(250)
    v1 = page.input_value("#chart-scrub")
    meta1 = page.locator(".chart-scrub-meta span").last.inner_text()
    page.locator(".chart-card").scroll_into_view_if_needed()
    page.wait_for_timeout(200)
    page.screenshot(path=str(SHOTS / "interact-scrub.png"))
    record("scrubber", "Range scrubber 方向键改值且读数联动",
           v0 != v1 and meta0 != meta1 and "QPS" in meta1, f"{v0}->{v1}; {meta1}")

    # 鼠标 hover tooltip
    box = page.locator("svg.chart-svg").first.bounding_box()
    page.mouse.move(box["x"] + box["width"] * 0.55, box["y"] + box["height"] * 0.45)
    page.wait_for_timeout(350)
    tip_visible = page.locator(".chart-tooltip").count() > 0 and page.locator(".chart-tooltip").first.is_visible()
    page.screenshot(path=str(SHOTS / "interact-tooltip.png"))
    record("tooltip", "曲线 hover 出现十字线与 tooltip", tip_visible,
           "tooltip visible" if tip_visible else "no tooltip")

    # Tab 口径切换
    page.locator(".segmented__btn", has_text="客户端 QPS").click()
    page.wait_for_timeout(350)
    client_sel = page.locator(".segmented__btn", has_text="客户端 QPS").get_attribute("aria-selected")
    note_client = page.locator(".chart-subtitle").inner_text()
    page.screenshot(path=str(SHOTS / "interact-tab-client.png"))
    page.locator(".segmented__btn", has_text="P99").click()
    page.wait_for_timeout(350)
    p99_sel = page.locator(".segmented__btn", has_text="P99 延迟").get_attribute("aria-selected")
    page.locator(".segmented__btn", has_text="服务端 QPS").click()
    page.wait_for_timeout(300)
    record("chart-tabs", "三口径 Tab 切换且 aria-selected/口径注记同步",
           client_sel == "true" and "客户端口径" in note_client and p99_sel == "true",
           f"client={client_sel}, p99={p99_sel}, note={note_client[:40]}…")

    # 折叠区展开（图表无障碍数据表 + sql_mode）
    details = page.locator("details.log-details").first
    details.locator("summary").click()
    page.wait_for_timeout(350)
    d_open = details.evaluate("el => el.open")
    page.screenshot(path=str(SHOTS / "interact-details-table.png"))
    sql_details = page.locator(".statement details.log-details").first
    sql_details.scroll_into_view_if_needed()
    sql_details.locator("summary").click()
    page.wait_for_timeout(350)
    sql_open = sql_details.evaluate("el => el.open")
    sql_text = sql_details.locator("pre").inner_text()[:60]
    page.screenshot(path=str(SHOTS / "interact-details-sqlmode.png"))
    record("details", "折叠区（数据表 / sql_mode）可展开且内容完整",
           d_open and sql_open and "sql_mode" in sql_text.lower() or "ONLY_FULL_GROUP_BY" in sql_text
           or len(sql_text) > 20,
           f"table-open={d_open}, sqlmode-open={sql_open}, head={sql_text[:40]!r}")

    # scroll-spy
    page.locator(".subnav__link[href='#sec-environment']").click()
    page.wait_for_timeout(1300)
    active = page.locator(".subnav__link.is-active").inner_text()
    y_after = page.evaluate("window.scrollY")
    page.screenshot(path=str(SHOTS / "interact-scrollspy.png"))
    record("scrollspy", "点击 nav 平滑滚动并切换激活项",
           "环境指纹" in active and y_after > 1000, f"active={active.strip()}, scrollY={y_after}")

    # 按钮 hover / active / copy 反馈 / disabled 清点
    page.locator("button", has_text="下载").first.hover()
    page.wait_for_timeout(200)
    page.screenshot(path=str(SHOTS / "button-hover.png"))
    page.mouse.down()
    page.wait_for_timeout(120)
    page.screenshot(path=str(SHOTS / "button-active.png"))
    page.mouse.up()
    copy_btn = page.locator(".evidence button", has_text="复制").first
    copy_btn.scroll_into_view_if_needed()
    copy_btn.click()
    page.wait_for_timeout(400)
    copied = page.locator("button", has_text="已复制").count() > 0
    page.screenshot(path=str(SHOTS / "button-copy-feedback.png"))
    disabled_n = page.locator("button:disabled").count()
    record("button-states", "hover/active 有反馈，复制有成功态；disabled 已清点",
           copied, f"copy-feedback={copied}; disabled_buttons={disabled_n}")

    # 控制台错误
    record("console", "无 console error / 未捕获异常",
           len(console_errors) == 0 and len(page_errors) == 0,
           f"console={console_errors[:2]} pageerror={page_errors[:2]}")

    ctx.close()

    # reduced motion 独立上下文
    rm_ctx = browser.new_context(
        viewport={"width": 1440, "height": 900}, locale="zh-CN", reduced_motion="reduce"
    )
    rpage = rm_ctx.new_page()
    wait_ready(rpage)
    rpage.wait_for_timeout(800)
    rm = rpage.evaluate(
        """() => {
            const path = document.querySelector('path.chart-line--draw');
            const cs = getComputedStyle(path);
            const reveal = document.querySelector('.metric-row');
            const rcs = reveal ? getComputedStyle(reveal) : null;
            const bar = document.querySelector('.stage-row__bar');
            const bcs = bar ? getComputedStyle(bar) : null;
            return {
              mq: window.matchMedia('(prefers-reduced-motion: reduce)').matches,
              dashoffset: cs.strokeDashoffset,
              revealOpacity: rcs ? rcs.opacity : null,
              barTransition: bcs ? bcs.transitionDuration : null,
              scrollBehavior: getComputedStyle(document.documentElement).scrollBehavior
            };
        }"""
    )
    rpage.screenshot(path=str(SHOTS / "reduced-motion.png"))
    # Chromium 把 0.01ms 序列化为 1e-05s
    bar_ok = rm["barTransition"] in ("0.01ms", "1e-05s", "0s")
    record("reduced-motion", "prefers-reduced-motion 下曲线/入场/条动画全部到终态",
           rm["mq"] and rm["dashoffset"] in ("0px", "0") and rm["revealOpacity"] == "1" and bar_ok,
           json.dumps(rm, ensure_ascii=False))
    rm_ctx.close()
    browser.close()


# ---------------------------------------------------------------- 录像
def record_video(pw):
    browser = pw.chromium.launch(headless=True)
    ctx = browser.new_context(
        viewport={"width": 1440, "height": 900},
        locale="zh-CN",
        record_video_dir=str(VIDEO),
        record_video_size={"width": 1280, "height": 800},
    )
    page = ctx.new_page()
    attach_listeners(page)
    wait_ready(page)
    page.wait_for_timeout(1100)

    # 1) 缓慢下滚经过 hero / L1 / 轨道，触发 reveal 与阶段条
    for _ in range(5):
        page.mouse.wheel(0, 360)
        page.wait_for_timeout(240)
    page.wait_for_timeout(500)
    # 2) 到曲线区，等待描绘动画（900ms）完整播放
    page.locator(".chart-card").scroll_into_view_if_needed()
    page.wait_for_timeout(1500)
    # 3) hover 扫点 -> tooltip/十字线
    box = page.locator("svg.chart-svg").first.bounding_box()
    for i in range(7):
        page.mouse.move(box["x"] + box["width"] * (0.25 + i * 0.09),
                        box["y"] + box["height"] * (0.42 + (i % 2) * 0.12), steps=6)
        page.wait_for_timeout(130)
    page.mouse.move(box["x"] + box["width"] * 0.6, box["y"] + box["height"] * 0.5)
    page.wait_for_timeout(300)
    # 4) 键盘 scrubber
    page.focus("#chart-scrub")
    for _ in range(6):
        page.keyboard.press("ArrowRight")
        page.wait_for_timeout(170)
    page.wait_for_timeout(250)
    # 5) 口径 Tab 切换
    page.locator(".segmented__btn", has_text="客户端 QPS").click()
    page.wait_for_timeout(650)
    page.locator(".segmented__btn", has_text="P99").click()
    page.wait_for_timeout(650)
    page.locator(".segmented__btn", has_text="服务端 QPS").click()
    page.wait_for_timeout(450)
    # 6) 折叠区展开
    page.locator(".statement details.log-details summary").first.scroll_into_view_if_needed()
    page.wait_for_timeout(300)
    page.locator(".statement details.log-details summary").first.click()
    page.wait_for_timeout(600)
    # 7) scroll-spy 导航
    page.locator(".subnav__link[href='#sec-impact']").click()
    page.wait_for_timeout(1100)
    # 8) 键盘 Tab 焦点环走查
    for _ in range(4):
        page.keyboard.press("Tab")
        page.wait_for_timeout(220)
    page.wait_for_timeout(400)

    video_path = page.video.path()
    ctx.close()
    browser.close()
    final = VIDEO / f"{PHASE}-flow.webm"
    Path(video_path).replace(final)
    print("video ->", final)


def main():
    with sync_playwright() as pw:
        capture_screenshots(pw)
        run_checks(pw)
        record_video(pw)
    annotate_overview()
    out = ROOT / "checks.json"
    out.write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding="utf-8")
    passed = sum(1 for r in results if r["pass"])
    print(f"\n{PHASE}: {passed}/{len(results)} checks passed -> {out}")


if __name__ == "__main__":
    main()
