package com.mistakebook.ui.wordbook

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mistakebook.R
import com.mistakebook.ui.theme.LocalAppSpacing
import com.mistakebook.ui.theme.appColors
import com.mistakebook.wordbook.data.WordbookBook

// 词书选择弹层。
//
// 用户在这里换词书、导入新词书、删除自己导入的词书。
// 每行显示：词书名、词数、来源与许可证，用户要能看清这本词书是什么、从哪来的。
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordbookBookSheet(
    books: List<WordbookBook>,
    currentBookId: String,
    onSelectBook: (String) -> Unit,
    onImportClick: () -> Unit,
    onDeleteBook: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val spacing = LocalAppSpacing.current
    val colors = appColors()
    var pendingDelete by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        WordbookBookContent(
            books = books,
            currentBookId = currentBookId,
            onSelectBook = onSelectBook,
            onImportClick = onImportClick,
            onDeleteBook = { bookId -> pendingDelete = bookId }
        )
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.wordbook_book_delete_title)) },
            text = { Text(stringResource(R.string.wordbook_book_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        onDeleteBook(target)
                    }
                ) {
                    Text(stringResource(R.string.wordbook_book_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDelete = null }
                ) {
                    Text(stringResource(R.string.wordbook_book_delete_cancel))
                }
            }
        )
    }
}

// 词书列表的内容（不含底部弹层外壳）。
//
// 单独拆出来是为了让 Paparazzi 能直接渲染它：
// ModalBottomSheet 跑在独立的窗口里，截图工具只拍主窗口，拍不到。
@Composable
fun WordbookBookContent(
    books: List<WordbookBook>,
    currentBookId: String,
    onSelectBook: (String) -> Unit,
    onImportClick: () -> Unit,
    onDeleteBook: (String) -> Unit
) {
    val spacing = LocalAppSpacing.current
    val colors = appColors()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.screen)
            .padding(bottom = spacing.xl)
    ) {
        Text(
            text = stringResource(R.string.wordbook_book_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(spacing.xs))
        Text(
            text = stringResource(R.string.wordbook_book_hint),
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )
        Spacer(Modifier.height(spacing.md))

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(spacing.sm)
        ) {
            items(books, key = { it.id }) { book ->
                BookRow(
                    book = book,
                    selected = book.id == currentBookId,
                    onSelect = { onSelectBook(book.id) },
                    onDelete = { onDeleteBook(book.id) }
                )
            }
        }

        Spacer(Modifier.height(spacing.md))
        HorizontalDivider()
        Spacer(Modifier.height(spacing.md))

        ImportEntryCard(onImportClick = onImportClick)
    }
}

// 弹层底部的「导入词书」入口。
@Composable
private fun ImportEntryCard(onImportClick: () -> Unit) {
    val spacing = LocalAppSpacing.current
    val colors = appColors()
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(spacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(spacing.sm))
                Text(
                    text = stringResource(R.string.wordbook_book_import),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
            }
            Spacer(Modifier.height(spacing.xs))
            Text(
                text = stringResource(R.string.wordbook_book_import_desc),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
            Spacer(Modifier.height(spacing.sm))
            TextButton(onClick = onImportClick) {
                Text(stringResource(R.string.wordbook_book_import_action))
            }
        }
    }
}

// 词书列表里的一行。
@Composable
private fun BookRow(
    book: WordbookBook,
    selected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    val spacing = LocalAppSpacing.current
    val colors = appColors()
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) colors.accentSoft else colors.surfaceLow,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = selected, onClick = onSelect)
            Spacer(Modifier.width(spacing.xs))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = book.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(
                        R.string.wordbook_book_meta,
                        book.entryCount,
                        if (book.isBuiltIn) {
                            stringResource(R.string.wordbook_book_builtin)
                        } else {
                            stringResource(R.string.wordbook_book_user)
                        }
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
                if (book.sourceUrl.isNotBlank()) {
                    Text(
                        text = book.source + " · " + book.license,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!book.isBuiltIn) {
                Spacer(Modifier.width(spacing.xs))
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.wordbook_book_delete),
                        tint = colors.textSecondary
                    )
                }
            } else if (selected) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = colors.accent
                )
            }
        }
    }
}

// 词书选择对话框（设置页用）。
//
// 设置页是填表风格，不适合弹底部面板；这里用对话框，
// 但复用同一份 BookRow 数据与切换逻辑。
@Composable
fun WordbookBookPickerDialog(
    books: List<WordbookBook>,
    currentBookId: String,
    onSelectBook: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wordbook_book_title)) },
        text = {
            LazyColumn(modifier = Modifier.height(360.dp)) {
                items(books, key = { it.id }) { book ->
                    BookRow(
                        book = book,
                        selected = book.id == currentBookId,
                        onSelect = {
                            onSelectBook(book.id)
                            onDismiss()
                        },
                        onDelete = { }
                    )
                    Spacer(Modifier.height(6.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.wordbook_book_close))
            }
        }
    )
}
