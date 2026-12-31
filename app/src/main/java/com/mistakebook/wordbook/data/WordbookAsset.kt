package com.mistakebook.wordbook.data

import kotlinx.serialization.Serializable

/**
 * 内置词书数据文件（紧凑格式）。
 *
 * 用户刚抱怨过安装包体积。对象写法每个词条要多带 4 对引号和 4 个键名，
 * 2400 个词条就是近 30 KB。紧凑格式把每个词条压成一个字符串数组：
 *
 * ```
 * { "meta": { "id": "cet46", "name": "四六级高频词", "total": 1200 },
 *   "words": [ ["state", "n. 州；状态", "n.", "zk|gk|cet4|cet6", "137", "1"] ] }
 * ```
 *
 * 字段顺序固定为：
 * 0 = 单词、1 = 释义、2 = 词性、3 = 分类（竖线分隔）、
 * 4 = 词频序号（0 = 无）、5 = 难度（1 易 / 2 中 / 3 难）。
 *
 * 全部按字符串存：词频与难度用 toIntOrNull 解析，
 * 少一次「数字被当成字符串写坏」的坑。
 */
@Serializable
data class WordbookAssetFile(
    val meta: WordbookAssetMeta? = null,
    val words: List<List<String>> = emptyList(),
    val tagNames: List<String> = emptyList(),
    val tagMap: Map<String, Int> = emptyMap()
)

/** 内置词书文件的元信息。 */
@Serializable
data class WordbookAssetMeta(
    val id: String = "",
    val name: String = "",
    val total: Int = 0,
    val source: String = "",
    val sourceUrl: String = "",
    val license: String = "",
    val note: String = ""
)

/**
 * 内置标签的中文名。
 *
 * 词书分类在界面上要显示中文（「四级」「考研」而不是 cet4 / ky），
 * 但用户导入的词书分类是用户自己起的名，原样显示即可。
 */
object WordbookTagLabels {
    private val labels = mapOf(
        "zk" to "中考",
        "gk" to "高考",
        "cet4" to "四级",
        "cet6" to "六级",
        "ky" to "考研",
        "toefl" to "托福",
        "ielts" to "雅思",
        "gre" to "GRE"
    )

    /** 取标签的中文名；未登记的标签原样返回。 */
    fun label(tag: String): String = labels[tag.trim().lowercase()] ?: tag
}
