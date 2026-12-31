package app.saveit

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import saveit.core.Choice

val PAGE = 720.dp
val EDGE = 14.dp
val TILE_WIDTH = 56.dp
val TILE_HEIGHT = 48.dp

/** One block of a segmented group: wide corners at the ends of the group, tight ones inside. */
fun segment(index: Int, count: Int): Shape {
    val top = if (index == 0) 24.dp else 6.dp
    val bottom = if (index == count - 1) 24.dp else 6.dp
    return RoundedCornerShape(top, top, bottom, bottom)
}

@Composable
fun Segment(index: Int, count: Int, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.fillMaxWidth().clip(segment(index, count)).background(MaterialTheme.colorScheme.surfaceContainerLowest), content = content)

@Composable
fun Glyph(@DrawableRes icon: Int, tint: Color = LocalContentColor.current, modifier: Modifier = Modifier) = Icon(painterResource(icon), null, modifier, tint)

@Composable
fun Action(@DrawableRes icon: Int, @StringRes label: Int, tint: Color = LocalContentColor.current, onClick: () -> Unit) =
    IconButton(onClick, Modifier.size(48.dp)) { Icon(painterResource(icon), stringResource(label), tint = tint) }

@Composable
fun Tile(@DrawableRes icon: Int, fill: Color, on: Color, shape: Shape = RoundedCornerShape(16.dp), width: Dp = TILE_WIDTH) =
    Box(Modifier.size(width, TILE_HEIGHT).clip(shape).background(fill), Alignment.Center) { Glyph(icon, on) }

@Composable
fun GroupTitle(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 28.dp, bottom = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
)

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, @DrawableRes icon: Int? = null, onClick: () -> Unit) =
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled, colors = ButtonDefaults.buttonColors(disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant)) { Label(text, icon) }

@Composable
fun QuietButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    FilledTonalButton(onClick, modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled) { Text(text) }

/** For the end or the foot of a row. */
@Composable
fun SmallButton(text: String, strong: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val padding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
    if (strong) Button(onClick, Modifier.heightIn(min = 48.dp), enabled = enabled, contentPadding = padding) { Text(text) }
    else FilledTonalButton(onClick, Modifier.heightIn(min = 48.dp), enabled = enabled, contentPadding = padding) { Text(text) }
}

@Composable
fun Label(text: String, @DrawableRes icon: Int?) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    icon?.let { Glyph(it, modifier = Modifier.size(20.dp)) }
    Text(text, textAlign = TextAlign.Center)
}

/** Lilac when on, like every hidden file. */
@Composable
fun HideSwitch(@StringRes title: Int, on: Boolean, modifier: Modifier = Modifier, explain: Boolean = true, onChange: (Boolean) -> Unit) {
    val hidden = LocalFormats.current.hidden
    Row(
        modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 64.dp).padding(14.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        if (explain) Tile(R.drawable.ic_hidden, if (on) hidden.fill else MaterialTheme.colorScheme.surfaceContainerHigh, if (on) hidden.on else MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            if (explain) Text(stringResource(R.string.hide_text), style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Heading), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, null)
    }
}

/** How a choice looks everywhere in the app. */
class Format(@param:DrawableRes val icon: Int, val ink: Ink, val round: Boolean)

@Composable
fun format(choice: Choice, hidden: Boolean): Format {
    val colors = LocalFormats.current
    val audio = choice is Choice.Audio
    return Format(
        if (hidden) R.drawable.ic_hidden else if (audio) R.drawable.ic_audio else if (choice is Choice.Photo) R.drawable.ic_photo else R.drawable.ic_video,
        if (hidden) colors.hidden else if (audio) colors.audio else colors.video, audio,
    )
}

/** Covers the part that has arrived, from the start side. */
fun DrawScope.arrived(color: Color, part: Float) {
    val wide = size.width * part
    drawRect(color, Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - wide else 0f, 0f), Size(wide, size.height))
}
