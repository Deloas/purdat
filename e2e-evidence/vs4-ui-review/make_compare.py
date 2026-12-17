# -*- coding: utf-8 -*-
"""把 before/after 同名截图拼成左右对照图。

用法:
    python make_compare.py

产出（脚本同级）:
    compare-<name>.png   改前/改后等高度并排，顶部带标签条
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).parent
BEFORE = HERE / "before" / "screenshots"
AFTER = HERE / "after" / "screenshots"

PAIRS = [
    ("1440-top.png", "compare-1440-top.png", 860),
    ("768-top.png", "compare-768-top.png", 860),
    ("390-top.png", "compare-390-top.png", 980),
    ("region-2-l1-metrics.png", "compare-region-2-l1.png", 460),
    ("region-4-chart.png", "compare-region-4-chart.png", 760),
]

BG = (244, 239, 229)
INK = (38, 34, 28)
ACCENT_BEFORE = (120, 112, 100)
ACCENT_AFTER = (184, 73, 42)


def load_font(size: int, bold: bool = False) -> ImageFont.FreeTypeFont:
    candidates = [
        r"C:\Windows\Fonts\msyhbd.ttc" if bold else r"C:\Windows\Fonts\msyh.ttc",
        r"C:\Windows\Fonts\simhei.ttf",
        r"C:\Windows\Fonts\arial.ttf",
    ]
    for path in candidates:
        try:
            return ImageFont.truetype(path, size)
        except OSError:
            continue
    return ImageFont.load_default()


def scaled(img: Image.Image, target_h: int) -> Image.Image:
    if img.height == target_h:
        return img.convert("RGB")
    w = round(img.width * target_h / img.height)
    return img.convert("RGB").resize((w, target_h), Image.LANCZOS)


def make_pair(src_name: str, out_name: str, target_h: int) -> None:
    before = scaled(Image.open(BEFORE / src_name), target_h)
    after = scaled(Image.open(AFTER / src_name), target_h)

    label_h = 56
    gap = 16
    pad = 20
    width = pad * 2 + before.width + gap + after.width
    height = pad * 2 + label_h + target_h
    canvas = Image.new("RGB", (width, height), BG)
    draw = ImageDraw.Draw(canvas)
    font_title = load_font(26, bold=True)
    font_sub = load_font(18)

    x0 = pad
    y_label = pad
    draw.rectangle([x0, y_label, x0 + 8, y_label + 30], fill=ACCENT_BEFORE)
    draw.text((x0 + 18, y_label - 2), "改前 BEFORE", font=font_title, fill=INK)
    draw.text((x0 + 18, y_label + 30), "等权卡片 · 四格同音量 · 发丝线堆叠", font=font_sub, fill=ACCENT_BEFORE)

    x1 = pad + before.width + gap
    draw.rectangle([x1, y_label, x1 + 8, y_label + 30], fill=ACCENT_AFTER)
    draw.text((x1 + 18, y_label - 2), "改后 AFTER", font=font_title, fill=ACCENT_AFTER)
    draw.text((x1 + 18, y_label + 30), "L1 主导 · L2 证据 · L3 退后", font=font_sub, fill=(110, 96, 82))

    y_img = pad + label_h
    canvas.paste(before, (pad, y_img))
    canvas.paste(after, (x1, y_img))
    draw.rectangle([pad - 1, y_img - 1, pad + before.width, y_img + target_h], outline=(214, 205, 188), width=1)
    draw.rectangle([x1 - 1, y_img - 1, x1 + after.width, y_img + target_h], outline=(214, 205, 188), width=1)

    out = HERE / out_name
    canvas.save(out, optimize=True)
    print(f"-> {out} ({canvas.width}x{canvas.height})")


if __name__ == "__main__":
    for pair in PAIRS:
        make_pair(*pair)
