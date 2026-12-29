package com.mistakebook.ui.onboarding

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mistakebook.R
import com.mistakebook.data.prefs.LlmProfile
import com.mistakebook.data.prefs.SettingsSnapshot
import com.mistakebook.ui.common.AppContentContainer
import com.mistakebook.ui.common.AppFieldError
import com.mistakebook.ui.common.AppFormSection
import com.mistakebook.ui.common.AppTextField
import com.mistakebook.ui.theme.LocalAppSpacing
import com.mistakebook.ui.theme.appColors
import kotlinx.coroutines.launch

@Composable
fun SetupGuideScreen(
    snapshot: SettingsSnapshot,
    onSaveMineruKey: suspend (String) -> Unit,
    onSaveLlm: suspend (LlmProfile) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val spacing = LocalAppSpacing.current
    val colors = appColors()
    val activeLlm = snapshot.activeProfile
    var mineruKey by remember { mutableStateOf(snapshot.mineruKey.ifBlank { snapshot.activeOcrProfile?.apiKey.orEmpty() }) }
    var baseUrl by remember {
        mutableStateOf(
            activeLlm?.baseUrl?.takeIf { it.isNotBlank() } ?: SetupConfiguration.DEEPSEEK_BASE_URL
        )
    }
    var llmKey by remember { mutableStateOf(activeLlm?.apiKey.orEmpty()) }
    var model by remember {
        mutableStateOf(
            activeLlm?.model?.takeIf { it.isNotBlank() } ?: SetupConfiguration.DEEPSEEK_MODEL
        )
    }
    var saving by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var attempted by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val validUrl = baseUrl.trim().let {
        it.startsWith("https://") || it.startsWith("http://")
    }

    fun openOfficialPage(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { error = context.getString(R.string.setup_open_link_failed) }
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = colors.surfaceLow,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        AppContentContainer(modifier = Modifier.padding(padding)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.screen, vertical = spacing.xl),
                verticalArrangement = Arrangement.spacedBy(spacing.lg)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    Text(
                        text = stringResource(R.string.setup_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.textPrimary,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = stringResource(R.string.setup_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary
                    )
                }

                if (!snapshot.ocrConfigured) {
                    AppFormSection(
                        title = stringResource(R.string.setup_mineru_title),
                        description = stringResource(R.string.setup_mineru_help),
                        icon = Icons.Default.CloudUpload,
                        headerAction = {
                            TextButton(
                                enabled = !saving,
                                onClick = { openOfficialPage(SetupConfiguration.MINERU_API_KEY_URL) },
                                modifier = Modifier.widthIn(min = spacing.control)
                            ) {
                                Text(stringResource(R.string.setup_mineru_open))
                                Spacer(Modifier.width(spacing.xs))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    ) {
                        AppTextField(
                            value = mineruKey,
                            onValueChange = { mineruKey = it },
                            label = stringResource(R.string.setup_mineru_key),
                            helper = stringResource(R.string.setup_mineru_key_help),
                            error = null,
                            secret = true,
                            enabled = !saving
                        )
                    }
                }

                if (!snapshot.llmConfigured) {
                    AppFormSection(
                        title = stringResource(R.string.setup_llm_title),
                        description = stringResource(R.string.setup_llm_help),
                        icon = Icons.Default.Psychology,
                        headerAction = {
                            TextButton(
                                enabled = !saving,
                                onClick = { openOfficialPage(SetupConfiguration.DEEPSEEK_API_KEY_URL) },
                                modifier = Modifier.widthIn(min = spacing.control)
                            ) {
                                Text(stringResource(R.string.setup_deepseek_open))
                                Spacer(Modifier.width(spacing.xs))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    ) {
                        AppTextField(
                            value = baseUrl,
                            onValueChange = { baseUrl = it },
                            label = stringResource(R.string.setup_deepseek_url),
                            helper = stringResource(R.string.setup_deepseek_url_help),
                            error = if (attempted && !validUrl) {
                                stringResource(R.string.setup_url_invalid)
                            } else null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            enabled = !saving
                        )
                        AppTextField(
                            value = llmKey,
                            onValueChange = { llmKey = it },
                            label = stringResource(R.string.setup_deepseek_key),
                            helper = stringResource(R.string.setup_deepseek_key_help),
                            error = if (attempted && llmKey.isBlank()) {
                                stringResource(R.string.setup_key_required)
                            } else null,
                            secret = true,
                            enabled = !saving
                        )
                        AppTextField(
                            value = model,
                            onValueChange = { model = it },
                            label = stringResource(R.string.setup_deepseek_model),
                            helper = stringResource(R.string.setup_deepseek_model_help),
                            error = if (attempted && model.isBlank()) {
                                stringResource(R.string.setup_model_required)
                            } else null,
                            enabled = !saving
                        )
                    }
                }

                if (error != null) {
                    Card(
                        shape = MaterialTheme.shapes.small,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.24f))
                    ) {
                        AppFieldError(
                            message = error,
                            modifier = Modifier.padding(spacing.md)
                        )
                    }
                }

                if (saved) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = colors.success
                        )
                        Text(
                            text = stringResource(R.string.setup_config_saved),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.success
                        )
                    }
                }

                Button(
                    enabled = !saving && !saved,
                    onClick = {
                        attempted = true
                        if (!validUrl || llmKey.isBlank() || model.isBlank()) {
                            return@Button
                        }
                        saving = true
                        error = null
                        scope.launch {
                            try {
                                if (!snapshot.ocrConfigured && mineruKey.isNotBlank()) {
                                    onSaveMineruKey(mineruKey.trim())
                                }
                                if (!snapshot.llmConfigured) {
                                    onSaveLlm(
                                        SetupConfiguration.llmProfile(
                                            snapshot = snapshot,
                                            baseUrl = baseUrl.trim(),
                                            key = llmKey.trim(),
                                            model = model.trim()
                                        )
                                    )
                                }
                                saved = true
                            } catch (_: Exception) {
                                error = context.getString(R.string.setup_save_failed)
                            } finally {
                                saving = false
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(spacing.sm))
                    }
                    Text(
                        stringResource(
                            when {
                                saved -> R.string.setup_config_saved
                                saving -> R.string.setup_saving
                                else -> R.string.setup_finish
                            }
                        )
                    )
                }
            }
        }
    }
}
