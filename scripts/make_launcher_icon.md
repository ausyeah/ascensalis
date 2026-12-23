# 生成自适应图标前景（v0.0.159）

## 设计：白底 + A 字形山峰

用户定稿：

- **白底**——底色固定纯白，**不随系统夜间切换**。
  底色恒定 → launcher 无论用什么蒙版裁，露出来的都是同一个白，
  不会再出现「米色方块里嵌一张风景照」这种框中框。
- **山峰长得像字母 A**——A 是 Ascensalis 的首字母，两撇天然像山脊。
  一个图形同时说了「首字母」和「山」两件事。

## 为什么手绘而不用生图

A 是几何图形。生图模型画出来的「A」会歪、笔画粗细不匀、
还会自作主张加纹理——而图标要在 48dp 下依然准确。
几何绘制能保证：对称、笔画粗厚可控、居中精确、文件只有 1KB。

## 用法

```powershell
python scripts\make_launcher_icon.py --apply
```

不加 `--apply` 只预览（`launcher_icon_preview_round.png` / `_circle.png`）。

脚本会画出一枚黑色 A 字形山峰，写进：

- `drawable-nodpi/ic_launcher_foreground.png`
- `drawable-night/ic_launcher_foreground.png`

两版**内容完全相同**（白底固定，不需要深色反相版）。

## 几何参数（视窗坐标 0..288 = 72dp）

| 参数 | 值 | 说明 |
|---|---|---|
| `APEX_Y` / `BASE_Y` | 40 / 248 | 峰顶到底边 |
| `BASE_HALF` | 78 | 底边半宽 → x ∈ [66, 222] |
| `GAP_APEX_Y` / `GAP_BASE_HALF` | 74 / 40 | 内部镂空三角 |
| `BAR_TOP_Y` / `BAR_BOTTOM_Y` | 158 / 188 | 横杠 |

主体落在视窗中央 x ∈ [138, 294]、y ∈ [112, 320]，
既不越界（视窗 72..360），也不会被圆形蒙版削掉腿。

## 换别的设计要改什么

1. 改 `build_mark()` 的几何参数，或换成别的绘制方式；
2. 同步改 `LauncherIconContractTest` 里的断言（居中/不越界/无中间调）；
3. 装到模拟器看桌面抽屉与应用信息页——蒙版裁切效果只有真机能看准。
