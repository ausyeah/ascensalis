#!/usr/bin/env python3
"""
生成自适应图标前景（v0.0.158）。

## 为什么要重做

原来的前景是「3D 银框徽章」整幅，launcher 再用蒙版裁一次，
桌面上显示成「框中框」；圆形蒙版下四角全丢。
从徽章裁内景也救不回来——徽章是圆角矩形，正方形裁切必然带框弧。

所以重新生成一张**天生为图标设计**的图：纯黑剪影、线条粗壮、
主体居中留白，任何蒙罩形状下都完整。

## 用法

    $env:SENSENOVA_KEY = "<key>"
    python scripts/make_launcher_icon.py --apply

不加 --apply 只预览，不写文件。
"""
import argparse
import base64
import io
import json
import os
import sys
import urllib.request

try:
    from PIL import Image, ImageFilter
except ImportError:
    sys.exit("需要 Pillow：pip install pillow")

ENDPOINT = "https://token.sensenova.cn/v1/images/generations"
MODEL = "sensenova-u1.6-lite"

CANVAS = 432      # 108dp @ 4x
VISIBLE = 288     # 72dp 遮罩视窗
OFFSET = (CANVAS - VISIBLE) // 2

DAY_BG = (0xF3, 0xF0, 0xEB, 255)
NIGHT_BG = (0x26, 0x2A, 0x32, 255)

RES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "res")

PROMPT = (
    "一枚**应用图标**设计，构图必须极简、粗壮，适合缩到 24 像素仍然清晰。"
    "画面正中是一块**纯黑剪影**的雄伟山峰（像徽章里的实心山形）："
    "山体是整块浓黑，只用少量白色留白勾出山脊的一道高光和一个三角形雪口；"
    "山腰有一道**粗壮的白色翻卷云带**横穿而过，云用粗白线条勾边；"
    "山峰两侧各一只简笔飞鸟（粗黑剪影），天上有几颗粗黑星芒。"
    "主体占画面约 **62%**，**四周必须留出至少 15% 的干净空白**"
    "（像证件照的头像留白那样），山峰的底部不要顶到画面下沿。"
    "线条必须**很粗很实**（相当于整张图 1/25 粗），不要细碎笔触、"
    "不要密集皴法纹理、不要放射光线、不要星星点点的细碎元素。"
    "**不要**任何外框、边框、圆角矩形容器、卡片底色、投影、立体倒角、徽章边框；"
    "**不要**任何文字、字母、水印；"
    "**不要**渐变背景、彩色；背景保持纯净的米白纸色。"
    "整体读起来是一枚简洁有力的小尺寸黑白山峰标志。"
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
    import numpy as np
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


def fit_visible(img, pad_ratio=0.06, y_shift=-14):
    """缩到 72dp 视窗内并居中放进 432 画布。

    y_shift 负数向上：山体底部宽重，视觉重心偏下，要往上提一点。
    """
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


def preview(fg, bg, path):
    from PIL import ImageDraw
    layer = Image.new("RGBA", (CANVAS, CANVAS), bg)
    layer.alpha_composite(fg)
    masks = {
        "round": _round_mask(),
        "circle": _circle_mask(),
    }
    for name, mask in masks.items():
        out = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
        out.paste(layer, (0, 0), mask)
        out.resize((220, 220), Image.LANCZOS).save(path.replace(".png", f"_{name}.png"))


def _round_mask():
    from PIL import ImageDraw
    m = Image.new("L", (CANVAS, CANVAS), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, CANVAS - 1, CANVAS - 1],
                                        radius=CANVAS * 0.222, fill=255)
    return m


def _circle_mask():
    from PIL import ImageDraw
    m = Image.new("L", (CANVAS, CANVAS), 0)
    c = (CANVAS - 1) / 2
    ImageDraw.Draw(m).ellipse([c - CANVAS / 2, c - CANVAS / 2,
                               c + CANVAS / 2, c + CANVAS / 2], fill=255)
    return m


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
        targets = [
            ("drawable-nodpi", "ic_launcher_foreground.png", day),
            ("drawable-night", "ic_launcher_foreground.png", night),
        ]
        for folder, name, img in targets:
            dst = os.path.join(RES, folder, name)
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            img.save(dst, optimize=True)
            print(f"-> {folder}/{name}  {os.path.getsize(dst) // 1024} KB")


if __name__ == "__main__":
    main()
