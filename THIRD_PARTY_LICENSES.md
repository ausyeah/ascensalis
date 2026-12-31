# 第三方组件与许可证

本项目自身代码见仓库根目录的 [`LICENSE`](LICENSE)（MIT）。
以下为**随仓库分发的第三方组件**，版权归原作者所有。

---

## KaTeX

- **用途**：在 `WebView` 中渲染 LaTeX 公式
- **来源**：<https://katex.org/> ／ <https://github.com/KaTeX/KaTeX>
- **许可证**：MIT，`Copyright (c) 2013-2020 Khan Academy and other contributors`
- **上游许可证原文**：<https://github.com/KaTeX/KaTeX/blob/main/LICENSE>
- **分发内容**（`app/src/main/assets/katex/`）：
  - `katex.min.js`、`katex.min.css`
  - `fonts/*.ttf`（20 个字体文件）

> 字体文件由 KaTeX 仓库的**根 LICENSE**（MIT）统一覆盖，
> KaTeX 的 `fonts/` 目录下并没有单独的许可证文件。
> 若日后升级 KaTeX，请以上游当时的 LICENSE 为准。

### 一处已知不一致

`katex.min.css` 里每个 `@font-face` 按 `woff2` → `woff` → `truetype` 顺序声明，
但本仓库**只打包了 `.ttf`**，前两种格式缺失。WebView 会依次请求并失败后回退到
`.ttf`，功能正常，但首次渲染每个字体会多两次失败请求。

打包 woff2 可以减小体积并省掉这两次回退。如需修复，见本文末「后续可做」。

---

## Android Jetpack 库

`androidx.*` / `com.google.android.*` 系列均为 **Apache License 2.0**，
版权归 The Android Open Source Project 所有。以 Gradle 依赖形式引入，
**不随本仓库分发**。

---

## ECDICT（内置词书数据来源）

- **用途**：提供「四六级高频词」与「初中核心词」两本内置词书的词条、
  中文释义、词性、词频序号与考试级别标签
- **来源**：<https://github.com/skywind3000/ECDICT>
- **上游许可证**：MIT，`Copyright (c) 2025 Linwei`
  （原文：<https://github.com/skywind3000/ECDICT/blob/master/LICENSE>）
- **分发内容**（`app/src/main/assets/`）：
  - `wordbook-cet46.json`（1200 词，90,815 bytes）
  - `wordbook-basic.json`（1200 词，78,564 bytes）
  - `wordbook-kaoyan-tags.json`（4356 词的考试级别标签位掩码，58,149 bytes）

### 改动说明（MIT 要求保留原声明并说明改动）

上游提供的是 77 万条的全量 CSV（66 MB）。本项目**没有**打包它，
而是按下面的规则派生了两份精简数据：

1. **筛选**：四六级词书取 `tag` 含 `cet4`/`cet6` 且柯林斯星级 ≥ 3 的词；
    初中词书取 `tag` 含 `zk`（中考）且柯林斯星级 ≥ 3 的词；
    两者都要求有词频序号与中文释义。
2. **截断**：按当代语料库词频序号升序，各取前 1200 词。
3. **清洗**：释义按「词性行 → 逗号分隔义项」拆分，取前两个义项作短释义；
    丢弃以 `[` 开头的网络/专业义项（如 `[计]`、`[网络]`）。
4. **改写格式**：从上游的 CSV 行改成紧凑 JSON 数组
    `["单词","释义","词性","分类","词频","难度"]`；
    分类用上游 `tag` 字段，考试级别标签的中文映射见
    `WordbookTagLabels`。
5. **考研词书标签**：`wordbook-kaoyan-tags.json` 记录现有 4356 个考研词
    在上游 `tag` 字段里的考试级别（中考/高考/四级/六级/考研/托福/雅思/GRE），
    用位掩码压缩；无标签的词不在其中。

上游词条的**释义文本**未作改写，仅做上述切分与清洗；
词频序号沿用上游 `frq` 字段（数值越小越常见）。

### 为什么不用 ECDICT 的全量库

上游全量 CSV 66 MB、压缩包 60–110 MB，直接内置会让安装包暴涨数十 MB
（用户明确抱怨过体积）。本项目只内置两份各 1200 词的精选子集，
合计 227,528 bytes（约 222 KB），
需要更多词的用户可以在 App 内导入自己的词书（支持 CSV / TSV / JSON）。

---

## 字体二次分发要点

MIT 允许自由使用、修改、再分发与再授权（含商业用途），
唯一要求是**在所有副本或实质性部分中保留版权声明与许可声明**——
这也是本文件与根 `LICENSE` 存在的原因。

| 做法 | 是否允许 |
|---|---|
| 把 `.ttf` 放进 assets 随 App 分发 | ✅ 允许 |
| 用这些字形渲染截图/文本并展示给用户 | ✅ 允许 |
| 修改字体文件 | ✅ 允许 |
| 单独把 `.ttf` 文件拿出来卖 | ✅ MIT 不禁止（但字体文件本身的商标另论） |
| 声称字体是自己设计的 | ❌ 违反版权声明 |

本项目只做「随应用分发并在渲染时使用」，未修改字体文件。

---

## 后续可做

- [ ] 补齐 woff2/woff 字体，消除首次渲染的失败请求
- [ ] 在 `assets/katex/` 下放一份 KaTeX 的 LICENSE 副本，就地声明而不必依赖本文件
