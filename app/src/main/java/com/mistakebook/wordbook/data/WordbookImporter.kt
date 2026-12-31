package com.mistakebook.wordbook.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** 导入的文件格式。 */
enum class ImportFormat {
    CSV,
    TSV,
    JSON,
    UNKNOWN
}

/**
 * 一次导入的结果。
 *
 * 用户要看到「成功 / 跳过 / 失败」三个数字与具体原因，
 * 所以这里保留逐条错误文案，而不是只给一个总数。
 */
data class ImportResult(
    /** 解析出的词书名（文件名或 JSON 里的 name）。 */
    val bookName: String,
    /** 识别到的格式。 */
    val format: ImportFormat,
    /** 成功入库的词条。 */
    val entries: List<WordbookEntry> = emptyList(),
    /** 跳过的行数（重复词、空行、注释行等）。 */
    val skippedCount: Int = 0,
    /** 失败的行数（字段缺失、非法行等）。 */
    val failedCount: Int = 0,
    /** 具体错误提示（中文，面向用户）。 */
    val errors: List<String> = emptyList(),
    /** 整个文件级别的错误（空文件、编码错误、格式不认识等）。 */
    val fatalError: String? = null
) {
    /** 成功条数。 */
    val successCount: Int get() = entries.size

    /** 是否整体失败（没有解析出任何东西，且有致命错误）。 */
    val isFatal: Boolean get() = fatalError != null
}

/**
 * 用户导入词书的解析器（纯函数，JVM 可单测）。
 *
 * ## 支持的格式
 *
 * ### CSV / TSV
 *
 * 首行可以是表头，也可以直接是数据。表头识别下列列名（中英文都认）：
 *
 * | 含义 | 可接受的列名 |
 * |---|---|
 * | 单词 | `word` `单词` `词汇` `英文` |
 * | 音标 | `phonetic` `音标` `发音` |
 * | 释义 | `meaning` `translation` `释义` `中文` `意思` `解释` |
 * | 词频 | `freq` `frequency` `词频` `频率` |
 * | 分类 | `category` `tag` `分类` `标签` `级别` `书` |
 * | 例句 | `example` `sentence` `例句` |
 *
 * 分隔符自动识别（逗号 / 制表符 / 分号）。带引号的字段支持 `""` 转义。
 *
 * ### JSON
 *
 * 顶层可以是数组，也可以是对象。对象里的数组键接受
 * `words` / `entries` / `data` / `list` / `items`；
 * 每个元素是对象，字段名同上（`word` / `meaning` …）。
 *
 * ```json
 * { "name": "我的词书", "words": [
 *   { "word": "abandon", "phonetic": "/əˈbændən/", "meaning": "vt. 放弃", "category": "核心", "freq": 1200 }
 * ] }
 * ```
 *
 * ## 校验与反馈
 *
 * - 重复单词：跳过，并提示「重复：xxx」；
 * - 缺单词或缺释义：失败，提示行号与原因；
 * - 空文件 / 全是空行：致命错误「文件是空的」；
 * - 编码乱码：检测到大量替换字符时提示「文件编码不是 UTF-8」；
 * - 行数上限 [MAX_ROWS]：超出直接截断并提示。
 */
object WordbookImporter {

    /** 文件大小上限：5 MB。再大对手机上的词书没有意义，还容易 OOM。 */
    const val MAX_FILE_BYTES = 5L * 1024 * 1024

    /** 词条数量上限：20000 条。再多界面列表与抽词缓存都会吃不消。 */
    const val MAX_ROWS = 20000

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /** 识别到的表头 -> 语义列的映射。 */
    private data class Header(
        val word: Int = -1,
        val phonetic: Int = -1,
        val meaning: Int = -1,
        val freq: Int = -1,
        val category: Int = -1,
        val example: Int = -1
    ) {
        val hasHeader: Boolean get() = word >= 0 && meaning >= 0
    }

    /**
     * 解析导入文件内容。
     *
     * @param content 文件文本（调用方负责按 UTF-8 解码）。
     * @param fileName 文件名（用于默认词书名与提示）。
     */
    fun parse(content: String, fileName: String = ""): ImportResult {
        val fallbackName = fileName.substringAfterLast('/').substringBeforeLast('.')
            .ifBlank { "导入词书" }

        if (content.isBlank()) {
            return ImportResult(
                bookName = fallbackName,
                format = ImportFormat.UNKNOWN,
                fatalError = "文件是空的，没有读到任何内容"
            )
        }

        // 编码问题检测：解码失败时通常会出现 U+FFFD 替换字符。
        val replacementCount = content.count { it == '\uFFFD' }
        if (replacementCount > 0 && replacementCount * 20 > content.length) {
            return ImportResult(
                bookName = fallbackName,
                format = detectFormat(content, fileName),
                fatalError = "文件编码不是 UTF-8，中文变成了乱码。请另存为 UTF-8 编码后再导入"
            )
        }

        return when (detectFormat(content, fileName)) {
            ImportFormat.JSON -> parseJson(content, fallbackName)
            ImportFormat.TSV -> parseDelimited(content, fallbackName, '\t')
            else -> parseDelimited(content, fallbackName, ',')
        }
    }

    /** 按文件名与内容首字符猜格式。 */
    fun detectFormat(content: String, fileName: String): ImportFormat {
        val lower = fileName.lowercase()
        if (lower.endsWith(".json")) return ImportFormat.JSON
        if (lower.endsWith(".tsv")) return ImportFormat.TSV
        if (lower.endsWith(".csv")) return ImportFormat.CSV
        val trimmed = content.trimStart()
        return when {
            trimmed.startsWith("[") || trimmed.startsWith("{") -> ImportFormat.JSON
            trimmed.contains('\t') -> ImportFormat.TSV
            else -> ImportFormat.CSV
        }
    }

    // =========================================================================
    // CSV / TSV
    // =========================================================================

    private fun parseDelimited(content: String, fallbackName: String, delimiter: Char): ImportResult {
        val format = if (delimiter == '\t') ImportFormat.TSV else ImportFormat.CSV
        val lines = splitLines(content)
        if (lines.isEmpty()) {
            return ImportResult(
                bookName = fallbackName,
                format = format,
                fatalError = "文件是空的，没有读到任何内容"
            )
        }

        // 先把空行与注释行剔掉，**再做表头识别**。
        // 否则「第一行是 # 注释、第二行才是表头」的文件会被当成无表头文件，
        // 于是表头那行被当成一条词条导入（「word」/「meaning」两个词）。
        // 行号保留原始行号，错误提示里的「第 N 行」才对得上。
        val dataLines = lines.withIndex()
            .filter { (_, line) -> line.isNotBlank() && !line.trimStart().startsWith("#") }
            .map { (index, line) -> index to line }

        if (dataLines.isEmpty()) {
            return ImportResult(
                bookName = fallbackName,
                format = format,
                fatalError = "没有解析出任何词条，请检查文件格式"
            )
        }

        var consumed = 0
        val firstCells = splitCells(dataLines[0].second, delimiter)
        val detected = detectHeader(firstCells)
        val header: Header = if (detected.hasHeader) {
            consumed = 1
            detected
        } else {
            // 没有表头：约定第 1 列是单词、第 2 列是释义（与 CSV 最常见排法一致）。
            Header(word = 0, meaning = 1)
        }

        val entries = mutableListOf<WordbookEntry>()
        val errors = mutableListOf<String>()
        var skipped = 0
        var failed = 0
        val seen = mutableSetOf<String>()
        var truncated = false

        var cursor = consumed
        while (cursor < dataLines.size) {
            val (rawIndex, line) = dataLines[cursor]
            val lineNo = rawIndex + 1
            cursor++
            if (entries.size >= MAX_ROWS) {
                truncated = true
                break
            }

            val cells = splitCells(line, delimiter)
            val rawWord = cells.getOrNull(header.word)?.trim().orEmpty()
            val rawMeaning = normalizeMeaning(cells.getOrNull(header.meaning).orEmpty())

            if (rawWord.isEmpty() && rawMeaning.isEmpty()) {
                skipped++
                continue
            }
            if (rawWord.isEmpty()) {
                failed++
                errors += "第 $lineNo 行缺少单词，已跳过该行"
                continue
            }
            if (rawMeaning.isEmpty()) {
                failed++
                errors += "第 $lineNo 行缺少释义，已跳过该行"
                continue
            }
            if (!isPlausibleWord(rawWord)) {
                failed++
                errors += "第 $lineNo 行的「$rawWord」不是合法的英文单词，已跳过该行"
                continue
            }
            if (!seen.add(rawWord.lowercase())) {
                skipped++
                errors += "重复的单词「$rawWord」已跳过"
                continue
            }

            entries += WordbookEntry(
                bookId = "",
                word = rawWord,
                meaning = rawMeaning,
                phonetic = cells.getOrNull(header.phonetic)?.trim().orEmpty(),
                pos = extractPos(rawMeaning),
                full = rawMeaning,
                category = cells.getOrNull(header.category)?.trim().orEmpty(),
                freq = cells.getOrNull(header.freq)?.trim()?.toIntOrNull() ?: 0,
                difficulty = 0 // 导入后由难度分档统一计算
            )
        }

        if (truncated) {
            errors += "词条超过上限 $MAX_ROWS 条，只导入了前 $MAX_ROWS 条"
        }
        if (entries.isEmpty() && errors.isEmpty()) {
            return ImportResult(
                bookName = fallbackName,
                format = format,
                fatalError = "没有解析出任何词条，请检查文件格式"
            )
        }

        return ImportResult(
            bookName = fallbackName,
            format = format,
            entries = assignDifficulty(entries),
            skippedCount = skipped,
            failedCount = failed,
            errors = errors
        )
    }

    /** 猜测首行是不是表头，并映射到各语义列的下标。 */
    private fun detectHeader(cells: List<String>): Header {
        if (cells.isEmpty()) return Header()
        var word = -1
        var phonetic = -1
        var meaning = -1
        var freq = -1
        var category = -1
        var example = -1
        cells.forEachIndexed { index, raw ->
            val cell = raw.trim().lowercase().removePrefix("\uFEFF")
            when (cell) {
                "word", "单词", "词汇", "英文", "term" -> if (word < 0) word = index
                "phonetic", "音标", "发音", "pronunciation" -> if (phonetic < 0) phonetic = index
                "meaning", "translation", "释义", "中文", "意思", "解释", "definition" ->
                    if (meaning < 0) meaning = index
                "freq", "frequency", "词频", "频率", "rank" -> if (freq < 0) freq = index
                "category", "tag", "分类", "标签", "级别", "书", "level" ->
                    if (category < 0) category = index
                "example", "sentence", "例句" -> if (example < 0) example = index
            }
        }
        return Header(word, phonetic, meaning, freq, category, example)
    }

    /** 拆行（兼容 CRLF / LF / CR）。 */
    private fun splitLines(content: String): List<String> =
        content.split('\n').map { it.trimEnd('\r') }

    /**
     * 拆单元格（支持双引号包裹与双写转义）。
     *
     * 自己写而不是用正则：词书里的释义常含逗号（「vt. 放弃，抛弃」），
     * 不处理引号就会把一行拆成好几列。
     */
    fun splitCells(line: String, delimiter: Char): List<String> {
        val cells = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    current.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    delimiter -> {
                        cells.add(current.toString())
                        current.setLength(0)
                    }
                    else -> current.append(c)
                }
            }
            i++
        }
        cells.add(current.toString())
        return cells
    }

    // =========================================================================
    // JSON
    // =========================================================================

    private fun parseJson(content: String, fallbackName: String): ImportResult {
        val root = runCatching { json.parseToJsonElement(content) }.getOrNull()
            ?: return ImportResult(
                bookName = fallbackName,
                format = ImportFormat.JSON,
                fatalError = "JSON 格式无法解析，请检查文件是否完整"
            )

        var bookName = fallbackName
        val array: JsonArray = when (root) {
            is JsonArray -> root
            is JsonObject -> {
                (root["name"] as? JsonPrimitive)?.contentOrNull?.let { bookName = it }
                val found = listOf("words", "entries", "data", "list", "items")
                    .firstNotNullOfOrNull { key -> root[key] as? JsonArray }
                found ?: return ImportResult(
                    bookName = bookName,
                    format = ImportFormat.JSON,
                    fatalError = "JSON 里没有找到词条数组（支持 words / entries / data / list / items 键）"
                )
            }
            else -> return ImportResult(
                bookName = bookName,
                format = ImportFormat.JSON,
                fatalError = "JSON 顶层既不是数组也不是对象"
            )
        }

        val entries = mutableListOf<WordbookEntry>()
        val errors = mutableListOf<String>()
        var skipped = 0
        var failed = 0
        val seen = mutableSetOf<String>()
        var truncated = false

        array.forEachIndexed { index, element ->
            if (entries.size >= MAX_ROWS) {
                truncated = true
                return@forEachIndexed
            }
            val item = element as? JsonObject
            if (item == null) {
                failed++
                errors += "第 ${index + 1} 条不是对象，已跳过"
                return@forEachIndexed
            }
            val rawWord = stringField(item, "word", "单词", "词汇", "term")
            val rawMeaning = normalizeMeaning(stringField(item, "meaning", "translation", "释义", "中文", "意思", "definition"))
            if (rawWord.isEmpty()) {
                failed++
                errors += "第 ${index + 1} 条缺少单词，已跳过"
                return@forEachIndexed
            }
            if (rawMeaning.isEmpty()) {
                failed++
                errors += "第 ${index + 1} 条缺少释义，已跳过"
                return@forEachIndexed
            }
            if (!isPlausibleWord(rawWord)) {
                failed++
                errors += "第 ${index + 1} 条的「$rawWord」不是合法的英文单词，已跳过"
                return@forEachIndexed
            }
            if (!seen.add(rawWord.lowercase())) {
                skipped++
                errors += "重复的单词「$rawWord」已跳过"
                return@forEachIndexed
            }
            entries += WordbookEntry(
                bookId = "",
                word = rawWord,
                meaning = rawMeaning,
                phonetic = stringField(item, "phonetic", "音标", "发音"),
                pos = extractPos(rawMeaning),
                full = stringField(item, "full").ifBlank { rawMeaning },
                category = stringField(item, "category", "tag", "分类", "标签"),
                freq = intField(item, "freq", "frequency", "词频", "频率"),
                difficulty = 0
            )
        }

        if (truncated) {
            errors += "词条超过上限 $MAX_ROWS 条，只导入了前 $MAX_ROWS 条"
        }
        if (entries.isEmpty() && errors.isEmpty()) {
            return ImportResult(
                bookName = bookName,
                format = ImportFormat.JSON,
                fatalError = "没有解析出任何词条，请检查文件是否完整"
            )
        }

        return ImportResult(
            bookName = bookName,
            format = ImportFormat.JSON,
            entries = assignDifficulty(entries),
            skippedCount = skipped,
            failedCount = failed,
            errors = errors
        )
    }

    private fun stringField(obj: JsonObject, vararg keys: String): String {
        for (key in keys) {
            val value = obj[key] ?: continue
            val primitive = value as? JsonPrimitive ?: continue
            if (primitive is JsonNull) continue
            val text = primitive.contentOrNull ?: continue
            if (text.isNotBlank()) return text.trim()
        }
        return ""
    }

    private fun intField(obj: JsonObject, vararg keys: String): Int {
        for (key in keys) {
            val value = obj[key] ?: continue
            val primitive = value as? JsonPrimitive ?: continue
            primitive.contentOrNull?.trim()?.toIntOrNull()?.let { return it }
        }
        return 0
    }

    // =========================================================================
    // 公共工具
    // =========================================================================

    /**
     * 词是否长得像英文单词。
     *
     * 只收 **ASCII 字母**：允许 `don't`、`well-known`、`word's` 这类
     * 带撇号与连字符的写法，但拒绝「释义串被当成了单词」这种明显错误。
     *
     * 为什么不用 [Char.isLetter]：Kotlin 的 `isLetter` 对中日韩汉字**也返回 true**，
     * 于是「放弃」这种被放错列的中文会被当成合法单词导进词书。
     */
    fun isPlausibleWord(word: String): Boolean {
        val trimmed = word.trim()
        if (trimmed.isEmpty() || trimmed.length > 64) return false
        if (trimmed.any { it.isDigit() }) return false
        val allowed = trimmed.all {
            it in 'a'..'z' || it in 'A'..'Z' || it == '\'' || it == '-' || it == '.' || it == ' '
        }
        if (!allowed) return false
        return trimmed.any { it in 'a'..'z' || it in 'A'..'Z' }
    }

    /**
     * 把释义里的「字面换行符」换成义项分隔符。
     *
     * ECDICT 的 CSV 里换行是**两个字符** `\n` 而不是真换行，
     * 直接导入会看到「n. 州, 状态\na. 国家的」这种带反斜杠的串。
     * 这里换成「；」，与本 App 的义项分隔规则一致（[com.mistakebook.wordbook.data.VocabRepository.splitSenses]）。
     */
    fun normalizeMeaning(meaning: String): String =
        meaning.replace("\\n", "；").replace("\\r", "").trim()

    /** 从释义里抠出词性前缀（`vt. 放弃` -> `vt.`）。 */
    fun extractPos(meaning: String): String {
        val trimmed = meaning.trim()
        if (trimmed.isEmpty()) return ""
        val end = trimmed.indexOfFirst { !it.isLetter() && it != '.' && it != '/' }
        if (end <= 0) return ""
        val head = trimmed.substring(0, end).trim()
        if (head.length !in 1..12) return ""
        if (!head.all { it.isLetter() || it == '.' || it == '/' }) return ""
        return head
    }

    /**
     * 按词频分档：没有词频数据时按**文件里的顺序**分档。
     *
     * 导入文件通常是按常用度排的，所以顺序就是「从易到难」的合理近似。
     * 有词频数据时，档位按词频序号的相对分位切三段。
     */
    fun assignDifficulty(entries: List<WordbookEntry>): List<WordbookEntry> {
        if (entries.isEmpty()) return entries
        val withFreq = entries.filter { it.freq > 0 }
        return if (withFreq.isNotEmpty() && withFreq.size >= entries.size / 2) {
            val sortedFreqs = withFreq.map { it.freq }.sorted()
            val last = sortedFreqs.size - 1
            val p1 = sortedFreqs[((sortedFreqs.size * 0.4).toInt()).coerceIn(0, last)]
            val p2 = sortedFreqs[((sortedFreqs.size * 0.75).toInt()).coerceIn(0, last)]
            entries.map { entry ->
                if (entry.freq <= 0) {
                    entry
                } else {
                    val level = when {
                        entry.freq <= p1 -> Difficulty.EASY
                        entry.freq <= p2 -> Difficulty.MEDIUM
                        else -> Difficulty.HARD
                    }
                    entry.copy(difficulty = level)
                }
            }
        } else {
            val easyCut = (entries.size * 0.4).toInt()
            val mediumCut = (entries.size * 0.75).toInt()
            entries.mapIndexed { index, entry ->
                val level = when {
                    index < easyCut -> Difficulty.EASY
                    index < mediumCut -> Difficulty.MEDIUM
                    else -> Difficulty.HARD
                }
                entry.copy(difficulty = level)
            }
        }
    }
}
