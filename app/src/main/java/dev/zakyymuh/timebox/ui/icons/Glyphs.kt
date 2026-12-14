package dev.zakyymuh.timebox.ui.icons

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Grass
import androidx.compose.material.icons.rounded.HeartBroken
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.zakyymuh.timebox.core.feed.PostKind
import dev.zakyymuh.timebox.core.location.Location
import dev.zakyymuh.timebox.ui.common.RoundButton
import dev.zakyymuh.timebox.ui.theme.Fresh

/**
 * papacti's one icon set: Material Symbols, rounded, so nothing is an emoji standing in for
 * an icon. Named for what they mean here, not for what they draw.
 */
object Glyphs {
    val Back = Icons.AutoMirrored.Rounded.ArrowBack
    val Forward = Icons.AutoMirrored.Rounded.ArrowForward
    val Previous = Icons.AutoMirrored.Rounded.KeyboardArrowLeft
    val Next = Icons.AutoMirrored.Rounded.KeyboardArrowRight
    val Close = Icons.Rounded.Close
    val Check = Icons.Rounded.Check
    val Star = Icons.Rounded.Star
    val StarOutline = Icons.Rounded.StarBorder
    val Indoor = Icons.Rounded.Home
    val Farm = Icons.Rounded.Grass
    val Plant = Icons.Rounded.LocalFlorist
    val Seedling = Icons.Rounded.Eco
    val Sale = Icons.Rounded.Sell
    val Sold = Icons.Rounded.Payments
    val Move = Icons.Rounded.SwapHoriz
    val Died = Icons.Rounded.HeartBroken
    val Breed = Icons.Rounded.Favorite
    val Dictionary = Icons.AutoMirrored.Rounded.MenuBook
    val Calendar = Icons.Rounded.CalendarMonth
    val Water = Icons.Rounded.WaterDrop
    val Soil = Icons.Rounded.Terrain
    val Light = Icons.Rounded.WbSunny
    val History = Icons.Rounded.History
    val Camera = Icons.Rounded.PhotoCamera
    val AddPhoto = Icons.Rounded.AddAPhoto
    val Gallery = Icons.Rounded.PhotoLibrary
    val Unlock = Icons.Rounded.LockOpen
    val Sort = Icons.Rounded.SwapVert
    val Fact = Icons.Rounded.Lightbulb
    val Note = Icons.Rounded.EditNote
    val Search = Icons.Rounded.Search
    val Test = Icons.Rounded.Science
    val Checks = Icons.AutoMirrored.Rounded.ListAlt
    val Reset = Icons.Rounded.Refresh
    val Share = Icons.Rounded.Share
    val More = Icons.Rounded.MoreHoriz
    val Edit = Icons.Rounded.Edit
    val Settings = Icons.Rounded.Settings
    val Habitat = Icons.Rounded.Landscape
    val Add = Icons.Rounded.Add
    val Help = Icons.AutoMirrored.Rounded.HelpOutline
    val Menu = Icons.Rounded.Menu
    val Expand = Icons.Rounded.ExpandMore
    val Collapse = Icons.Rounded.ExpandLess
}

/** The place's icon: a house for Indoor, grass for the Farm. */
val Location.vector: ImageVector
    get() = when (this) {
        Location.INDOOR -> Glyphs.Indoor
        Location.FARM -> Glyphs.Farm
    }

/** Each kind of home-feed post, by its icon. */
val PostKind.vector: ImageVector
    get() = when (this) {
        PostKind.NEW -> Glyphs.Plant
        PostKind.FOR_SALE -> Glyphs.Sale
        PostKind.SOLD -> Glyphs.Sold
        PostKind.MOVED -> Glyphs.Move
        PostKind.DIED -> Glyphs.Died
    }

/** One icon, [size] square; decorative unless it has a [description]. */
@Composable
fun Glyph(icon: ImageVector, modifier: Modifier = Modifier, tint: Color = Fresh.Ink, size: Dp = 22.dp, description: String? = null) {
    Icon(icon, contentDescription = description, tint = tint, modifier = modifier.size(size))
}

/** A round button with one icon, the icon set's version of [RoundButton]. */
@Composable
fun IconButtonRound(
    icon: ImageVector,
    onClick: () -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    container: Color = Fresh.Card,
    tint: Color = Fresh.Ink,
    size: Dp = 48.dp,
) {
    RoundButton(onClick = onClick, modifier = modifier, container = container, size = size, description = description) {
        Glyph(icon, tint = tint, size = size * 0.46f)
    }
}
