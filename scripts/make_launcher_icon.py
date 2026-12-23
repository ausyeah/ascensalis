#!/usr/bin/env python3
r"""
生成自适应图标前景：白底 + 水墨山峰（山峰轮廓构成字母 A）（v0.0.159）。

## 设计

用户定稿：**白底，山要长得像字母 A**。

- **白底**——底色由 `@color/ic_launcher_background` 提供，固定纯白，明暗一致。
  底色恒定 → launcher 无论用什么蒙版裁，露出来的都是同一个白，
  不会再出现「米色方块里嵌一张风景照」这种框中框。
- **山有 A 的结构**——不是「画一个字母 A」，而是「让山的轮廓天然构成 A」：
  顶部一个尖锐顶点，往下分成两条斜边（两撇），中间留出三角形空隙，
  山腰横着一道白色翻卷云带当横杠（完整横贯两撇）。
  A 是 Ascensalis 的首字母，一个图形同时说了「首字母」和「山」两件事。

## 为什么用生图而不是几何绘制

纯几何画一个 A 丢掉了水墨质感（皴法、云带、飞鸟），用户明确不要那种
「很丑」的机械感。生图能出笔触感。

但**提示词必须写死这几条**，否则模型会跑偏：

| 约束 | 原因 |
|---|---|
| 「顶部是尖锐顶点，往下分成两条斜边，中间留空」 | 不写这条，模型会画成完整三角形（那是山，不是 A） |
| 「云带从左边斜边贯穿到右边斜边」 | 不写这条，云带会只在一半，A 的横杠就断了 |
| 「保留明显的钢笔皴法笔触（粗笔触、块面分明）」 | 不写这条会画成纯剪影，失去水墨味 |
| 「不要细到看不清的碎线」 | 细线缩到 48dp 全糊 |
| 「不要外框/边框/容器/投影」 | 正是旧素材「框中框」的根源 |
| 「主体占 64%，四周留白 ≥13%」 | launcher 蒙版还要再裁一次，留白是安全区 |

## 用法

```powershell
$env:SENSENOVA_KEY = "<你的 key>"
python scripts\make_launcher_icon.py --apply
```

不加 --apply 只预览，不写文件。

## 为什么缩放要按 alpha 包围盒

生图模型不保证留白——生成的主体常常顶到画面边缘。
自适应图标的蒙版会再裁一次，贴边的主体会被削掉。
所以不靠提示词赌，而是**按实际 alpha 包围盒**缩放到位。
"""
import argparse
import io
import json
import os
import sys
import urllib.request

try:
    from PIL import Image, ImageDraw, ImageFilter
except ImportError:
    sys.exit("需要 Pillow：pip install pillow")

try:
    import numpy as np
except ImportError:
    sys.exit("需要 numpy：pip install numpy")

ENDPOINT = "https://token.sensenova.cn/v1/images/generations"
MODEL = "sensenova-u1.6-lite"

CANVAS = 432      # 108dp @ 4x
VISIBLE = 288     # 72dp 遮罩视窗

DAY_BG = (0xFF, 0xFF, 0xFF, 255)      # 白底（用户定稿）
NIGHT_BG = (0x26, 0x2A, 0x32, 255)

PROMPT = (
    "一幅黑白钢笔水墨风格的山峰画，**山的轮廓必须一眼看成大写字母 A**。"
    "**关键**：山不是一个完整的三角形——顶部是一个**尖锐的顶点**，"
    "从顶点往下立刻分成**两条清晰的斜边**（像字母 A 的两撇，中间是空的），"
    "两条斜边各自延伸到底角，中间留出三角形的空隙。"
    "在两条斜边之间、约在山腰高度，横着一道**粗厚的白色翻卷云带**"
    "从左边斜边贯穿到右边斜边（字母 A 的横杠，必须完整横贯）。"
    "山体浓黑、带明显的钢笔皴法笔触（粗笔触、块面分明），"
    "云用粗白线勾边、翻卷成波浪。"
    "主体左右对称、占画面约 **64%**，四周留出 ≥13% 的干净空白。"
    "**不要**完整三角形的山、**不要**任何外框、边框、容器、投影、立体倒角；"
    "**不要**任何文字、字母、水印；**不要**渐变背景、彩色；"
    "背景保持纯净的米白纸色。"
)


def generate(key, prompt, size="2048x2048", timeout=300):
    body = json.dumps({
        "model": MODEL,
        "prompt": prompt,
        "n": 1,
        "size": size,
        "output_format": "png",
        "response_format": "url",
        "self_correction": True,
        "watermark": False,
    }).encode("utf-8")
    req = urllib.request.Request(
        ENDPOINT, data=body,
        headers={"Authorization": f"Bearer {key}", "Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        data = json.loads(resp.read().decode("utf-8"))
    url = data["data"][0]["url"]
    with urllib.request.urlopen(url, timeout=timeout) as resp:
        return resp.read()


def cut_out_background(src, thresh=228, invert=False):
    """把米白纸色抠成透明；invert=True 时把墨色反相成纸白（深色主题用）。"""
    arr = np.array(src.convert("RGB")).astype(float)
    lum = arr.mean(axis=2)
    sat = arr.max(axis=2) - arr.min(axis=2)
    bg = (lum >= thresh) & (sat <= 26)
    alpha = Image.fromarray(np.where(bg, 0, 255).astype("uint8"))
    alpha = alpha.filter(ImageFilter.GaussianBlur(0.6))
    out = src.convert("RGBA")
    out.putalpha(alpha)
    if invert:
        rgb = np.array(out.convert("RGB")).astype(float)
        ink = np.array(out.split()[3])
        rgb = np.where(ink[:, :, None] > 0,
                       np.clip(rgb * 0.15 + 236.0 * 0.85, 0, 255), rgb)
        out = Image.fromarray(rgb.astype("uint8"), "RGB").convert("RGBA")
        out.putalpha(Image.fromarray(ink, "L"))
    return out


def fit_visible(img, pad_ratio=0.06, y_shift=0):
    """按 alpha 包围盒缩放到视窗内（留 pad_ratio 安全边），居中放进 432 画布。"""
    bbox = img.split()[3].getbbox()
    if bbox:
        img = img.crop(bbox)
    w, h = img.size
    target = int(VISIBLE * (1 - 2 * pad_ratio))
    scale = min(target / w, target / h)
    img = img.resize((max(1, int(w * scale)), max(1, int(h * scale))), Image.LANCZOS)
    canvas = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    canvas.alpha_composite(img, ((CANVAS - img.width) // 2,
                                 (CANVAS - img.height) // 2 + y_shift))
    return canvas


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


def preview(fg, bg, path):
    layer = Image.new("RGBA", (CANVAS, CANVAS), bg)
    layer.alpha_composite(fg)
    for name, mask in (("round", _round_mask(CANVAS)), ("circle", _circle_mask(CANVAS))):
        out = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
        out.paste(layer, (0, 0), mask)
        out.resize((220, 220), Image.LANCZOS).save(path.replace(".png", f"_{name}.png"))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--apply", action="store_true", help="写进 res 目录")
    ap.add_argument("--out", default=None, help="原始生成图的保存路径")
    ap.add_argument("--key", default=os.environ.get("SENSENOVA_KEY", ""))
    args = ap.parse_args()
    if not args.key:
        sys.exit("需要 key：设置环境变量 SENSENOVA_KEY 或传 --key")

    raw = generate(args.key, PROMPT)
    if args.out:
        with open(args.out, "wb") as f:
            f.write(raw)
        print(f"原始图 -> {args.out}")

    src = Image.open(io.BytesIO(raw)).convert("RGB")
    day = fit_visible(cut_out_background(src))
    night = fit_visible(cut_out_background(src, invert=True))

    preview(day, DAY_BG, "launcher_icon_day_preview.png")
    preview(night, NIGHT_BG, "launcher_icon_night_preview.png")
    print("预览 -> launcher_icon_day_preview.png / launcher_icon_night_preview.png")

    if args.apply:
        res = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                           "..", "app", "src", "main", "res")
        for folder in ("drawable-nodpi", "drawable-night"):
            dst = os.path.join(res, folder, "ic_launcher_foreground.png")
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            (day if folder == "drawable-nodpi" else night).save(dst, optimize=True)
            print(f"-> {folder}/ic_launcher_foreground.png  "
                  f"{os.path.getsize(dst) // 1024} KB")


if __name__ == "__main__":
    main()
