package com.mistakebook.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.mistakebook.data.local.entities.Subject
import kotlinx.coroutines.flow.Flow

@Dao
interface SubjectDao {

    @Query("SELECT * FROM subjects ORDER BY sortOrder, id")
    fun observeAll(): Flow<List<Subject>>

    @Query("SELECT * FROM subjects WHERE id = :id")
    suspend fun findById(id: Long): Subject?

    @Query("SELECT * FROM subjects WHERE name = :name LIMIT 1")
    suspend fun findByName(name: String): Subject?

    /**
     * 同名的全部学科（按 id 升序）。
     *
     * 预置播种没有唯一约束，用户可能又建了一个同名的；
     * 旧预置「通信原理」就地改造时要把这些重复行一并处理掉。
     */
    @Query("SELECT * FROM subjects WHERE name = :name ORDER BY id")
    suspend fun findAllByName(name: String): List<Subject>

    /**
     * 全部学科（按显示顺序）。
     *
     * 启动期整理预置排序时要用：把四项预置摆到固定槽位，
     * 其余学科按原有相对顺序排在后面。
     */
    @Query("SELECT * FROM subjects ORDER BY sortOrder, id")
    suspend fun listAll(): List<Subject>

    /**
     * 把题目的学科引用改指到另一条学科。
     *
     * `questions.subjectId` 没有外键约束（只建了索引），删掉学科行会让
     * 这些题目的学科悬空（列表里退化成「未分类」）。旧预置改造时
     * 先改指、再删旧行，题目一条都不丢。
     */
    @Query("UPDATE questions SET subjectId = :newId WHERE subjectId = :oldId")
    suspend fun repointQuestions(oldId: Long, newId: Long): Int

    /**
     * 把番茄钟任务的学科引用改指到另一条学科。
     *
     * `pomodoro_tasks.subjectId` 是外键（ON DELETE SET NULL），
     * 不改指就删学科行，任务会被系统自动置空（归属丢失）。
     */
    @Query("UPDATE pomodoro_tasks SET subjectId = :newId WHERE subjectId = :oldId")
    suspend fun repointPomodoroTasks(oldId: Long, newId: Long): Int

    @Insert
    suspend fun insert(subject: Subject): Long

    @Insert
    suspend fun insertAll(subjects: List<Subject>)

    @Update
    suspend fun update(subject: Subject)

    /**
     * 删除学科。
     *
     * 外键是 SET_NULL（见 PomodoroTask）：学科没了，它下面的任务
     * 全部滑到「未分类」，历史记录一条不丢。删学科不该连带删掉
     * 用户几个月的专注记录——那是不可逆的。
     */
    @Delete
    suspend fun delete(subject: Subject)

    @Query("SELECT COUNT(*) FROM subjects")
    suspend fun count(): Int
}
