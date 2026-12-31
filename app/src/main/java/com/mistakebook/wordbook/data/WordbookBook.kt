package com.mistakebook.wordbook.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 词书（book）。
 *
 * ## 为什么要有「词书」这一层
 *
 * 此前只有一个词库（内置 4356 考研词），词条、进度、统计全部写死在一张表里。
 * 用户要「换一本词书」「只背某一段」「自己导入词书」时，只能改代码。
 *
 * 现在把「词条」从「进度」里拆出来：**词书**是元信息（名字、来源、词数），
 * **词条**是具体单词。内置词书与用户导入词书共用同一套
 * 学习进度、遗忘曲线、错词本 / 生词本 / 熟词本口径——
 * 差异只体现在「当前词书」这一个指针上，进度靠 `bookId` 隔离。
 *
 * @see WordbookEntry 词条
 * @see WordProgress 学习进度（按 `bookId` + `word` 复合主键隔离）
 */
@Entity(
    tableName = "wordbook_book",
    indices = [Index("isBuiltIn"), Index("sortOrder")]
)
data class WordbookBook(
    /** 词书 id：内置词书用固定常量，用户导入词书用 `user_` + 随机后缀。 */
    @PrimaryKey
    val id: String,

    /** 展示名（中文）。 */
    val name: String,

    /** 来源描述，例如「内置」「用户导入」。 */
    val source: String = "",

    /** 数据来源链接（内置词书填上游仓库；导入词书可空）。 */
    val sourceUrl: String = "",

    /** 数据许可证（内置词书必填，见 THIRD_PARTY_LICENSES.md）。 */
    val license: String = "",

    /** 内置词书不可删除。 */
    val isBuiltIn: Boolean = false,

    /** 词条数（冗余计数，避免列表每行都去 count）。 */
    val entryCount: Int = 0,

    /** 排序权重，越小越靠前。 */
    val sortOrder: Int = 0,

    /** 创建时间（毫秒）。 */
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * 词条（entry）：一本词书里的一个单词。
 *
 * 内置词书的词条在 assets 里（不占 Room 空间，避免 APK 之外再存一份），
 * 用户导入的词条存在 Room 里。两种来源的词条在内存里归一成同一个形状。
 *
 * @see WordbookBook 词书
 */
@Entity(
    tableName = "wordbook_entry",
    primaryKeys = ["bookId", "word"],
    indices = [Index("bookId"), Index("category")]
)
data class WordbookEntry(
    /** 所属词书 id。 */
    val bookId: String,

    /** 单词本身（主键的一部分，大小写敏感按原样存）。 */
    val word: String,

    /** 中文释义（四选一用的短释义）。 */
    val meaning: String,

    /** 音标，可空。 */
    val phonetic: String = "",

    /** 词性，如 `vt. / n.`。 */
    val pos: String = "",

    /** 完整释义（卡片模式用），空则回落到 [meaning]。 */
    val full: String = "",

    /** 分类 / 标签，多个用 `|` 分隔（如 `CET4|CET6`）。 */
    val category: String = "",

    /** 词频序号：数值越小越常见，0 = 无词频数据。 */
    val freq: Int = 0,

    /** 难度档位：1 易 / 2 中 / 3 难。 */
    val difficulty: Int = DIFFICULTY_EASY,

    /** 入库时间（毫秒）。 */
    val createdAt: Long = System.currentTimeMillis()
)

/** 难度档位常量。 */
object Difficulty {
    const val EASY = 1
    const val MEDIUM = 2
    const val HARD = 3
}

const val DIFFICULTY_EASY = Difficulty.EASY
const val DIFFICULTY_MEDIUM = Difficulty.MEDIUM
const val DIFFICULTY_HARD = Difficulty.HARD

/**
 * 内置词书 id 常量。
 *
 * **`builtin_kaoyan` 同时是「历史进度归属」的默认值**：v2 → v3 迁移把旧
 * `word_progress` / `word_study_log` 的全部行都归到这本词书下，
 * 这样升级用户的熟练度、错词本、打卡流水一个都不会丢。
 */
object BuiltinBooks {
    const val KAOYAN = "builtin_kaoyan"
    const val CET46 = "builtin_cet46"
    const val BASIC = "builtin_basic"

    /** 全部内置词书 id。 */
    val ALL = listOf(KAOYAN, CET46, BASIC)

    /** 升级时旧进度归属的词书。 */
    const val LEGACY_DEFAULT = KAOYAN
}
