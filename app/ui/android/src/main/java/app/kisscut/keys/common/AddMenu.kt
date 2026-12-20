package app.kisscut.keys.common

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DriveFolderUpload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kisscut.keys.R
import app.kisscut.keys.ui.theme.StickerSizes
import app.kisscut.keys.ui.theme.StickerType
import app.kisscut.keys.ui.theme.StickersTheme

/**
 * What the + on the island offers on this screen (UI_SPEC, Adding). [onNewCollection] null hides that item
 * (inside a collection at the depth cap).
 */
data class AddMenu(
    val onPhotos: () -> Unit,
    val onFolder: () -> Unit,
    val onNewCollection: (() -> Unit)?,
)

/** The app-wide add actions behind the menu: the photo picker (into a collection, or Unsorted) and folder import. */
data class AddActions(
    val onPhotos: (collectionId: Long?) -> Unit = {},
    val onFolder: () -> Unit = {},
)

object AddMenuTags {
    const val MENU = "add:menu"
    const val PHOTOS = "add:photos"
    const val FOLDER = "add:folder"
    const val NEW_COLLECTION = "add:new-collection"
}

/** The open Add menu: a scrim that closes it, and the items in a card above the +. */
@Composable
internal fun BoxScope.AddMenuPopup(menu: AddMenu, onClose: () -> Unit) {
    val colors = StickersTheme.colors
    BackHandler(onBack = onClose)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose,
            ),
    )
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = colors.raised,
        shadowElevation = 8.dp,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .navigationBarsPadding()
            .padding(end = 20.dp, bottom = 20.dp + StickerSizes.NavBarHeight + 12.dp)
            .width(236.dp)
            .border(1.dp, colors.line, RoundedCornerShape(30.dp))
            .testTag(AddMenuTags.MENU),
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            fun pick(action: () -> Unit) = {
                onClose()
                action()
            }
            Item(Icons.Outlined.Image, R.string.add_photos, colors.violetIcon, AddMenuTags.PHOTOS, pick(menu.onPhotos))
            Item(
                Icons.Outlined.DriveFolderUpload,
                R.string.add_folder,
                colors.accentText,
                AddMenuTags.FOLDER,
                pick(menu.onFolder),
            )
            menu.onNewCollection?.let {
                Item(
                    Icons.Outlined.CreateNewFolder,
                    R.string.save_new_collection,
                    colors.danger,
                    AddMenuTags.NEW_COLLECTION,
                    pick(it),
                )
            }
        }
    }
}

@Composable
private fun Item(icon: ImageVector, label: Int, tint: Color, tag: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(tag),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(44.dp).background(tint.copy(alpha = 0.18f), CircleShape),
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        }
        Text(
            stringResource(label),
            style = StickerType.Heading.copy(fontSize = 17.sp),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
