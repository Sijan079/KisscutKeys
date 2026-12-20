package app.kisscut.keys.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kisscut.keys.R
import app.kisscut.keys.common.CircleIconButton
import app.kisscut.keys.ui.theme.StickerSizes
import app.kisscut.keys.ui.theme.StickerType
import app.kisscut.keys.ui.theme.StickersTheme

/** A Settings page under the main one: back button and title, then its groups, scrolling. No floating nav. */
@Composable
internal fun SettingsSubpage(title: Int, tag: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag(tag)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            CircleIconButton(
                Icons.AutoMirrored.Outlined.ArrowBack,
                stringResource(R.string.cd_back),
                onBack,
                Modifier.testTag(SettingsTags.BACK),
            )
            Text(
                stringResource(title),
                style = StickerType.Title.copy(fontSize = 26.sp, letterSpacing = (-0.5).sp),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.semantics { heading() },
            )
        }
        content()
    }
}

@Composable
internal fun SectionTitle(text: String) = Text(
    text,
    style = StickerType.Heading,
    color = MaterialTheme.colorScheme.onBackground,
    modifier = Modifier.padding(top = 6.dp).semantics { heading() },
)

@Composable
internal fun Group(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

/** A tappable row with a violet icon tile, a title, an optional value on the right and a chevron. */
@Composable
internal fun ActionRow(icon: ImageVector, title: Int, tag: String, onClick: () -> Unit, value: String? = null) {
    val colors = StickersTheme.colors
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().testTag(tag),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            IconTile(icon)
            Text(
                stringResource(title),
                style = StickerType.Body,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (!value.isNullOrEmpty()) Text(value, style = StickerType.Label, color = colors.muted)
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = colors.muted)
        }
    }
}

/** A title with its value on the right, in [danger] color when something needs fixing; tappable with [onClick]. */
@Composable
internal fun ValueRow(
    title: Int,
    value: String,
    tag: String = "",
    danger: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val colors = StickersTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .then(if (tag.isNotEmpty()) Modifier.testTag(tag) else Modifier),
    ) {
        Text(
            stringResource(title),
            style = StickerType.Body,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            value,
            style = StickerType.Label,
            color = if (danger) colors.danger else colors.muted,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 200.dp),
        )
        if (onClick != null) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = colors.muted)
        }
    }
}

@Composable
internal fun IconTile(icon: ImageVector) {
    val colors = StickersTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        // A soft violet tile behind a violet icon (Settings board).
        modifier = Modifier.size(40.dp).background(colors.violet.copy(alpha = 0.18f), RoundedCornerShape(12.dp)),
    ) {
        Icon(icon, contentDescription = null, tint = colors.violetIcon, modifier = Modifier.size(22.dp))
    }
}

/** Start indent of a setting that belongs to the one above it (Suggestions under Autocorrect). */
internal val NESTED_INDENT = 48.dp

/** Where the tree line of a nested row runs down, and where it turns into the row. */
private val BRANCH_X = 22.dp
private val BRANCH_END = 38.dp

/** The line starts this far up, inside the row above, so it hangs from that row's title. */
private val BRANCH_REACH = 14.dp

/** Where the line turns into a nested block whose title sits at its top (not its middle). */
internal val BRANCH_TITLE_MID = 20.dp

/**
 * The tree line of a nested setting: it runs down from the row above and turns right into this one, at [turnAt]
 * from the top, or halfway down when null.
 */
internal fun Modifier.branch(color: Color, turnAt: Dp? = null) = drawBehind {
    val x = BRANCH_X.toPx()
    val turn = turnAt?.toPx() ?: (size.height / 2)
    val stroke = 1.5.dp.toPx()
    drawLine(color, Offset(x, -BRANCH_REACH.toPx()), Offset(x, turn), stroke, StrokeCap.Round)
    drawLine(color, Offset(x, turn), Offset(BRANCH_END.toPx(), turn), stroke, StrokeCap.Round)
}

/**
 * A row with a title and a switch; the whole row toggles it. A [nested] row is indented under the one above, with
 * no divider between them: a line runs down from the row above and turns into this one, like a tree.
 */
@Composable
internal fun SwitchRow(
    title: Int,
    checked: Boolean,
    tag: String,
    nested: Boolean = false,
    onChange: (Boolean) -> Unit,
) {
    val branch = StickersTheme.colors.muted
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (nested) Modifier.branch(branch) else Modifier)
            .heightIn(min = 56.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(start = if (nested) NESTED_INDENT else 16.dp, end = 16.dp)
            .testTag(tag),
    ) {
        Text(
            stringResource(title),
            style = StickerType.Body,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        // The row handles the tap and TalkBack; the switch only shows the state.
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A segmented choice; the selected segment uses the inverted fill. */
@Composable
internal fun <T> Segments(options: List<Pair<T, Int>>, selected: T, tag: (T) -> String, onPick: (T) -> Unit) {
    val colors = StickersTheme.colors
    Surface(shape = RoundedCornerShape(26.dp), color = colors.raised, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((mode, label) in options) {
                val on = mode == selected
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = StickerSizes.MinTouchTarget)
                        .background(
                            if (on) MaterialTheme.colorScheme.inverseSurface else colors.raised,
                            RoundedCornerShape(22.dp),
                        )
                        .selectable(selected = on, role = Role.RadioButton) { onPick(mode) }
                        .testTag(tag(mode)),
                ) {
                    Text(
                        stringResource(label),
                        style = StickerType.Button,
                        color = if (on) MaterialTheme.colorScheme.inverseOnSurface else colors.muted,
                    )
                }
            }
        }
    }
}
