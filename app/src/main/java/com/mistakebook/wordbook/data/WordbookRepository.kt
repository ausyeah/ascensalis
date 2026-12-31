package com.mistakebook.wordbook.data

import android.content.Context
import android.util.Log
import com.mistakebook.wordbook.algo.ScopeCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.InputStreamReader

/**
 * 一本词书的完整内容（内存形态）。
 *
 * 抽词、干扰项、检索都用同一份数据，
 * 所以内置词书与用户导入词书在下游看来没有区别。
 */
data class BookContent(
    /** 词书 id。 */
    val bookId: String,
    /** 词条（含分类 / 词频 / 难度，供选词范围过滤）。 */
    val entries: List<WordbookEntry>,
    /** 词根簇索引（内置考研词书有；其余词书为空）。 */
    val clusters: Map<String, List<String>> = emptyMap(),
    /** 同义组（内置考研词书有）。 */
    val synGroups: List<List<String>> = emptyList(),
    /** 按词性分桶（所有词书都会算）。 */
    val byPos: Map<String, List<String>> = emptyMap()
) {
    /** 词条转成内存词（给抽词与检索用）。 */
    val words: List<Word> by lazy {
        entries.map { entry ->
            Word(
                word = entry.word,
                meaning = entry.meaning,
                pos = entry.pos,
                full = entry.full.ifBlank { entry.meaning },
                phonetic = entry.phonetic
            )
        }
    }

    /** 取词范围用的候选词。 */
    val candidates: List<ScopeCandidate> by lazy {
        entries.map { entry ->
            ScopeCandidate(
                word = entry.word,
                category = entry.category,
                difficulty = entry.difficulty,
                freq = entry.freq
            )
        }
    }
}

/**
 * 词书仓储：词书清单、当前词书、词书内容的装载与导入。
 *
 * ## 内置词书与用户词书的关系
 *
 * - 内置词书的词条在 assets 里（不进 Room），省 APK 之外的重复存储；
 * - 用户导入词书的词条在 Room 里（wordbook_entry 表）；
 * - 两者在内存里统一成 [BookContent]，下游（抽词 / 检索 / 干扰项）完全不区分。
 *
 * ## 学习进度不在这里
 *
 * 进度由 word_progress 表按 (bookId, word) 存，
 * 内置与导入词书共用同一套遗忘曲线与错词本口径。
 */
class WordbookRepository(
    private val context: Context,
    private val prefs: WordbookPrefs = WordbookPrefs(context),
    /**
     * 词书 DAO 的提供者。
     *
     * 用 lambda 而不是直接持有 DAO 实例：App 的备份 / 恢复流程会
     * 关掉再重开单词库（[com.mistakebook.di.AppContainer.closeWordbookDatabase]
     * / [com.mistakebook.di.AppContainer.reopenWordbookDatabase]），
     * 持有旧实例会在重开后拿到一个已关闭的库。每次调用现取，
     * 拿到的永远是当前那个实例。
     */
    private val bookDaoProvider: () -> WordbookBookDao
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** 词书 / 词条与按词书隔离的进度查询。 */
    private val bookDao: WordbookBookDao get() = bookDaoProvider()

    /** 全部词书（内置在前）。 */
    fun observeBooks(): Flow<List<WordbookBook>> = bookDao.observeBooks()

    /** 当前词书 id。 */
    val currentBookId: String get() = prefs.currentBookId

    /** 切换当前词书。 */
    fun setCurrentBook(bookId: String) {
        prefs.currentBookId = bookId
    }

    /** 取某本词书的选词范围；没有存过就是全范围。 */
    fun scopeOf(bookId: String): WordScope = prefs.scopeOf(bookId)

    /** 存某本词书的选词范围。 */
    fun saveScope(scope: WordScope) = prefs.saveScope(scope)

    /** 恢复某本词书的全范围。 */
    fun resetScope(bookId: String) = prefs.resetScope(bookId)

    /**
     * 首次启动时把内置词书写进 wordbook_book 表。
     *
     * 词书清单放 Room 而不是硬编码，是为了用户导入的词书和内置词书
     * 在列表里是同一类东西——列表、排序、当前项都走同一套逻辑。
     */
    suspend fun ensureSeeded() = withContext(Dispatchers.IO) {
        val existing = bookDao.observeBooksOnce()
        val known = existing.map { it.id }.toSet()
        val toInsert = builtinBooks().filter { it.id !in known }
        if (toInsert.isNotEmpty()) bookDao.upsertBooks(toInsert)
    }

    /** 内置词书清单。 */
    fun builtinBooks(): List<WordbookBook> = listOf(
        WordbookBook(
            id = BuiltinBooks.KAOYAN,
            name = "考研核心词",
            source = "内置",
            sourceUrl = "https://github.com/3056810551/2027-kaoyan-english-redbook-json",
            license = "MIT",
            isBuiltIn = true,
            entryCount = 4356,
            sortOrder = 0
        ),
        WordbookBook(
            id = BuiltinBooks.CET46,
            name = "四六级高频词",
            source = "ECDICT（skywind3000/ECDICT）",
            sourceUrl = "https://github.com/skywind3000/ECDICT",
            license = "MIT",
            isBuiltIn = true,
            entryCount = 1200,
            sortOrder = 1
        ),
        WordbookBook(
            id = BuiltinBooks.BASIC,
            name = "初中核心词",
            source = "ECDICT（skywind3000/ECDICT）",
            sourceUrl = "https://github.com/skywind3000/ECDICT",
            license = "MIT",
            isBuiltIn = true,
            entryCount = 1200,
            sortOrder = 2
        )
    )

    /**
     * 装载某本词书的内容。
     *
     * 内置词书走 assets，用户词书走 Room。
     * 词书 id 不认识时返回空内容（界面据此提示「词书不见了」）。
     */
    suspend fun loadBook(bookId: String): BookContent = withContext(Dispatchers.IO) {
        when (bookId) {
            BuiltinBooks.KAOYAN -> loadKaoyanBook()
            BuiltinBooks.CET46 -> loadAssetBook(BuiltinBooks.CET46, "wordbook-cet46.json")
            BuiltinBooks.BASIC -> loadAssetBook(BuiltinBooks.BASIC, "wordbook-basic.json")
            else -> loadUserBook(bookId)
        }
    }

    /**
     * 导入用户词书。
     *
     * 词条与词书元信息一起写库；[ImportResult] 里的统计与错误直接反馈给用户。
     * 导入失败（致命错误）时不写库，不留半截数据。
     */
    suspend fun importBook(result: ImportResult): WordbookBook? = withContext(Dispatchers.IO) {
        if (result.isFatal || result.entries.isEmpty()) return@withContext null
        val bookId = "user_${System.currentTimeMillis()}"
        val entries = result.entries.map { it.copy(bookId = bookId) }
        bookDao.upsertBook(
            WordbookBook(
                id = bookId,
                name = result.bookName,
                source = "用户导入",
                sourceUrl = "",
                license = "用户自有数据",
                isBuiltIn = false,
                entryCount = entries.size,
                sortOrder = 100
            )
        )
        bookDao.upsertEntries(entries)
        bookDao.getBook(bookId)
    }

    /** 删除用户词书（含词条与进度）。内置词书删不掉。 */
    suspend fun deleteBook(bookId: String): Boolean = withContext(Dispatchers.IO) {
        val book = bookDao.getBook(bookId) ?: return@withContext false
        if (book.isBuiltIn) return@withContext false
        bookDao.deleteUserBookFully(bookId)
        prefs.forgetBook(bookId)
        if (prefs.currentBookId == bookId) {
            prefs.currentBookId = BuiltinBooks.LEGACY_DEFAULT
        }
        true
    }

    // =========================================================================
    // 内置词书装载
    // =========================================================================

    /**
     * 考研核心词：词条来自 vocab.json，分类来自 wordbook-kaoyan-tags.json。
     *
     * ## 词频与难度从哪来
     *
     * 红宝书的 4356 个必考词本身就是按常用度从高到低排的，
     * 所以词频序号直接取词在列表里的位次（1 = 最常见），
     * 难度按位次分三段——不需要额外存任何数据。
     */
    private suspend fun loadKaoyanBook(): BookContent {
        val vocabFile = readAsset<VocabFile>("vocab.json")
            ?: return BookContent(BuiltinBooks.KAOYAN, emptyList())
        val indexFile = readAsset<VocabIndexFile>("vocab-index.json")
        val tagFile = readAsset<WordbookAssetFile>("wordbook-kaoyan-tags.json")

        val tagNames = tagFile?.tagNames.orEmpty()
        val tagMap = tagFile?.tagMap.orEmpty()

        val total = vocabFile.words.size
        val entries = vocabFile.words.mapIndexed { index, word ->
            WordbookEntry(
                bookId = BuiltinBooks.KAOYAN,
                word = word.word,
                meaning = word.meaning,
                pos = word.pos,
                full = word.full.ifBlank { word.meaning },
                category = decodeTags(tagMap[word.word], tagNames),
                freq = index + 1,
                difficulty = difficultyOfBand(index, total)
            )
        }

        return BookContent(
            bookId = BuiltinBooks.KAOYAN,
            entries = entries,
            clusters = indexFile?.clusters.orEmpty(),
            synGroups = indexFile?.synGroups.orEmpty(),
            byPos = indexFile?.byPos.orEmpty()
        )
    }

    /** 紧凑格式的内置词书（四六级 / 初中）。 */
    private suspend fun loadAssetBook(bookId: String, assetName: String): BookContent {
        val file = readAsset<WordbookAssetFile>(assetName)
            ?: return BookContent(bookId, emptyList())
        val entries = file.words.mapNotNull { row ->
            val w = row.getOrNull(0)?.trim().orEmpty()
            val meaning = row.getOrNull(1)?.trim().orEmpty()
            if (w.isEmpty() || meaning.isEmpty()) return@mapNotNull null
            WordbookEntry(
                bookId = bookId,
                word = w,
                meaning = meaning,
                pos = row.getOrNull(2)?.trim().orEmpty(),
                full = meaning,
                category = row.getOrNull(3)?.trim().orEmpty(),
                freq = row.getOrNull(4)?.trim()?.toIntOrNull() ?: 0,
                difficulty = row.getOrNull(5)?.trim()?.toIntOrNull() ?: Difficulty.EASY
            )
        }
        return BookContent(
            bookId = bookId,
            entries = entries,
            byPos = buildByPos(entries)
        )
    }

    /** 用户导入的词书：词条在 Room 里。 */
    private suspend fun loadUserBook(bookId: String): BookContent {
        val entries = bookDao.getEntries(bookId)
        return BookContent(
            bookId = bookId,
            entries = entries,
            byPos = buildByPos(entries)
        )
    }

    // =========================================================================
    // 工具
    // =========================================================================

    /** 读 assets 里的 JSON 文件。 */
    private inline fun <reified T> readAsset(name: String): T? = runCatching {
        context.assets.open(name).use { inputStream ->
            InputStreamReader(inputStream, Charsets.UTF_8).use { reader ->
                json.decodeFromString<T>(reader.readText())
            }
        }
    }.onFailure {
        Log.e("WordbookRepository", "加载词书资源 $name 失败", it)
    }.getOrNull()

    /** 把标签位掩码解成竖线分隔的标签串。 */
    private fun decodeTags(mask: Int?, tagNames: List<String>): String {
        if (mask == null || mask == 0 || tagNames.isEmpty()) return ""
        val tags = mutableListOf<String>()
        tagNames.forEachIndexed { index, name ->
            if (mask and (1 shl index) != 0) tags.add(name)
        }
        return tags.joinToString("|")
    }

    /** 按位次分难度档位：前 40% 易、中间 35% 中、其余难。 */
    private fun difficultyOfBand(index: Int, total: Int): Int {
        if (total <= 0) return Difficulty.EASY
        val easyCut = (total * 0.4).toInt()
        val mediumCut = (total * 0.75).toInt()
        return when {
            index < easyCut -> Difficulty.EASY
            index < mediumCut -> Difficulty.MEDIUM
            else -> Difficulty.HARD
        }
    }

    /** 按词性分桶（给干扰项挑选用）。 */
    private fun buildByPos(entries: List<WordbookEntry>): Map<String, List<String>> {
        val buckets = mutableMapOf<String, MutableList<String>>()
        entries.forEach { entry ->
            val pos = entry.pos.ifBlank { entry.meaning }
            pos.split('/', '／', ' ')
                .map { it.trim().removeSuffix(".") }
                .filter { it.isNotBlank() && it.all { ch -> ch.isLetter() } }
                .forEach { tag -> buckets.getOrPut(tag) { mutableListOf() }.add(entry.word) }
        }
        return buckets
    }
}
