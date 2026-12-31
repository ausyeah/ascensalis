package com.mistakebook.wordbook.data

/**
 * 词书清单的合并规则（纯函数，单测见 `WordbookBookListTest`）。
 *
 * ## 为什么需要它
 *
 * 词书清单有两个来源：
 *
 * 1. **Room 变更通知**：`observeBooks()` 每次把整份清单**替换**一次
 *    （[com.mistakebook.wordbook.ui.WordbookViewModel.observeBooks]）。
 * 2. **导入后的乐观追加**：导入词书时立刻把这本词书加进清单，
 *    用户马上就能在列表里看到它，不必等 Room 的通知绕一圈。
 *
 * 两个来源会撞车：Room 通知先到（清单里已经有这本了）、
 * 乐观追加后到（又把同一本追加一遍）→ 清单里出现**两条同 id 的记录**。
 *
 * 列表用 `key = { it.id }` 渲染，同 key 会被 Compose 判为「重复 key」并
 * 直接抛 `IllegalArgumentException: Key "..." was already used`，
 * **整个 App 崩掉**——用户导入完词书再打开词书列表就必崩。
 *
 * 所以合并规则必须是「同 id 就地替换」，而不是「无脑追加」：
 * 两种时序（先乐观后通知 / 先通知后乐观）算出来的清单完全一样，
 * 且这本词书永远只有一条。
 */

/**
 * 把一本词书并进清单：同 id 就地替换，不重复追加。
 *
 * @param list 当前词书清单（顺序即展示顺序）。
 * @param book 要并入的词书。
 * @return 合并后的新清单；原清单不被修改。
 */
internal fun List<WordbookBook>.withBook(book: WordbookBook): List<WordbookBook> {
    val index = indexOfFirst { it.id == book.id }
    return if (index < 0) {
        this + book
    } else {
        toMutableList().apply { set(index, book) }
    }
}

/**
 * 从清单里移除某本词书（按 id 移除**全部**同 id 记录）。
 *
 * 撤销导入时用：宁可多删一条同 id 的残留，也不能留下重复 key 崩掉列表。
 */
internal fun List<WordbookBook>.withoutBook(bookId: String): List<WordbookBook> =
    filterNot { it.id == bookId }
