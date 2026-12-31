package com.mistakebook.wordbook.data

import android.content.Context
import kotlinx.serialization.json.Json

/**
 * 背单词的本地偏好：当前词书 + 每本词书的选词范围。
 *
## 为什么自己开一个 SharedPreferences

 * 现有 [com.mistakebook.data.prefs.SettingsStore] 管的是 App 级设置，
 * 而「当前词书」「选词范围」是**词书自己的**状态——换一本词书，
 * 范围就该跟着换（每本词书各存各的范围）。
 * 塞进全局设置里会让「切换词书」与「切换范围」两个动作互相覆盖。
 *
 * 范围配置用 JSON 存（kotlinx.serialization）：字段会随功能演进，
 * 加一个筛选维度不该把老用户的配置整条丢掉。
 */
class WordbookPrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * 当前词书 id。
     *
     * 读不到（首次启动 / 数据被清）时回落到内置考研词书——
     * 那是升级前的默认词书，老用户的学习进度都归在它名下。
     */
    var currentBookId: String
        get() = prefs.getString(KEY_CURRENT_BOOK, null) ?: BuiltinBooks.LEGACY_DEFAULT
        set(value) = prefs.edit().putString(KEY_CURRENT_BOOK, value).apply()

    /** 取某本词书的选词范围；没有存过就是全范围。 */
    fun scopeOf(bookId: String): WordScope {
        val raw = prefs.getString(scopeKey(bookId), null) ?: return WordScope.defaultFor(bookId)
        return runCatching { json.decodeFromString<WordScope>(raw) }
            .getOrElse { WordScope.defaultFor(bookId) }
    }

    /** 存某本词书的选词范围。 */
    fun saveScope(scope: WordScope) {
        val raw = runCatching { json.encodeToString(WordScope.serializer(), scope) }.getOrNull() ?: return
        prefs.edit().putString(scopeKey(scope.bookId), raw).apply()
    }

    /** 恢复某本词书的全范围。 */
    fun resetScope(bookId: String) {
        prefs.edit().remove(scopeKey(bookId)).apply()
    }

    /** 删掉用户词书时，连它的范围配置一起清掉。 */
    fun forgetBook(bookId: String) {
        resetScope(bookId)
    }

    private fun scopeKey(bookId: String) = "$KEY_SCOPE_PREFIX$bookId"

    private companion object {
        const val PREFS_NAME = "wordbook_prefs"
        const val KEY_CURRENT_BOOK = "current_book_id"
        const val KEY_SCOPE_PREFIX = "scope_"
    }
}
