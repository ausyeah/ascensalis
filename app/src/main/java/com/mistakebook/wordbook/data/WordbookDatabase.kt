package com.mistakebook.wordbook.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

const val WORDBOOK_DB_VERSION = 3

@Database(
    entities = [
        WordProgress::class,
        WordStudyLog::class,
        WordbookBook::class,
        WordbookEntry::class
    ],
    version = WORDBOOK_DB_VERSION,
    exportSchema = true
)
abstract class WordbookDatabase : RoomDatabase() {

    abstract fun wordbookDao(): WordbookDao

    /**
     * 词书 / 词条与「按词书隔离」的进度查询。
     *
     * 与 [wordbookDao] 共用同一个 Room 实例——所以两边的写入互相可见，
     * 不存在「A 写了 B 读不到」的缓存不一致。
     */
    abstract fun wordbookBookDao(): WordbookBookDao

    companion object {
        const val DB_NAME = "wordbook_local.db"

        /**
         * v1 → v2：`word_progress` 增加 [WordProgress.isFavorite]（生词本手动收藏）。
         *
         * **必须写真正的 Migration，不能只靠 fallbackToDestructiveMigration**：
         * 后者会把整个库删掉重建——用户积累的学习进度、错词本、打卡流水
         * 全部清零。加列迁移只是 `ALTER TABLE ... ADD COLUMN ... DEFAULT 0`，
         * 一秒完成且无损。
         *
         * 注意**不加索引**：收藏词通常远少于全表，`observeFavorite()` 一次
         * 全表扫（几千行）完全够用；少一个索引就少一处 schema 差异，
         * 迁移面越小越不容易在国产 ROM 上翻车。
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE word_progress ADD COLUMN isFavorite INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        /**
         * v2 → v3：引入「词书（book）+ 词条（entry）」体系。
         *
         * ## 这一版改了什么
         *
         * 1. `word_progress` 主键从 `word` 变成复合主键 `(bookId, word)`——
         *    不同词书里同一个单词的进度不再互相覆盖。
         * 2. `word_study_log` 增加 `bookId` 列——打卡流水 / 热力图 / 连续天数
         *    按当前词书口径统计。
         * 3. 新增 `wordbook_book`（词书元信息）与 `wordbook_entry`（词条）两张表。
         *
         * ## 旧数据怎么办
         *
         * **一条都不丢**：旧 `word_progress` / `word_study_log` 的每一行都按
         * `bookId = 'builtin_kaoyan'`（原内置考研词书）迁入。
         *
         * 实现上用「建新表 → 拷数据 → 删旧表 → 改名」而不是
         * `ALTER TABLE ... ADD COLUMN`：改主键必须重建表，
         * `ALTER` 做不到。**绝不能开 fallbackToDestructiveMigration**——
         * 那会把用户的熟练度、错词本、打卡流水一次性清光且毫无提示。
         *
         * `word_study_log` 的 `id` 原样保留（AUTOINCREMENT 计数不重排），
         * 流水与进度的对应关系不会错位。
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // ---- 1. word_progress：复合主键 (bookId, word) ----
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `word_progress_v3` (
                        `bookId` TEXT NOT NULL,
                        `word` TEXT NOT NULL,
                        `level` INTEGER NOT NULL,
                        `reps` INTEGER NOT NULL,
                        `lapses` INTEGER NOT NULL,
                        `correctCount` INTEGER NOT NULL,
                        `wrongCount` INTEGER NOT NULL,
                        `isMastered` INTEGER NOT NULL,
                        `isFavorite` INTEGER NOT NULL,
                        `isWrongBook` INTEGER NOT NULL,
                        `everWrong` INTEGER NOT NULL,
                        `lastAnsweredAt` INTEGER NOT NULL,
                        `nextReviewAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`bookId`, `word`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `word_progress_v3` (
                        `bookId`, `word`, `level`, `reps`, `lapses`,
                        `correctCount`, `wrongCount`, `isMastered`, `isFavorite`,
                        `isWrongBook`, `everWrong`, `lastAnsweredAt`,
                        `nextReviewAt`, `updatedAt`
                    )
                    SELECT '${BuiltinBooks.LEGACY_DEFAULT}', `word`, `level`, `reps`, `lapses`,
                        `correctCount`, `wrongCount`, `isMastered`, `isFavorite`,
                        `isWrongBook`, `everWrong`, `lastAnsweredAt`,
                        `nextReviewAt`, `updatedAt`
                    FROM `word_progress`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `word_progress`")
                db.execSQL("ALTER TABLE `word_progress_v3` RENAME TO `word_progress`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_word_progress_bookId` ON `word_progress` (`bookId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_word_progress_level` ON `word_progress` (`level`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_word_progress_isWrongBook` ON `word_progress` (`isWrongBook`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_word_progress_isMastered` ON `word_progress` (`isMastered`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_word_progress_everWrong` ON `word_progress` (`everWrong`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_word_progress_updatedAt` ON `word_progress` (`updatedAt`)"
                )

                // ---- 2. word_study_log：增加 bookId ----
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `word_study_log_v3` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `word` TEXT NOT NULL,
                        `isCorrect` INTEGER NOT NULL,
                        `studyMode` TEXT NOT NULL,
                        `answeredAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `word_study_log_v3` (
                        `id`, `bookId`, `word`, `isCorrect`, `studyMode`, `answeredAt`
                    )
                    SELECT `id`, '${BuiltinBooks.LEGACY_DEFAULT}', `word`, `isCorrect`, `studyMode`, `answeredAt`
                    FROM `word_study_log`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `word_study_log`")
                db.execSQL("ALTER TABLE `word_study_log_v3` RENAME TO `word_study_log`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_word_study_log_answeredAt` ON `word_study_log` (`answeredAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_word_study_log_word` ON `word_study_log` (`word`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_word_study_log_bookId` ON `word_study_log` (`bookId`)"
                )

                // ---- 3. 新表：词书与词条 ----
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `wordbook_book` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `sourceUrl` TEXT NOT NULL,
                        `license` TEXT NOT NULL,
                        `isBuiltIn` INTEGER NOT NULL,
                        `entryCount` INTEGER NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wordbook_book_isBuiltIn` ON `wordbook_book` (`isBuiltIn`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wordbook_book_sortOrder` ON `wordbook_book` (`sortOrder`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `wordbook_entry` (
                        `bookId` TEXT NOT NULL,
                        `word` TEXT NOT NULL,
                        `meaning` TEXT NOT NULL,
                        `phonetic` TEXT NOT NULL,
                        `pos` TEXT NOT NULL,
                        `full` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `freq` INTEGER NOT NULL,
                        `difficulty` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`bookId`, `word`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wordbook_entry_bookId` ON `wordbook_entry` (`bookId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wordbook_entry_category` ON `wordbook_entry` (`category`)"
                )
            }
        }

        fun build(context: Context): WordbookDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                WordbookDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                // 不开 fallbackToDestructiveMigration（v0.0.60，与主库「宁崩不丢」对齐）：
                // 旧注释称它是「保底」，实际是**静默清空**——将来升 v3 忘写迁移时，
                // 用户的学习进度、错词本、打卡流水会被整体删除且无任何提示。
                // 崩溃（CI / 崩溃上报能看见）远好过无声丢数据。
                .build()
    }
}
