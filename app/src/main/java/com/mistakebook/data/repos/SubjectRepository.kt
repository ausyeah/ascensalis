package com.mistakebook.data.repos

import com.mistakebook.data.local.SubjectDao
import com.mistakebook.data.local.entities.Subject
import kotlinx.coroutines.flow.Flow

class SubjectRepository(private val dao: SubjectDao) {

    fun observeAll(): Flow<List<Subject>> = dao.observeAll()

    /**
     * 播种预置学科（幂等）。
     *
     * AppContainer 启动时调一次，学科下拉框因此总有默认项可选。
     *
     * ## 两步，顺序不能反
     *
     * 1. **旧预置就地改造**（[migrateLegacyCommunicationSubject]）：
     *    老库里的「通信原理」改名成「专业课」，**保留同一个 id**，
     *    题目与番茄钟任务的归属一根线都不用动；
     * 2. **缺哪个补哪个**：四项预置里没有的补上，已有的绝不覆盖。
     *
     * 用户自己建的学科一律不动（不需要的话用户可以在番茄钟的学科编辑里删，
     * 删除只影响番茄钟任务归属，历史记录不丢）。
     */
    suspend fun seedPresets() {
        migrateLegacyCommunicationSubject()
        Subject.PRESETS.forEachIndexed { index, (name, color) ->
            if (dao.findByName(name) != null) return@forEachIndexed
            dao.insert(Subject(name = name, sortOrder = index, colorArgb = color))
        }
        normalizePresetOrder()
    }

    /**
     * 把四项预置摆到固定槽位（幂等，v0.0.161）。
     *
     * ## 为什么需要这一步
     *
     * `sortOrder` 决定下拉框里的显示顺序（见 [SubjectDao.listAll]），
     * 而预置的槽位是按 [Subject.PRESETS] 的下标分配的（数学=0、英语=1、政治=2、专业课=3）。
     * 老库里可没有这么整齐：
     * - 用户自建的学科当初是按 `sortOrder = 当时已有学科数` 插进去的，
     *   很可能正好占着预置的槽位（比如老库只有两个预置时，用户自建的「专业课」拿到 sortOrder=2）；
     * - 改指过来的旧行也带着原来的 `sortOrder`。
     *
     * 不整理的话，老用户看到的顺序可能是「数学 / 英语 / 专业课 / 政治」——
     * 同样四项，却和新装用户不一致。
     *
     * ## 整理规则
     *
     * - 四项预置按 [Subject.PRESETS] 的顺序占 0..3；
     * - 其余学科（用户自建的）排在预置之后，**彼此的相对顺序不变**。
     *
     * 只动显示顺序，不动 id、名字与归属；`sortOrder` 没有被任何外键引用，
     * 重复执行的结果也完全一样（幂等）。
     */
    private suspend fun normalizePresetOrder() {
        val all = dao.listAll()
        if (all.isEmpty()) return

        val claimed = mutableSetOf<Long>()
        val assignments = mutableListOf<Pair<Subject, Int>>()
        Subject.PRESETS.forEachIndexed { index, (name, _) ->
            // 同名可能有多行（用户自己建过），取当前显示顺序最靠前的那条当预置代表
            val row = all.firstOrNull { it.name == name && it.id !in claimed } ?: return@forEachIndexed
            claimed += row.id
            assignments += row to index
        }
        // 其余学科按当前顺序往后排，彼此相对顺序不变
        var next = Subject.PRESETS.size
        all.filter { it.id !in claimed }.forEach { row ->
            assignments += row to next++
        }

        assignments.forEach { (row, order) ->
            val preset = Subject.PRESETS.getOrNull(order)
            val color = preset?.second
            if (row.sortOrder != order || (color != null && row.colorArgb != color)) {
                dao.update(row.copy(sortOrder = order, colorArgb = color ?: row.colorArgb))
            }
        }
    }

    /**
     * 旧预置「通信原理」的就地改造（幂等，v0.0.161）。
     *
     * ## 为什么不能直接删
     *
     * `subjects.id` 被两处引用：
     * - `questions.subjectId`：没有外键约束，只建了索引——删了学科行，
     *   这些题目的学科就悬空了（列表里退化成「未分类」）；
     * - `pomodoro_tasks.subjectId`：外键 `ON DELETE SET NULL`——删了学科行，
     *   系统会把任务自动置空，归属同样丢掉。
     *
     * 也就是说「删掉通信原理」这个动作本身就会毁掉用户的数据，
     * 所以改成**就地改造**：
     *
     * - 库里还没有「专业课」：把「通信原理」**改名**成「专业课」，**保留同一个 id**。
     *   题目与任务的引用不用动，界面从此只有四项，且与新装用户完全一致；
     * - 库里已经有「专业课」（用户自己建的）：先把「通信原理」的引用
     *   （questions / pomodoro_tasks）**改指**到那条「专业课」，再删掉「通信原理」行；
     * - 「通信原理」没有任何引用时同样走「改指 + 删除」，结果一样是四项。
     *
     * 不碰表结构、不改数据库版本（DB version 不变 → 不需要 Room 迁移）。
     */
    private suspend fun migrateLegacyCommunicationSubject() {
        val legacyRows = dao.findAllByName(Subject.LEGACY_COMMUNICATION)
        if (legacyRows.isEmpty()) return

        val professionalOrder = Subject.PRESETS.indexOfFirst { it.first == Subject.PROFESSIONAL }
        val (professionalName, professionalColor) = Subject.PRESETS[professionalOrder]
        val existing = dao.findByName(professionalName)

        if (existing == null) {
            // 没有「专业课」：就地改名，id 不变，题目与任务的归属全部继续有效
            val target = legacyRows.first()
            dao.update(
                target.copy(
                    name = professionalName,
                    sortOrder = professionalOrder,
                    colorArgb = professionalColor
                )
            )
            // 用户又建过同名「通信原理」的重复行：并到这一条上再删
            legacyRows.drop(1).forEach { duplicate -> repointAndDelete(duplicate, target.id) }
            return
        }

        // 已有「专业课」：先把旧行的引用改指过去，再删掉旧行
        legacyRows.forEach { legacy -> repointAndDelete(legacy, existing.id) }
    }

    /** 把一条旧学科的题目与任务引用改指到目标学科，然后删掉旧行。 */
    private suspend fun repointAndDelete(legacy: Subject, targetId: Long) {
        dao.repointQuestions(legacy.id, targetId)
        dao.repointPomodoroTasks(legacy.id, targetId)
        dao.delete(legacy)
    }

    suspend fun ensure(name: String): Subject {
        val existing = dao.findByName(name.trim())
        if (existing != null) return existing
        val id = dao.insert(Subject(name = name.trim(), sortOrder = dao.count()))
        return dao.findById(id)!!
    }

    suspend fun create(name: String, colorArgb: Int = Subject.DEFAULT_COLOR): Subject {
        val id = dao.insert(Subject(name = name.trim(), sortOrder = dao.count(), colorArgb = colorArgb))
        return dao.findById(id)!!
    }

    suspend fun update(subject: Subject) = dao.update(subject)
}
