package com.mistakebook.wordbook.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「词书切换入口迁入学习统计 + 背单词沉浸模式」的源码契约测试。
 *
 * 纯逻辑（字号倍率 / 题干上限 / 选项占位）的数值断言在
 * [WordHeadlineSizeTest]；这里钉住界面入口位置与不可回退的约束：
 * - 词书 / 选词范围入口在学习统计页，设置页不再留重复的「当前词书」；
 * - 背单词页没有词书信息条与切换入口；
 * - 沉浸模式按钮在收藏左侧紧邻，退出按钮复用同一位置与图标切换；
 * - 文案走 strings.xml，不引入硬编码中文。
 */
class WordbookImmersiveContractTest {

    private fun sourceOf(relative: String): String {
        val candidates = listOf(
            File("src/main/java/com/mistakebook/$relative"),
            File("app/src/main/java/com/mistakebook/$relative")
        )
        return candidates.firstOrNull { it.exists() }?.readText()
            ?: error("找不到 $relative")
    }

    private fun stringsXml(): String {
        val candidates = listOf(
            File("src/main/res/values/strings.xml"),
            File("app/src/main/res/values/strings.xml")
        )
        return candidates.firstOrNull { it.exists() }?.readText()
            ?: error("找不到 strings.xml")
    }

    @Test
    fun `背单词主页面不再有词书信息条与切换入口`() {
        val screen = sourceOf("wordbook/ui/WordbookScreen.kt")
        assertFalse("WordbookScreen 不应再包含 WordbookBookBar", screen.contains("WordbookBookBar"))
        assertFalse("WordbookScreen 不应再引用 wordbook_book_bar", screen.contains("wordbook_book_bar"))
        assertFalse("WordbookScreen 不应再引用 wordbook_scope_bar", screen.contains("wordbook_scope_bar"))
        assertTrue("WordbookScreen 仍负责打开词书弹层", screen.contains("WordbookBookSheet("))
        assertTrue("WordbookScreen 仍负责打开选词范围弹层", screen.contains("WordbookScopeSheet("))
    }

    @Test
    fun `设置页学习分组不再保留当前词书入口`() {
        val settings = sourceOf("ui/settings/SettingsIntegrationSections.kt")
        assertFalse(settings.contains("wordbook_settings_book_title"))
        assertFalse(settings.contains("wordbook_settings_book_desc"))
        assertFalse(settings.contains("WordbookBookPickerDialog"))
        val viewModel = sourceOf("ui/settings/SettingsViewModel.kt")
        assertFalse(viewModel.contains("switchWordbook"))
        assertFalse(viewModel.contains("wordbookBooks"))
    }

    @Test
    fun `学习统计页包含当前词书与选词范围入口`() {
        val stats = sourceOf("wordbook/ui/WordbookStatsView.kt")
        assertTrue(stats.contains("onOpenBooks"))
        assertTrue(stats.contains("onOpenScope"))
        assertTrue(stats.contains("wordbook_stats_book_title"))
        assertTrue(stats.contains("wordbook_stats_book_switch"))
        assertTrue(stats.contains("wordbook_scope_title"))
        assertTrue(stats.contains("scopeSummaryOf"))
    }

    @Test
    fun `沉浸模式状态来自 Compose 且门户顶栏随之隐藏`() {
        val screen = sourceOf("wordbook/ui/WordbookScreen.kt")
        assertTrue("沉浸状态用 rememberSaveable 保存", screen.contains("rememberSaveable"))
        assertTrue("沉浸状态回传门户", screen.contains("onImmersiveChange"))
        assertTrue("沉浸时有返回键退出", screen.contains("BackHandler(enabled = immersive)"))
        assertTrue("沉浸模式传递给 StudyView", screen.contains("onToggleImmersive"))
        val portal = sourceOf("ui/portal/MainPortalScreen.kt")
        assertTrue("门户顶栏随沉浸隐藏", portal.contains("!wordbookImmersive"))
        assertTrue("门户横滑随沉浸锁定", portal.contains("userScrollEnabled = !wordbookImmersive"))
    }

    @Test
    fun `沉浸切换按钮紧邻收藏且两态用标准全屏图标`() {
        val study = sourceOf("wordbook/ui/WordbookStudyView.kt")
        val enterIdx = study.indexOf("Icons.Default.Fullscreen,")
        val exitIdx = study.indexOf("Icons.Default.FullscreenExit")
        val favoriteIdx = study.indexOf("viewModel::toggleFavoriteCurrentWord")
        val toggleIdx = study.lastIndexOf("onToggleImmersive")
        assertTrue("应使用标准全屏图标", enterIdx >= 0)
        assertTrue("应使用标准退出全屏图标", exitIdx >= 0)
        assertTrue("收藏按钮存在", favoriteIdx >= 0)
        assertTrue("全屏切换按钮存在", toggleIdx >= 0)
        // 工具位 Row 里：全屏切换按钮在图标之前、在收藏按钮之前（左邻）
        assertTrue("全屏切换按钮应在全屏图标之前", toggleIdx < enterIdx)
        assertTrue("全屏切换应在收藏左侧紧邻", enterIdx < favoriteIdx)
        assertTrue("触控目标不小于 48dp", study.contains("Modifier.size(48.dp)"))
        assertTrue("沉浸模式隐藏顶部模式栏", study.contains("if (!immersive)"))
        assertTrue("沉浸模式保留上一题入口", study.contains("viewModel::previousQuestion"))
    }

    @Test
    fun `新增文案全部在 strings 资源中`() {
        val strings = stringsXml()
        listOf(
            "wordbook_stats_book_title",
            "wordbook_stats_book_switch",
            "wordbook_stats_scope_edit",
            "wordbook_cd_enter_immersive",
            "wordbook_cd_exit_immersive"
        ).forEach { name ->
            assertTrue("strings.xml 缺少 $name", strings.contains("name=\"$name\""))
        }
        val study = sourceOf("wordbook/ui/WordbookStudyView.kt")
        assertTrue(study.contains("R.string.wordbook_cd_enter_immersive"))
        assertTrue(study.contains("R.string.wordbook_cd_exit_immersive"))
    }
}
