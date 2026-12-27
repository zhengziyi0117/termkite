package io.github.zhengziyi0117.termkite.ui.screens

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.ui.components.ListLeadingIcon
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow

private enum class AppLanguage(val tag: String, @StringRes val labelRes: Int) {
    SYSTEM("", R.string.shell_language_system),
    ENGLISH("en", R.string.shell_language_english),
    CHINESE("zh-CN", R.string.shell_language_chinese),
}

@Composable
internal fun appLanguageLabel(): String =
    if (LocalResources.current.configuration.locales[0]?.language == "zh") {
        stringResource(R.string.shell_language_chinese)
    } else {
        stringResource(R.string.shell_language_english)
    }

@Composable
internal fun AppLanguageSetting(shape: Shape) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        NativeAppLanguageSetting(shape)
    } else {
        LanguageSettingRow(shape, stringResource(R.string.shell_language_legacy))
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun NativeAppLanguageSetting(shape: Shape) {
    val manager = LocalContext.current.getSystemService(LocaleManager::class.java)
    if (manager == null) {
        LanguageSettingRow(shape, stringResource(R.string.shell_language_legacy))
        return
    }
    // LocalResources subscribes to configuration changes, including changes made in Android Settings.
    val resources = LocalResources.current
    val current = when (manager.applicationLocales.get(0)?.language) {
        "en" -> AppLanguage.ENGLISH
        "zh" -> AppLanguage.CHINESE
        else -> AppLanguage.SYSTEM
    }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    LanguageSettingRow(shape, resources.getString(current.labelRes)) { showPicker = true }
    if (showPicker) {
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text(stringResource(R.string.shell_language)) },
            text = {
                Column(Modifier.selectableGroup()) {
                    AppLanguage.entries.forEach { option ->
                        val changeLanguage = {
                            showPicker = false
                            if (option != current) {
                                manager.applicationLocales = LocaleList.forLanguageTags(option.tag)
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(
                                    selected = current == option,
                                    onClick = changeLanguage,
                                    role = Role.RadioButton,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected = current == option, onClick = null)
                            Text(stringResource(option.labelRes))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun LanguageSettingRow(shape: Shape, summary: String, onClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    ExpressiveGroupedRow(shape = shape, onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ListLeadingIcon(Icons.Outlined.Language)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.shell_language), style = MaterialTheme.typography.bodyMedium)
                Text(
                    summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}
