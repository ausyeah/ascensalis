package com.mistakebook.data

import com.mistakebook.data.local.SubjectDao
import com.mistakebook.data.local.entities.Subject
import com.mistakebook.data.repos.SubjectRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 默认学科的普适化 + 旧预置「通信原理」的就地改造（v0.0.161）。
 *
 * 预置学科原先是「数学 / 通信原理」——按某位用户的专业定的，通用版不合适。
 * 现在只预置「数学 / 英语 / 政治 / 专业课」四项，其余由用户自己加。
 *
 * ## 这组测试盯的是「升级不能毁数据」
 *
 * 旧预置「通信原理」不能直接删：`subjects.id` 被 `questions.subjectId`
 * （无外键约束）与 `pomodoro_tasks.subjectId`（外键 ON DELETE SET NULL）引用着，
 * 删了等于把用户的题目分类和番茄钟任务归属一起废掉。
 * 所以是**就地改造**：库里没有「专业课」就改名（保留 id），
 * 已经有「专业课」就先改指引用再删行——两条路的结果都是「只剩四项且归属不丢」。
 */
class SubjectPresetContractTest {

    @Test
    fun `预置学科恰为四项且集合正确`() {
        assertEquals(4, Subject.PRESETS.size)
        assertEquals(
            listOf("数学", "英语", "政治", "专业课"),
            Subject.PRESETS.map { it.first }
        )
        assertEquals(
            "预置学科的颜色不能重复",
            Subject.PRESETS.size,
            Subject.PRESETS.map { it.second }.toSet().size
        )
    }

    @Test
    fun `新装用户拿到四项默认学科`() = runBlocking {
        val dao = FakeSubjectDao()
        SubjectRepository(dao).seedPresets()
        assertEquals(listOf("数学", "英语", "政治", "专业课"), dao.all().map { it.name })
        assertFalse("新装库里不该有旧预置", dao.all().any { it.name == Subject.LEGACY_COMMUNICATION })
    }

    @Test
    fun `老库的通信原理就地改名为专业课且题目任务归属不丢`() = runBlocking {
        val dao = FakeSubjectDao(
            initial = listOf(
                Subject(id = 1, name = "数学", sortOrder = 0),
                Subject(id = 2, name = Subject.LEGACY_COMMUNICATION, sortOrder = 1)
            ),
            questions = mutableListOf(QuestionRef(subjectId = 2L)),
            tasks = mutableListOf(TaskRef(subjectId = 2L))
        )
        SubjectRepository(dao).seedPresets()

        assertFalse(
            "旧预置不该再出现在学科列表里",
            dao.all().any { it.name == Subject.LEGACY_COMMUNICATION }
        )
        assertEquals(listOf("数学", "英语", "政治", "专业课"), dao.all().map { it.name })
        assertEquals(
            "就地改造必须保留同一个 id",
            Subject.PROFESSIONAL,
            dao.all().first { it.id == 2L }.name
        )
        assertEquals("题目的归属不能丢", 2L, dao.questions.single().subjectId)
        assertEquals("番茄钟任务的归属不能丢", 2L, dao.tasks.single().subjectId)
    }

    @Test
    fun `老库已有专业课时通信原理的引用改指过去再删行`() = runBlocking {
        val dao = FakeSubjectDao(
            initial = listOf(
                Subject(id = 1, name = "数学", sortOrder = 0),
                Subject(id = 2, name = Subject.LEGACY_COMMUNICATION, sortOrder = 1),
                Subject(id = 3, name = Subject.PROFESSIONAL, sortOrder = 2)
            ),
            questions = mutableListOf(QuestionRef(subjectId = 2L)),
            tasks = mutableListOf(TaskRef(subjectId = 2L))
        )
        SubjectRepository(dao).seedPresets()

        assertFalse(
            "旧预置不该再出现在学科列表里",
            dao.all().any { it.name == Subject.LEGACY_COMMUNICATION }
        )
        assertEquals(listOf("数学", "英语", "政治", "专业课"), dao.all().map { it.name })
        assertEquals("题目的归属改指到已有的专业课", 3L, dao.questions.single().subjectId)
        assertEquals("番茄钟任务的归属改指到已有的专业课", 3L, dao.tasks.single().subjectId)
        assertTrue("用户自建的那条专业课不能被删", dao.all().any { it.id == 3L })
    }

    @Test
    fun `通信原理没有任何引用时直接消失`() = runBlocking {
        val dao = FakeSubjectDao(
            initial = listOf(
                Subject(id = 1, name = "数学", sortOrder = 0),
                Subject(id = 2, name = Subject.LEGACY_COMMUNICATION, sortOrder = 1),
                Subject(id = 3, name = Subject.PROFESSIONAL, sortOrder = 2)
            )
        )
        SubjectRepository(dao).seedPresets()
        assertEquals(4, dao.all().size)
        assertFalse(dao.all().any { it.name == Subject.LEGACY_COMMUNICATION })
    }

    @Test
    fun `重复播种不报错且结果稳定`() = runBlocking {
        val dao = FakeSubjectDao(
            initial = listOf(
                Subject(id = 1, name = "数学", sortOrder = 0),
                Subject(id = 2, name = Subject.LEGACY_COMMUNICATION, sortOrder = 1)
            ),
            questions = mutableListOf(QuestionRef(subjectId = 2L))
        )
        val repo = SubjectRepository(dao)
        repo.seedPresets()
        val afterFirst = dao.all().map { it.id to it.name }
        repo.seedPresets()
        repo.seedPresets()
        assertEquals("重复播种结果必须一致", afterFirst, dao.all().map { it.id to it.name })
        assertEquals(4, dao.all().size)
        assertEquals(2L, dao.questions.single().subjectId)
    }

    @Test
    fun `用户自建的学科不动`() = runBlocking {
        val dao = FakeSubjectDao(
            initial = listOf(
                Subject(id = 1, name = "数学", sortOrder = 0),
                Subject(id = 9, name = "量子力学", sortOrder = 5)
            )
        )
        SubjectRepository(dao).seedPresets()
        assertTrue("用户自建的学科不能被删", dao.all().any { it.id == 9L && it.name == "量子力学" })
    }

    @Test
    fun `播种是幂等的`() = runBlocking {
        val dao = FakeSubjectDao()
        val repo = SubjectRepository(dao)
        repo.seedPresets()
        repo.seedPresets()
        assertEquals(4, dao.all().size)
    }

    @Test
    fun `旧库的显示顺序与新装用户一致`() = runBlocking {
        // 老库：预置只有两个，用户自建的学科占着预置槽位
        val dao = FakeSubjectDao(
            initial = listOf(
                Subject(id = 1, name = "数学", sortOrder = 0),
                Subject(id = 2, name = Subject.LEGACY_COMMUNICATION, sortOrder = 1),
                Subject(id = 3, name = "量子力学", sortOrder = 2)
            )
        )
        SubjectRepository(dao).seedPresets()

        assertEquals(
            "四项预置的顺序必须和新装用户一样",
            listOf("数学", "英语", "政治", "专业课"),
            dao.all().map { it.name }.take(4)
        )
        assertEquals(
            "用户自建的学科排在预置之后",
            "量子力学",
            dao.all().last().name
        )
    }

    @Test
    fun `用户自建学科之间的相对顺序不变`() = runBlocking {
        val dao = FakeSubjectDao(
            initial = listOf(
                Subject(id = 1, name = "数学", sortOrder = 0),
                Subject(id = 2, name = "量子力学", sortOrder = 1),
                Subject(id = 3, name = "光学", sortOrder = 2)
            )
        )
        SubjectRepository(dao).seedPresets()

        assertEquals(
            listOf("量子力学", "光学"),
            dao.all().map { it.name }.drop(4)
        )
    }

    /** 题目/任务侧的引用（只验归属够用，不建 Room 库）。 */
    private class QuestionRef(var subjectId: Long?)

    private class TaskRef(var subjectId: Long?)

    /** 内存版 SubjectDao：不引 Room，只验仓库层的播种与改造语义。 */
    private class FakeSubjectDao(
        initial: List<Subject> = emptyList(),
        val questions: MutableList<QuestionRef> = mutableListOf(),
        val tasks: MutableList<TaskRef> = mutableListOf()
    ) : SubjectDao {
        private val items = initial.toMutableList()
        private var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1L

        override fun observeAll(): Flow<List<Subject>> = MutableStateFlow(items.toList())

        override suspend fun findById(id: Long): Subject? = items.firstOrNull { it.id == id }

        override suspend fun findByName(name: String): Subject? = items.firstOrNull { it.name == name }

        override suspend fun findAllByName(name: String): List<Subject> =
            items.filter { it.name == name }.sortedBy { it.id }

        override suspend fun listAll(): List<Subject> = all()

        override suspend fun repointQuestions(oldId: Long, newId: Long): Int {
            var affected = 0
            questions.forEach { ref ->
                if (ref.subjectId == oldId) {
                    ref.subjectId = newId
                    affected++
                }
            }
            return affected
        }

        override suspend fun repointPomodoroTasks(oldId: Long, newId: Long): Int {
            var affected = 0
            tasks.forEach { ref ->
                if (ref.subjectId == oldId) {
                    ref.subjectId = newId
                    affected++
                }
            }
            return affected
        }

        override suspend fun insert(subject: Subject): Long {
            val id = if (subject.id == 0L) nextId++ else subject.id
            items.add(subject.copy(id = id))
            return id
        }

        override suspend fun insertAll(subjects: List<Subject>) {
            subjects.forEach { insert(it) }
        }

        override suspend fun update(subject: Subject) {
            val index = items.indexOfFirst { it.id == subject.id }
            if (index >= 0) items[index] = subject
        }

        override suspend fun delete(subject: Subject) {
            items.removeAll { it.id == subject.id }
        }

        override suspend fun count(): Int = items.size

        /** 与真实 DAO 的 `ORDER BY sortOrder, id` 一致。 */
        fun all(): List<Subject> = items.sortedWith(compareBy({ it.sortOrder }, { it.id }))
    }
}
