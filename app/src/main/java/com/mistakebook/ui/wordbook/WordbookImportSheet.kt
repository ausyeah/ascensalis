package com.mistakebook.ui.wordbook

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mistakebook.R
import com.mistakebook.ui.theme.LocalAppSpacing
import com.mistakebook.ui.theme.appColors
import com.mistakebook.wordbook.data.ImportFormat
import com.mistakebook.wordbook.data.ImportResult
import com.mistakebook.wordbook.data.WordbookImporter

// 导入结果弹层。
//
// 用户要看到三件事：成功多少条、跳过多少条、失败多少条，
// 以及失败的具体原因（哪一行、为什么）。不给「导入完成」这种含糊反馈。
@Composable
fun WordbookImportResultDialog(
    result: ImportResult,
    canUndo: Boolean,
    onUndo: () -> Unit,
    onDismiss: () -> Unit
) {
    val spacing = LocalAppSpacing.current
    val colors = appColors()
    val formatText = stringResource(R.string.wordbook_import_format, formatLabel(result.format))
    val successText = stringResource(R.string.wordbook_import_success_n, result.successCount)
    val skippedText = stringResource(R.string.wordbook_import_skipped_n, result.skippedCount)
    val failedText = stringResource(R.string.wordbook_import_failed_n, result.failedCount)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wordbook_import_result_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = result.bookName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(spacing.xs))
                Text(text = formatText, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                Spacer(Modifier.height(spacing.sm))
                Text(text = successText, style = MaterialTheme.typography.bodyMedium, color = colors.success)
                Text(text = skippedText, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                val failedColor = if (result.failedCount > 0) MaterialTheme.colorScheme.error else colors.textSecondary
                Text(text = failedText, style = MaterialTheme.typography.bodyMedium, color = failedColor)
                if (result.errors.isNotEmpty()) {
                    Spacer(Modifier.height(spacing.sm))
                    result.errors.take(MAX_SHOWN_ERRORS).forEach { message ->
                        Text(text = message, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                    }
                    if (result.errors.size > MAX_SHOWN_ERRORS) {
                        val more = stringResource(R.string.wordbook_import_more_errors, result.errors.size - MAX_SHOWN_ERRORS)
                        Text(text = more, style = MaterialTheme.typography.labelSmall, color = colors.textMuted)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.wordbook_import_confirm))
            }
        },
        dismissButton = {
            Row {
                if (canUndo) {
                    TextButton(onClick = onUndo) {
                        Text(stringResource(R.string.wordbook_import_undo))
                    }
                }
            }
        }
    )
}

// 最多列出 20 条错误，再多界面就滚不动了。
private const val MAX_SHOWN_ERRORS = 20

// 格式名。
private fun formatLabel(format: ImportFormat): String = when (format) {
    ImportFormat.CSV -> "CSV"
    ImportFormat.TSV -> "TSV"
    ImportFormat.JSON -> "JSON"
    ImportFormat.UNKNOWN -> "未知"
}

// 系统文件选择器（SAF）。
//
// 返回一个 lambda：调用它就弹出文件选择框。
// 选中后读出文本内容交给 onPicked（内容 + 文件名）。
//
// 文件超过 WordbookImporter.MAX_FILE_BYTES（5 MB）直接拒绝并提示，
// 不读进内存——否则一个几百 MB 的文件能把 App 直接撑爆。
@Composable
fun rememberWordbookFilePicker(
    onPicked: (String, String) -> Unit,
    onError: (String) -> Unit
): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val resolver = context.contentResolver
        val size = querySize(context, uri)
        if (size > WordbookImporter.MAX_FILE_BYTES) {
            onError(context.getString(R.string.wordbook_import_too_large))
            return@rememberLauncherForActivityResult
        }
        val name = queryDisplayName(context, uri)
        val text = runCatching {
            resolver.openInputStream(uri)?.use { stream -> stream.bufferedReader(Charsets.UTF_8).readText() }
        }.getOrNull()
        if (text == null) {
            onError(context.getString(R.string.wordbook_import_read_failed))
            return@rememberLauncherForActivityResult
        }
        onPicked(text, name)
    }
    return {
        launcher.launch(
            arrayOf(
                "text/csv",
                "text/comma-separated-values",
                "text/tab-separated-values",
                "text/plain",
                "application/json",
                "*/*"
            )
        )
    }
}

// 查文件大小（SAF 不一定有长度，返回 -1 表示未知）。
private fun querySize(context: Context, uri: Uri): Long = runCatching {
    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
}.getOrDefault(-1L)

// 查文件名（用于给词书起名）。
private fun queryDisplayName(context: Context, uri: Uri): String = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
}.getOrNull() ?: "导入词书"
