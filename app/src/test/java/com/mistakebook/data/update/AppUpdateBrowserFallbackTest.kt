package com.mistakebook.data.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 更新包下载失败后的退路（v0.0.164）。
 *
 * 背景：v0.0.163 的发布实测里，App 内下载更新包**连续失败 8 次**——
 * 根因是那台机器的网络连不上 GitHub（直连被重置，靠本机代理才通）。
 * 当时的 UI 只有一句红字「下载失败：网络中断」加一个「下载并安装」按钮，
 * 用户除了反复重试没有任何别的办法——在一个连不上 GitHub 的网络里，
 * 这个按钮会永远失败。
 *
 * 现在失败时多给一条**能走通的路**：把更新包交给系统浏览器下载。
 * 浏览器是另一条网络路径（可能配了代理、可能走别的出口），
 * 用户也能顺手用下载工具接管。
 */
class AppUpdateBrowserFallbackTest {

    private fun readSource(path: String): String {
        val file = File("src/main/java/com/mistakebook/$path")
        assertTrue("找不到源文件：${file.absolutePath}", file.exists())
        return file.readText()
    }

    @Test
    fun `失败文案要点名 GitHub 而不是只说网络中断`() {
        val source = readSource("data/update/AppUpdate.kt")
        assertTrue(
            "下载失败的提示必须点名 GitHub，用户才知道是自己的网络连不上",
            source.contains("可能连不上 GitHub")
        )
        assertFalse(
            "旧的「网络中断」裸文案不该再出现",
            source.contains("UpdateState.Failed(\"网络中断\")")
        )
    }

    @Test
    fun `提供打开浏览器下载的出口`() {
        val source = readSource("data/update/AppUpdate.kt")
        assertTrue(
            "AppUpdate 必须暴露打开浏览器下载的入口",
            source.contains("fun openDownloadInBrowser(context: Context, apkUrl: String): Boolean")
        )
        assertTrue(
            "浏览器入口必须复用统一的 openUrl",
            source.contains("openUrl(context, apkUrl")
        )
    }

    @Test
    fun `失败分支显示浏览器下载按钮`() {
        val source = readSource("ui/settings/SettingsAboutSection.kt")
        assertTrue(
            "失败分支必须给出浏览器下载按钮",
            source.contains("AppUpdate.openDownloadInBrowser(context, current.apkUrl)")
        )
        assertTrue(
            "按钮文案走 strings 资源",
            source.contains("R.string.settings_about_download_in_browser")
        )
    }

    @Test
    fun `新文案已进 strings 资源`() {
        val strings = File("src/main/res/values/strings.xml")
        assertTrue(strings.exists())
        val source = strings.readText()
        assertTrue(
            "strings.xml 必须有「用浏览器下载」",
            source.contains("name=\"settings_about_download_in_browser\"")
        )
    }
}
