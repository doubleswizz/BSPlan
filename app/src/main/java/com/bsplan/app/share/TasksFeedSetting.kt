package com.bsplan.app.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.bsplan.app.data.datastore.GlobalAppSettings
import com.bsplan.app.data.db.KvProxy
import com.bsplan.app.ui.components.EInkToggle
import com.bsplan.app.ui.components.SettingCard
import com.bsplan.app.ui.theme.EInkTheme

/**
 * Preferences card "Tasks feed for other apps".
 * Off by default so other installed apps cannot read task text unless the user opts in.
 */
@Composable
fun TasksFeedSetting() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(GlobalAppSettings.current.tasksFeedEnabled) }

    SettingCard(
        title = "Tasks feed for other apps",
        description = "Let launchers, widgets and other apps on this tablet read your task text and " +
            "due dates (read-only). Off by default; BSPlan's sleep screen and daily notes always work."
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (enabled) "Shared (read-only)" else "Off",
                fontSize = EInkTheme.Typography.bodyMedium,
                color = EInkTheme.Colors.darkGray
            )
            EInkToggle(
                checked = enabled,
                onCheckedChange = { on ->
                    enabled = on
                    KvProxy(context).setAppSettings(GlobalAppSettings.current.copy(tasksFeedEnabled = on))
                    runCatching { context.contentResolver.notifyChange(TasksFeedContract.BASE_URI, null) }
                }
            )
        }
    }
}
