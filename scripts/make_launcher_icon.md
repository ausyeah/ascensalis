# 生成自适应图标前景（v0.0.159）

## 设计：水墨山峰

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

不加 `--apply` 只预览（`launcher_icon_day_preview.png` / `_night_preview.png`）。

输出：

- `drawable-nodpi/ic_launcher_foreground.png`（米白底黑墨山）
- `drawable-night/ic_launcher_foreground.png`（炭黑底浅墨山）

素材来源：`drawable-nodpi/brand_emblem_light.png` 与 `brand_emblem_dark.png`
（用户手作的两枚徽章，**不改这两个文件**——它们还用在聊天空状态）。

## 换别的设计要改什么

1. 改 `extract_scene()` / `make_foreground()`；
2. 同步改 `LauncherIconContractTest` 的断言（全幅不透明 / 山居中不贴边 / 边缘非银灰 / 底色一致）；
3. 装到模拟器看**应用信息页**与**应用抽屉**——
   launcher 的缩放行为只有真机能看准，预览脚本会骗人。

## 已知的坑

- 预览脚本要**只显示视窗范围**再拼图，否则会误以为「方块套徽章」。
- 别用 `dumpsys` 判断图标显示效果，截图才准。
- 模拟器偶发崩溃（`adb devices` 空了）→ 重启 AVD `ascend35`，
  启动前必须清掉 `HTTP_PROXY`/`HTTPS_PROXY` 环境变量，
  否则 QEMU 会卡死自杀。
