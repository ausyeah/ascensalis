package com.mistakebook.poster

import kotlinx.serialization.Serializable

/**
 * 海报内容（**无 Android 依赖，可 JVM 单测**）。
 *
 * 抽成通用结构而不是「单词打卡专用」，是因为同一套渲染要服务两个场景：
 * - 单词学习统计页的「打卡海报」；
 * - 番茄钟统计页的「专注打卡」。
 *
 * 两者只是**数据不同**：标题、日期、几行统计、页脚。
 * 渲染与分享全部共用。
 */
@Serializable
data class PosterContent(
    /** 顶部小字日期，如「2026年10月26日」。 */
    val dateText: String,
    /** 顶部大字主标题，如「背单词 Day 12」。 */
    val headline: String,
    /** 统计区上方的小标题，如「今日学习」。序列化默认空串：老版本入队的 WorkData 无此字段。 */
    val statsHeader: String = "",
    /** 三行统计。 */
    val stats: List<PosterStat>,
    /** 底部品牌行。序列化默认空串：老版本入队的 WorkData 无此字段。 */
    val footerText: String = ""
)

/**
 * 一行统计：标签 + 数值 + 单位。
 *
 * @param emphasis 数值用强调色（绿）。默认用主色靛蓝。
 */
@Serializable
data class PosterStat(
    val label: String,
    val value: String,
    val unit: String = "",
    val emphasis: Boolean = false
)
