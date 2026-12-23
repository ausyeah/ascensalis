#!/usr/bin/env python3
"""
生成自适应图标前景：白底 + A 字形山峰（v0.0.159）。

## 设计

用户定稿：**白底，山峰长得像字母 A**。

- A 是 Ascensalis 的首字母，两撇天然像山脊——一个图形同时说了
  「首字母」和「山」两件事。
- **白底**：底色由 `@color/ic_launcher_background` 提供，恒定不变。
  launcher 无论用什么蒙版裁，露出来的都是同一个纯色，
  不会再出现「米色方块里嵌一张风景照」这种框中框。

## 为什么手绘而不用生图

A 是几何图形。生图模型画出来的「A」会歪、笔画粗细不匀、
还会自作主张加纹理——而图标要在 48dp 下依然准确。
几何绘制能保证：对称、笔画粗细可控、居中精确。

## 用法

    python scripts/make_launcher_icon.py --apply

不加 --apply 只预览，不写文件。
"""
import argparse
import os

from PIL import Image, ImageDraw

CANVAS = 432      # 108dp @ 4x
VISIBLE = 288     # 72dp 遮罩视窗（画布上的 288px）
VIEW = 288        # 设计坐标系（0..VIEW），映射到遮罩视窗内

# A 在遮罩视窗内的几何（视窗坐标 0..288，288 = 72dp）
#
# 安全区：launcher 的圆形蒙版会切掉视窗的四角，且外圈还有 18dp 的
# 「可被裁掉的余量」。主体必须落在视窗中央的 ~200px 里，
# 否则圆形蒙版下会被削掉两条腿。
APEX_X = 144.0        # 顶点横向位置（正中）
APEX_Y = 40.0
BASE_Y = 248.0
BASE_HALF = 78.0      # 底边半宽 -> 底边 x ∈ [66, 222]

# 内部空隙（大三角）：顶点往下缩、底边往里收，留出笔画厚度
GAP_APEX_Y = 74.0
GAP_BASE_HALF = 40.0  # 底边 x ∈ [104, 184]

# 横杠（把大空隙切成上腔与下腔）
BAR_TOP_Y = 158.0
BAR_BOTTOM_Y = 188.0

INK = (0x1A, 0x1A, 0x1A, 255)   # 墨黑
PAPER = (0xFF, 0xFF, 0xFF, 255)  # 纸白

# 斜边外沿：x = APEX_X ± slope * (y - APEX_Y)
SLOPE = BASE_HALF / (BASE_Y - APEX_Y)


def outer_left(y):
    return APEX_X - SLOPE * (y - APEX_Y)


def outer_right(y):
    return APEX_X + SLOPE * (y - APEX_Y)


def build_mark(color=INK, size=CANVAS):
    """画一枚 A 字形山峰，返回 size×size 的 RGBA 图（透明底）。"""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)

    # 设计坐标（0..288 视窗）-> 画布坐标（432 画布，视窗居中偏移 72）
    off = (size - VISIBLE) / 2

    def pt(x, y):
        return (off + x, off + y)

    # 1. 外三角（黑）
    draw.polygon(
        [pt(APEX_X, APEX_Y), pt(APEX_X - BASE_HALF, BASE_Y), pt(APEX_X + BASE_HALF, BASE_Y)],
        fill=color)

    # 2. 挖掉内部大三角（镂空成 A 的空隙）
    draw.polygon(
        [pt(APEX_X, GAP_APEX_Y),
         pt(APEX_X - GAP_BASE_HALF, BASE_Y),
         pt(APEX_X + GAP_BASE_HALF, BASE_Y)],
        fill=(0, 0, 0, 0))

    # 3. 补上横杠（两端正好顶在两斜边内侧，不外溢）
    draw.polygon(
        [pt(outer_left(BAR_TOP_Y), BAR_TOP_Y),
         pt(outer_right(BAR_TOP_Y), BAR_TOP_Y),
         pt(outer_right(BAR_BOTTOM_Y), BAR_BOTTOM_Y),
         pt(outer_left(BAR_BOTTOM_Y), BAR_BOTTOM_Y)],
        fill=color)

    return img


def composite_on(mark, bg):
    """把前景叠到纯色底上，模拟 launcher 的合成结果。"""
    layer = Image.new("RGBA", mark.size, bg)
    layer.alpha_composite(mark)
    return layer


def _round_mask(size):
    m = Image.new("L", (size, size), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, size - 1, size - 1],
                                         radius=size * 0.222, fill=255)
    return m


def _circle_mask(size):
    m = Image.new("L", (size, size), 0)
    c = (size - 1) / 2
    ImageDraw.Draw(m).ellipse([c - size / 2, c - size / 2,
                               c + size / 2, c + size / 2], fill=255)
    return m


def preview(mark, bg, path):
    layer = composite_on(mark, bg)
    for name, mask in (("round", _round_mask(CANVAS)), ("circle", _circle_mask(CANVAS))):
        out = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
        out.paste(layer, (0, 0), mask)
        out.resize((220, 220), Image.LANCZOS).save(path.replace(".png", f"_{name}.png"))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--apply", action="store_true", help="写进 res 目录")
    args = ap.parse_args()

    res = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                       "..", "app", "src", "main", "res")

    mark = build_mark(INK)
    preview(mark, PAPER, "launcher_icon_preview.png")
    print("预览 -> launcher_icon_preview_round.png / _circle.png")

    if args.apply:
        # 白底是用户定稿：明暗两版用**同一张**前景（黑 A 在白底上始终可读），
        # 底色由 @color/ic_launcher_background 提供且固定纯白。
        for folder in ("drawable-nodpi", "drawable-night"):
            dst = os.path.join(res, folder, "ic_launcher_foreground.png")
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            mark.save(dst, optimize=True)
            print(f"-> {folder}/ic_launcher_foreground.png  "
                  f"{os.path.getsize(dst) // 1024} KB")


if __name__ == "__main__":
    main()
