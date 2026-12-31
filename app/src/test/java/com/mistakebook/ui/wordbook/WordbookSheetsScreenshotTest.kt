package com.mistakebook.ui.wordbook

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.detectEnvironment
import com.mistakebook.ui.theme.MistakeBookTheme
import com.mistakebook.wordbook.data.BuiltinBooks
import com.mistakebook.wordbook.data.Difficulty
import com.mistakebook.wordbook.data.ScopePreset
import com.mistakebook.wordbook.data.WordScope
import com.mistakebook.wordbook.data.WordbookBook
import org.junit.Rule
import org.junit.Test

/**
 * 词书选择与选词范围两个新界面的截图基线。
 *
 * ## 为什么渲染「内容」而不是「弹层」
 *
 * ModalBottomSheet 跑在独立的窗口里，Paparazzi 只拍主窗口，拍不到弹层。
 * 所以两个界面的内容被拆成了 `WordbookBookContent` / `WordbookScopeContent`
 * 两个可直接渲染的 Composable（弹层只是它们的壳），这里渲染内容。
 *
 * 覆盖两种屏宽：PIXEL_5（411dp）与 320dp 的窄屏，
 * 窄屏重点看分类 chips 与字母 chips 有没有被压成「一字一行」。
 */
class WordbookSheetsScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        environment = detectEnvironment().copy(compileSdkVersion = 34)
    )

    private val books = listOf(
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
        ),
        WordbookBook(
            id = "user_1",
            name = "我的考研核心词（自建）",
            source = "用户导入",
            license = "用户自有数据",
            isBuiltIn = false,
            entryCount = 320,
            sortOrder = 100
        )
    )

    @Composable
    private fun Narrow(width: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            Box(modifier = Modifier.padding(horizontal = 0.dp)) { content() }
        }
    }

    @Test
    fun bookList_defaultWidth() {
        paparazzi.snapshot(name = "wordbook-book-list") {
            MistakeBookTheme {
                WordbookBookContent(
                    books = books,
                    currentBookId = BuiltinBooks.KAOYAN,
                    onSelectBook = { },
                    onImportClick = { },
                    onDeleteBook = { }
                )
            }
        }
    }

    @Test
    fun scope_defaultWidth() {
        paparazzi.snapshot(name = "wordbook-scope") {
            MistakeBookTheme {
                WordbookScopeContent(
                    scope = WordScope(
                        bookId = BuiltinBooks.KAOYAN,
                        preset = ScopePreset.UNMASTERED,
                        letters = setOf("a", "b", "c"),
                        categories = setOf("cet4", "cet6", "ky"),
                        difficulties = setOf(Difficulty.EASY, Difficulty.MEDIUM),
                        excludeWords = setOf("abandon")
                    ),
                    categories = listOf("zk", "gk", "cet4", "cet6", "ky", "toefl", "ielts", "gre"),
                    selectedCount = 1832,
                    manualMode = 0,
                    query = "",
                    searchResults = emptyList(),
                    onManualModeChange = { },
                    onQueryChange = { },
                    onReset = { },
                    onApply = { }
                )
            }
        }
    }

    @Test
    fun scope_narrowWidth() {
        paparazzi.snapshot(name = "wordbook-scope-narrow") {
            MistakeBookTheme {
                Narrow(320.dp) {
                    WordbookScopeContent(
                        scope = WordScope(
                            bookId = BuiltinBooks.KAOYAN,
                            preset = ScopePreset.ALL,
                            letters = setOf("a", "b"),
                            categories = setOf("cet4"),
                            difficulties = setOf(Difficulty.EASY)
                        ),
                        categories = listOf("zk", "gk", "cet4", "cet6", "ky"),
                        selectedCount = 120,
                        manualMode = 0,
                        query = "",
                        searchResults = emptyList(),
                        onManualModeChange = { },
                        onQueryChange = { },
                        onReset = { },
                        onApply = { }
                    )
                }
            }
        }
    }

    /**
     * 难度区 + 手动勾选区。
     *
     * 弹层主体是 LazyColumn，这两段在首屏之外，截图工具拍主窗口时看不到。
     * 这里单独渲染它们，目检难度 chips、搜索框与勾选列表有没有溢出或遮挡。
     */
    @Test
    fun scope_manualAndDifficultySections() {
        paparazzi.snapshot(name = "wordbook-scope-manual") {
            MistakeBookTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    ScopeDifficultySection(
                        scope = WordScope(
                            bookId = BuiltinBooks.KAOYAN,
                            difficulties = setOf(Difficulty.EASY, Difficulty.MEDIUM)
                        ),
                        onChange = { }
                    )
                    ScopeManualSection(
                        scope = WordScope(
                            bookId = BuiltinBooks.KAOYAN,
                            includeWords = setOf("abandon")
                        ),
                        manualMode = 1,
                        query = "ab",
                        searchResults = listOf(
                            "abandon",
                            "abnormal",
                            "abolish",
                            "absorb",
                            "abstract",
                            "absurd",
                            "abundant",
                            "accelerate",
                            "accessible",
                            "accommodate"
                        ),
                        onChange = { _, _, _ -> }
                    )
                }
            }
        }
    }
}
