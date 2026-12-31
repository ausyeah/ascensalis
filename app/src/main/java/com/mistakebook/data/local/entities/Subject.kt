package com.mistakebook.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 学科：用户可自建，首次启动预置「数学」「英语」「政治」「专业课」四个。
 *
 * ## 为什么是这四个（v0.0.161）
 *
 * 原先预置的是「数学 / 通信原理」——那是按某位用户的专业定的，
 * 换个人装上就莫名其妙。通用版只给四个覆盖面最广的入口：
 * 数学、英语、政治、专业课（专业课是不确定具体专业时的通用占位）。
 * 其余学科靠大模型识别后自动建，或在编辑页手填。
 *
 * 颜色取自项目自带的暖色板（与 [com.mistakebook.ui.common.SubjectPalette] 同源），
 * 缺失学科走中性默认色。
 *
 * **老用户的数据不能丢**：`subjects.id` 被题目与番茄钟任务引用着，
 * 所以旧预置「通信原理」不是删掉，而是**就地改造**成「专业课」
 * （保留同一个 id，归属全部继续有效）；用户自己建的学科则一律不动。
 * 启动期还会把四项预置的显示顺序归一（见
 * [com.mistakebook.data.repos.SubjectRepository.normalizePresetOrder]），
 * 让老用户看到的顺序与新装用户完全一致。
 * 详见 [com.mistakebook.data.repos.SubjectRepository]。
 */
@Entity(tableName = "subjects")
data class Subject(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sortOrder: Int = 0,
    val colorArgb: Int = DEFAULT_COLOR
) {
    companion object {
        const val DEFAULT_COLOR = 0xFFB0673A.toInt()

        /** 预置学科：名字 → 卡片色板里的颜色（缺省用默认色）。 */
        val PRESETS: List<Pair<String, Int>> = listOf(
            "数学" to 0xFFB0673A.toInt(),   // 赭石
            "英语" to 0xFFC08A3E.toInt(),   // 麦黄
            "政治" to 0xFFA24A63.toInt(),   // 酒红
            PROFESSIONAL to 0xFF8A6A4F.toInt()  // 棕
        )

        /**
         * 通用占位学科：具体专业说不准时用它。
         * 四项预置的最后一项，也是旧预置「通信原理」改造后的名字。
         */
        const val PROFESSIONAL = "专业课"

        /**
         * 旧版预置的「通信原理」（v0.0.160 及以前）。
         *
         * v0.0.161 起不再保留这个名字：预置只给「数学 / 英语 / 政治 / 专业课」四项。
         * 但老用户库里那条记录**不能直接删**——`subjects.id` 被
         * `questions.subjectId` 与 `pomodoro_tasks.subjectId` 引用着，
         * 删了等于把用户的题目分类和番茄钟任务归属一起废掉。
         * 正确做法是**就地改造**（保留 id、只改名字），
         * 详见 [com.mistakebook.data.repos.SubjectRepository]。
         */
        const val LEGACY_COMMUNICATION = "通信原理"

        /** 兜底名：大模型判断不出学科时用它，用户可在编辑页改。 */
        const val FALLBACK = "其他"
    }
}
