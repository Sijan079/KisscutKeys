package app.kisscut.keys.folder

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kisscut.keys.R
import app.kisscut.keys.common.CircleIconButton
import app.kisscut.keys.common.HintStyle
import app.kisscut.keys.common.LimePill
import app.kisscut.keys.common.SectionStyle
import app.kisscut.keys.shared.core.folder.PlannedFolder
import app.kisscut.keys.ui.theme.StickerType
import app.kisscut.keys.ui.theme.StickersTheme

object FolderImportTags {
    const val SCREEN = "folder-import"
    const val BACK = "folder-import:back"
    const val CHANGE = "folder-import:change"
    const val NAME = "folder-import:name"
    const val READING = "folder-import:reading"
    const val NEW = "folder-import:new"
    const val SAVED = "folder-import:saved"
    const val DELETE = "folder-import:delete"
    const val IMPORT = "folder-import:import"
    const val DONE = "folder-import:done"
    const val ERROR = "folder-import:error"

    fun folder(path: List<String>) = "folder-import:folder:${path.joinToString("/")}"
}

data class FolderImportActions(
    val onBack: () -> Unit = {},
    val onChange: () -> Unit = {},
    val onDeleteOriginals: (Boolean) -> Unit = {},
    val onImport: () -> Unit = {},
)

/**
 * Import a folder (UI_SPEC, Adding): the folder, the collections it becomes, how many stickers are new, the
 * Delete originals switch and Import. After the import the same screen shows what happened, with Done.
 */
@Composable
fun FolderImportScreen(state: FolderImportUiState, actions: FolderImportActions) {
    val busy = state.phase == FolderImportPhase.IMPORTING
    BackHandler(enabled = !busy, onBack = actions.onBack)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // Shown over the app: touches must not reach the screen behind.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag(FolderImportTags.SCREEN),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (!busy) {
                    CircleIconButton(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        stringResource(R.string.cd_back),
                        actions.onBack,
                        Modifier.testTag(FolderImportTags.BACK),
                    )
                }
                Text(
                    stringResource(R.string.folder_import_title),
                    style = StickerType.Title.copy(fontSize = 26.sp, letterSpacing = (-0.5).sp),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.semantics { heading() },
                )
            }
            FolderCard(state.folderName, canChange = !busy && state.phase != FolderImportPhase.DONE, actions.onChange)
            when (state.phase) {
                FolderImportPhase.SCANNING -> Reading(state.scanned)
                FolderImportPhase.ERROR -> Line(stringResource(R.string.folder_import_error), FolderImportTags.ERROR)
                else -> Plan(state, actions)
            }
        }
        Box(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 20.dp)) {
            when (state.phase) {
                FolderImportPhase.DONE -> LimePill(
                    stringResource(R.string.folder_import_done),
                    actions.onBack,
                    Modifier.fillMaxWidth().testTag(FolderImportTags.DONE),
                )
                FolderImportPhase.IMPORTING -> LimePill(
                    stringResource(R.string.folder_import_importing, state.imported, state.newCount + state.savedCount),
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.fillMaxWidth().testTag(FolderImportTags.IMPORT),
                )
                else -> LimePill(
                    stringResource(R.string.folder_import_button, state.newCount),
                    actions.onImport,
                    enabled = state.canImport,
                    modifier = Modifier.fillMaxWidth().testTag(FolderImportTags.IMPORT),
                )
            }
        }
    }
}

@Composable
private fun FolderCard(name: String, canChange: Boolean, onChange: () -> Unit) {
    val colors = StickersTheme.colors
    Card {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.heightIn(min = 68.dp).padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(40.dp).background(colors.violet.copy(alpha = 0.18f), CircleShape),
            ) {
                Icon(Icons.Outlined.Folder, contentDescription = null, tint = colors.violetIcon)
            }
            Text(
                name,
                style = StickerType.Heading.copy(fontSize = 17.sp),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).testTag(FolderImportTags.NAME),
            )
            if (canChange) {
                TextButton(onClick = onChange, modifier = Modifier.testTag(FolderImportTags.CHANGE)) {
                    Text(
                        stringResource(R.string.folder_import_change),
                        style = StickerType.Label.copy(fontSize = 14.sp, fontWeight = FontWeight(800)),
                        color = colors.accentText,
                    )
                }
            }
        }
    }
}

@Composable
private fun Reading(count: Int) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .padding(top = 12.dp)
            .semantics(mergeDescendants = true) {}
            .testTag(FolderImportTags.READING),
    ) {
        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = StickersTheme.colors.accentText)
        Text(
            pluralStringResource(R.plurals.folder_import_reading, count, count),
            style = StickerType.Body,
            color = StickersTheme.colors.muted,
        )
    }
}

@Composable
private fun Plan(state: FolderImportUiState, actions: FolderImportActions) {
    val done = state.result
    if (state.folders.isEmpty() && done == null) {
        Line(stringResource(R.string.folder_import_empty), FolderImportTags.ERROR)
        return
    }
    if (state.folders.isNotEmpty()) {
        Text(
            stringResource(R.string.folder_import_becomes),
            style = SectionStyle,
            color = StickersTheme.colors.muted,
            modifier = Modifier.padding(top = 8.dp),
        )
        Card {
            Column(Modifier.padding(vertical = 6.dp)) {
                state.folders.forEach { FolderRow(it) }
            }
        }
    }
    Card {
        Row(Modifier.padding(vertical = 14.dp)) {
            Stat(
                done?.added ?: state.newCount,
                if (done == null) R.string.folder_import_new else R.string.folder_import_added,
                FolderImportTags.NEW,
                MaterialTheme.colorScheme.onSurface,
            )
            Box(Modifier.size(width = 1.dp, height = 48.dp).background(StickersTheme.colors.line))
            Stat(
                done?.alreadySaved ?: state.savedCount,
                R.string.folder_import_saved,
                FolderImportTags.SAVED,
                savedColor(done?.alreadySaved ?: state.savedCount),
            )
        }
    }
    if (done == null) {
        Card {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .toggleable(
                        value = state.deleteOriginals,
                        enabled = state.phase == FolderImportPhase.READY,
                        role = Role.Switch,
                        onValueChange = actions.onDeleteOriginals,
                    )
                    .padding(horizontal = 16.dp)
                    .testTag(FolderImportTags.DELETE),
            ) {
                Text(
                    stringResource(R.string.folder_import_delete),
                    style = StickerType.Body,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = state.deleteOriginals, onCheckedChange = null)
            }
        }
    } else {
        if (done.failed > 0) Line(pluralStringResource(R.plurals.folder_import_failed, done.failed, done.failed))
        if (done.notDeleted > 0) {
            Line(pluralStringResource(R.plurals.folder_import_not_deleted, done.notDeleted, done.notDeleted))
        }
    }
}

@Composable
private fun FolderRow(folder: PlannedFolder) {
    val colors = StickersTheme.colors
    val top = folder.depth == 1
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 16.dp + 22.dp * (folder.depth - 1), end = 16.dp)
            .testTag(FolderImportTags.folder(folder.path)),
    ) {
        Icon(
            Icons.Outlined.Folder,
            contentDescription = null,
            tint = if (top) colors.accentText else colors.violetIcon,
            modifier = Modifier.size(20.dp),
        )
        Text(
            folder.name,
            style = StickerType.Body.copy(fontWeight = FontWeight(if (top) 800 else 700)),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(folder.newCount.toString(), style = HintStyle, color = colors.muted)
    }
}

@Composable
private fun RowScope.Stat(value: Int, label: Int, tag: String, color: Color) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {}.testTag(tag),
    ) {
        Text(value.toString(), style = StickerType.Title.copy(fontSize = 24.sp), color = color)
        Text(stringResource(label), style = HintStyle, color = StickersTheme.colors.muted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Line(text: String, tag: String? = null) = Text(
    text,
    style = StickerType.Body,
    color = StickersTheme.colors.muted,
    modifier = Modifier.padding(top = 8.dp).then(if (tag != null) Modifier.testTag(tag) else Modifier),
)

@Composable
private fun Card(content: @Composable () -> Unit) = Surface(
    shape = RoundedCornerShape(26.dp),
    color = MaterialTheme.colorScheme.surface,
    modifier = Modifier.fillMaxWidth(),
    content = content,
)

/** Already saved is in the danger color only when it is not zero. */
@Composable
private fun savedColor(count: Int): Color =
    if (count > 0) StickersTheme.colors.danger else StickersTheme.colors.muted
