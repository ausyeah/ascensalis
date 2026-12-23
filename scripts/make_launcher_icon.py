#!/usr/bin/env python3
r"""
生成自适应图标前景：水墨山峰（v0.0.159）。

## 设计

用户定稿的桌面图标 = 手作徽章那套画风：**水墨山峰 + 翻卷云带 + 星芒飞鸟**。

去掉的是外层那道 3D 银框——不是画得不好，是它在图标尺寸下必然变成
「框中框」（launcher 一定会再裁一次）。

## launcher 到底怎么裁（v0.0.159 实机测出来的，别凭直觉改）

launcher 不是简单「裁中央 72dp 视窗」，而是**按前景层的内容做自适应缩放**：

- 第一版把徽章缩到中央 288×288、四周留底色
  → 实机显示：徽章只占 48dp 图标里的约 35dp，四周一大圈底色。
  原因：前景的不透明内容只占 288/432 = 67%，
  launcher 就认为「内容在这里」而缩小它。

所以前景必须**全幅不透明**：

1. 去掉银框，取框内的水墨山景（内缩 20px）；
2. 山景缩到画布的 80% 居中；
3. **四周用底色补齐**（底色与 `@color/ic_launcher_background` 同色），
   前景层因此全幅不透明 → launcher 不再缩放；
4. 蒙版切到的正是那圈底色，山景完整不裁。

底色：浅色 `#F6F2EC`（徽章米白底），深色 `#24272E`（深色版徽章炭黑底）。

## 为什么不做透视矫正

银框是圆角矩形，正方形裁切会在四角带弧。透视矫正能把弧拉直，
但前提是角点坐标要精确——而圆角半径无从精确测出，
实测的矫正结果反而把画面拉歪。改为只内缩 20px，
残留弧边约 17px，缩到图标尺寸上根本看不出来。

## 用法

```powershell
python scripts\make_launcher_icon.py --apply
```

不加 --apply 只预览，不写文件。
"""
import argparse
import os

from PIL import Image

CANVAS = 432      # 108dp @ 4x

# 银框厚度（512 画布）：实测 brand_emblem_light.png 的银框只在最外约 20px，
# 内缩 20px 后框基本消失、四角圆弧也一并去掉。
FRAME = 20

# 山景在画布里占多大比例——四周留出安全区，
# launcher 的圆形蒙版切到的正是这圈底色。
SCENE_RATIO = 0.80

DAY_BG = (0xF6, 0xF2, 0xEC)     # 徽章米白底
NIGHT_BG = (0x24, 0x27, 0x2E)   # 深色版徽章炭黑底

RES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "res")


def extract_scene(emblem_path):
    """取银框内的水墨山景（内缩 FRAME）。"""
    src = Image.open(emblem_path).convert("RGBA")
    return src.crop((FRAME, FRAME, src.width - FRAME, src.height - FRAME))


def make_foreground(scene, bg_rgb):
    """山景居中缩到 SCENE_RATIO，四周用底色补齐 → 前景全幅不透明。"""
    canvas = Image.new("RGBA", (CANVAS, CANVAS), bg_rgb + (255,))
    size = int(CANVAS * SCENE_RATIO)
    flat = scene.resize((size, size), Image.LANCZOS)
    off = (CANVAS - size) // 2
    canvas.alpha_composite(flat, (off, off))
    return canvas


def _round_mask(size):
    from PIL import ImageDraw
    m = Image.new("L", (size, size), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, size - 1, size - 1],
                                        radius=size * 0.222, fill=255)
    return m


def _circle_mask(size):
    from PIL import ImageDraw
    m = Image.new("L", (size, size), 0)
    c = (size - 1) / 2
    ImageDraw.Draw(m).ellipse([c - size / 2, c - size / 2,
                               c + size / 2, c + size / 2], fill=255)
    return m


def preview(fg, path):
    from PIL import ImageDraw
    sheet = Image.new("RGB", (640, 330), (255, 255, 255))
    label = ImageDraw.Draw(sheet)
    x = 20
    for name, mk in (("round", _round_mask(CANVAS)), ("circle", _circle_mask(CANVAS))):
        o = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
        o.paste(fg, (0, 0), mk)
        flat = o.convert("RGB")
        sheet.paste(flat.resize((240, 240), Image.LANCZOS), (x, 10))
        sheet.paste(flat.resize((48, 48), Image.LANCZOS), (x + 20, 262))
        sheet.paste(flat.resize((36, 36), Image.LANCZOS), (x + 80, 268))
        label.text((x + 130, 270), name, fill=(110, 110, 110))
        x += 300
    sheet.save(path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--apply", action="store_true", help="写进 res 目录")
    args = ap.parse_args()

    src_dir = os.path.join(RES, "drawable-nodpi")

    day = make_foreground(extract_scene(os.path.join(src_dir, "brand_emblem_light.png")), DAY_BG)
    night = make_foreground(extract_scene(os.path.join(src_dir, "brand_emblem_dark.png")), NIGHT_BG)

    preview(day, "launcher_icon_day_preview.png")
    preview(night, "launcher_icon_night_preview.png")
    print("预览 -> launcher_icon_day_preview.png / launcher_icon_night_preview.png")

    if args.apply:
        for folder, img in (("drawable-nodpi", day), ("drawable-night", night)):
            dst = os.path.join(RES, folder, "ic_launcher_foreground.png")
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            img.save(dst, optimize=True)
            print(f"-> {folder}/ic_launcher_foreground.png  "
                  f"{os.path.getsize(dst) // 1024} KB")


if __name__ == "__main__":
    main()
