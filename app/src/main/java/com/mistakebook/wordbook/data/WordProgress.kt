package com.mistakebook.wordbook.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 单词学习进度实体。
 *
 * 记录每个单词在当前设备上的掌握度、错题本状态、连对次数等。
 *
 * ## 为什么主键是 (bookId, word)
 *
 * 词书可替换后，同一个单词可能同时出现在多本词书里（「abandon」既在考研词书
 * 也在四六级词书）。若主键仍只有 `word`，两本词书的进度会互相覆盖——
 * 用户在四六级词书里背熟一个词，切回考研词书发现它也「已掌握」，
 * 考研词书等于凭空少了一个词。复合主键把两者的进度彻底隔开，
 * 内置词书与导入词书互不污染，又共用同一套遗忘曲线 / 错词本 / 熟词本口径。
 *
 * v2 → v3 迁移：旧表只有 `word` 主键，全部行的 `bookId` 置为
 * [BuiltinBooks.LEGACY_DEFAULT]（原内置考研词书），用户的既有进度不丢。
 */
@Entity(
    tableName = "word_progress",
    primaryKeys = ["bookId", "word"],
    indices = [
        Index("bookId"),
        Index("level"),
        Index("isWrongBook"),
        Index("isMastered"),
        Index("everWrong"),
        Index("updatedAt")
    ]
)
data class WordProgress(
    val word: String,

    /** 掌握等级：0: 未学/生词, 1: 模糊/轻度, 2: 认识/熟练, 3: 掌握/精通 */
    val level: Int = 0,

    /** 连续答对次数（在错题本中连对 [com.mistakebook.wordbook.algo.WordbookRules.GRADUATION_REPS] 次即可毕业出库） */
    val reps: Int = 0,

    /** 答错遗忘次数 */
    val lapses: Int = 0,

    /** 累计答对总次数 */
    val correctCount: Int = 0,

    /** 累计答错总次数 */
    val wrongCount: Int = 0,

    /** 是否标记为熟词（☆）。标记为熟词后不再参与日常刷题练习。 */
    val isMastered: Boolean = false,

    /**
     * 是否收藏进「生词本」（手动，书签图标）。
     *
     * 与错题本的关系：错题本是**自动**的（答错进库、连对毕业），
     * 生词本是**手动**的——用户在词库检索或刷题时看到想重点关照的词，
     * 主动收进来。两者互不影响：收藏的词答错了照样进错题本，
     * 错词本毕业的词取消收藏也不回错题本。
     *
     * 抽词不避开收藏词：生词本的目的是「多练」，避开就失去意义了。
     */
    val isFavorite: Boolean = false,

    /** 是否在错词本中。答错时自动进错题本，连对 2 次或手动移除后出库。 */
    val isWrongBook: Boolean = false,

    /** 是否曾经答错。用于曾错本防遗忘归档。 */
    val everWrong: Boolean = false,

    /** 上次作答时间戳（毫秒） */
    val lastAnsweredAt: Long = 0L,

    /** 下次到期复习时间戳（毫秒） */
    val nextReviewAt: Long = 0L,

    /** 记录更新时间戳（毫秒） */
    val updatedAt: Long = System.currentTimeMillis(),

    /**
     * 所属词书 id。
     *
     * 与 [word] 共同构成复合主键，是「内置词书与导入词书进度互不污染」的落点。
     *
     * ## 为什么排在构造参数的最后
     *
     * v3 之前这个实体的第一个构造参数是 [word]，外部代码
     * （含既有单测里的手写实体）按位置传参：`WordProgress("abandon", level = 2)`。
     * 把 bookId 插到中间会让这类调用**静默错位**（第一个参数被当成 bookId），
     * 所以新字段一律追加到末尾，带默认值——
     * 不写 bookId 的老代码默认落到 [BuiltinBooks.LEGACY_DEFAULT]（原内置考研词书），
     * 与 v2 → v3 迁移的历史数据归到同一本词书，口径一致。
     */
    val bookId: String = BuiltinBooks.LEGACY_DEFAULT
)

/**
 * 每日打卡与作答流水记录。用于统计近 7 天学习量与正确率。
 */
@Entity(
    tableName = "word_study_log",
    indices = [
        Index("answeredAt"),
        Index("word"),
        Index("bookId")
    ]
)
data class WordStudyLog(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val word: String,
    val isCorrect: Boolean,
    val studyMode: String, // "quiz" or "card"
    val answeredAt: Long = System.currentTimeMillis(),
    /**
     * 所属词书 id：统计与热力图按当前词书口径计算。
     *
     * 同样追加在末尾——保持 v3 之前的位置参数顺序不变，
     * 默认落到 [BuiltinBooks.LEGACY_DEFAULT]（原内置考研词书）。
     */
    val bookId: String = BuiltinBooks.LEGACY_DEFAULT
)
