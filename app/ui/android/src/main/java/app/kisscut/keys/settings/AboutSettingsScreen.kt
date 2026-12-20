package app.kisscut.keys.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.kisscut.keys.R
import app.kisscut.keys.ui.theme.StickerType
import app.kisscut.keys.ui.theme.StickersTheme

/** Settings, About (docs/UI_SPEC.md): the app name and version, then Open-source licenses. */
@Composable
fun AboutSettingsScreen(actions: SettingsActions, version: String) {
    SettingsSubpage(R.string.settings_about, SettingsTags.PAGE_ABOUT, actions.onBack) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().testTag(SettingsTags.VERSION),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.app_name),
                    style = StickerType.Heading,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (version.isNotEmpty()) {
                    Text(
                        stringResource(R.string.settings_version, version),
                        style = StickerType.Body,
                        color = StickersTheme.colors.muted,
                    )
                }
            }
        }
        Group {
            ActionRow(Icons.Outlined.Description, R.string.settings_licenses, SettingsTags.LICENSES, actions.onLicenses)
        }
    }
}
