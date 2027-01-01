package app.saveit

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import saveit.core.Choice
import saveit.core.Failure
import saveit.core.Instagram
import saveit.core.ListedVideo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadSheet(sheet: Sheet, model: MainViewModel, actions: Actions) {
    ModalBottomSheet(model::close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { SheetContent(sheet, model, actions) }
}

@Composable
internal fun SheetContent(sheet: Sheet, model: MainViewModel, actions: Actions) = AnimatedContent(
    sheet, contentKey = { it::class },
    transitionSpec = { fadeIn(tween(220, 60)) togetherWith fadeOut(tween(90)) using SizeTransform { _, _ -> tween(250) } }, label = "sheet",
) { shown ->
    fun start(videos: List<ListedVideo>, choice: Choice, hidden: Boolean) { model.download(videos, choice, hidden); actions.started() }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        when (shown) {
            is Sheet.Reading -> Reading()
            is Sheet.Pick -> Pick(shown, model.hideNew) { choice, hidden -> start(listOf(ListedVideo(shown.url, shown.details.title, shown.part, shown.details.photo)), choice, hidden) }
            is Sheet.PickMany -> Many(shown, model, ::start)
            is Sheet.Failed -> Failed(shown, model, actions)
        }
    }
}

// Turning the phone builds the screen anew. What was chosen has to survive that, above all "hide".
private val ChoiceSaver = Saver<Choice, Int>(
    { when (it) { is Choice.Video -> it.lines ?: 0; Choice.Audio -> -1; Choice.Photo -> -2 } },
    { when (it) { 0 -> Choice.Video(null); -1 -> Choice.Audio; -2 -> Choice.Photo; else -> Choice.Video(it) } },
)
private val PickedSaver = Saver<Set<String>, ArrayList<String>>({ ArrayList(it) }, { it.toSet() })

/** Has the outline of what comes next, so the sheet does not jump. */
@Composable
private fun Reading() = Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp), Arrangement.spacedBy(16.dp)) {
    Text(stringResource(R.string.reading), Modifier.padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleLarge)
    LinearProgressIndicator(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
    @Composable fun Blank(height: Dp) = Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Blank(76.dp); Blank(76.dp) }
}

@Composable
private fun ColumnScope.Pick(sheet: Sheet.Pick, hide: Boolean, onStart: (Choice, Boolean) -> Unit) {
    var choice by rememberSaveable(stateSaver = ChoiceSaver) { mutableStateOf(if (sheet.details.photo) Choice.Photo else Choice.Video(null)) }
    var hidden by rememberSaveable { mutableStateOf(hide) }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp), Arrangement.spacedBy(4.dp)) {
            Text(sheet.details.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            sheet.details.seconds?.let { Text(length(it), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
        }
        Column(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) {
            @Composable fun Wide(it: Choice, title: Int, text: String?) = Option(choice == it, format(it, hidden), RoundedCornerShape(24.dp), { choice = it }, Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Glyph(when (it) { is Choice.Video -> R.drawable.ic_video; Choice.Audio -> R.drawable.ic_audio; Choice.Photo -> R.drawable.ic_photo })
                    Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    text?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                }
            }
            val qualities = sheet.details.qualities
            if (sheet.details.photo) Wide(Choice.Photo, R.string.photo, null)
            else Wide(Choice.Video(null), R.string.best, qualities.maxOrNull()?.let { stringResource(R.string.lines, it) })
            if (qualities.isNotEmpty()) BoxWithConstraints {
                val tight = maxWidth / LocalDensity.current.fontScale < 280.dp
                val columns = when { tight -> 2; qualities.size <= 4 -> qualities.size; qualities.size <= 6 -> 3; else -> 4 }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    qualities.chunked(columns).forEach { line -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        line.forEach { lines ->
                            val it = Choice.Video(lines)
                            Option(choice == it, format(it, hidden), RoundedCornerShape(24.dp), { choice = it }, Modifier.weight(1f)) {
                                Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(stringResource(R.string.lines, lines), style = MaterialTheme.typography.titleLarge, maxLines = 1)
                                    Text(stringResource(lines.name()), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                }
                            }
                        }
                    } }
                }
            }
            if (sheet.audio && !sheet.details.photo && !sheet.details.silent) Wide(Choice.Audio, R.string.audio, null)
        }
        HideSwitch(R.string.hide, hidden, Modifier.padding(top = 4.dp).clip(RoundedCornerShape(24.dp))) { hidden = it }
    }
    BigButton(stringResource(R.string.download), Modifier.navigationBarsPadding().padding(top = 8.dp, bottom = 16.dp), icon = R.drawable.ic_get) { onStart(choice, hidden) }
}

private fun length(seconds: Int): String = DateUtils.formatElapsedTime(seconds.toLong()).removePrefix("0")

private fun Int.name() = when {
    this >= 4320 -> R.string.lines_8k
    this >= 2160 -> R.string.lines_4k
    this >= 1440 -> R.string.lines_qhd
    this >= 1080 -> R.string.lines_full_hd
    this >= 720 -> R.string.lines_hd
    else -> R.string.lines_sd
}

/** Fills with the colour of what it would save. */
@Composable
private fun Option(on: Boolean, look: Format, shape: Shape, onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val fill by animateColorAsState(if (on) look.ink.fill else MaterialTheme.colorScheme.surfaceContainerHigh, tween(200), label = "fill")
    val ink by animateColorAsState(if (on) look.ink.on else MaterialTheme.colorScheme.onSurface, tween(200), label = "ink")
    val edge by animateColorAsState(if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainerHigh, tween(200), label = "edge")
    Box(
        modifier.clip(shape).background(edge).padding(2.dp).clip(shape).background(fill).selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 52.dp),
        contentAlignment = Alignment.CenterStart,
    ) { CompositionLocalProvider(LocalContentColor provides ink, content = content) }
}

@Composable
private fun ColumnScope.Many(sheet: Sheet.PickMany, model: MainViewModel, start: (List<ListedVideo>, Choice, Boolean) -> Unit) {
    var picked by rememberSaveable(sheet.url, stateSaver = PickedSaver) { mutableStateOf(sheet.picked) }
    var choice by rememberSaveable(stateSaver = ChoiceSaver) { mutableStateOf<Choice>(Choice.Video(null)) }
    var hidden by rememberSaveable { mutableStateOf(model.hideNew) }
    if (sheet.videos.isEmpty()) {
        Text(stringResource(R.string.empty_list), Modifier.padding(start = 8.dp, end = 8.dp, bottom = 32.dp).navigationBarsPadding(), style = MaterialTheme.typography.titleLarge)
        return
    }
    val video = LocalFormats.current.video
    @Composable fun Check(label: String, on: Boolean, shape: Shape, strong: Boolean = false, photo: Boolean = false, change: (Boolean) -> Unit) {
        val fill by animateColorAsState(if (on && !strong) video.wash else MaterialTheme.colorScheme.surfaceContainerLowest, tween(150), label = "check")
        Row(
            Modifier.fillMaxWidth().clip(shape).background(if (strong) MaterialTheme.colorScheme.surfaceContainerLow else fill).toggleable(on, role = Role.Checkbox, onValueChange = change)
                .heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Checkbox(on, null, colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary, checkmarkColor = MaterialTheme.colorScheme.onPrimary))
            Text(label, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = if (strong) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge)
            if (photo) Icon(painterResource(R.drawable.ic_photo), stringResource(R.string.photo), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val all = picked.size == sheet.videos.size
    Check(stringResource(R.string.select_all), all, CircleShape, strong = true) { picked = if (it) sheet.videos.map(ListedVideo::key).toSet() else emptySet() }
    @Composable fun More() = Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
        sheet.failure?.let { Text(stringResource(it.text()), Modifier.padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error) }
        QuietButton(stringResource(R.string.load_more), enabled = !sheet.loading, onClick = model::loadMore)
        if (sheet.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    // Each video has its own qualities, so these are upper limits.
    val choices = listOf(Choice.Video(null), Choice.Video(1080), Choice.Video(720), Choice.Video(480), Choice.Audio)
    @Composable fun HowToSave() = Column {
        if (!sheet.videos.all(ListedVideo::photo)) {
            Text(stringResource(R.string.highest_quality), Modifier.padding(horizontal = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
            FlowRow(Modifier.padding(top = 8.dp).selectableGroup(), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
                choices.forEach {
                    Option(choice == it, format(it, hidden), CircleShape, { choice = it }) {
                        Text(when (it) {
                            is Choice.Video -> it.lines?.let { lines -> stringResource(R.string.lines, lines) } ?: stringResource(R.string.best)
                            else -> stringResource(R.string.audio)
                        }, Modifier.padding(horizontal = 14.dp), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        HideSwitch(R.string.hide, hidden, Modifier.clip(RoundedCornerShape(24.dp)), explain = false) { hidden = it }
    }
    // On a phone that lies on its side, all of this together would leave no room for the list.
    val low = LocalConfiguration.current.screenHeightDp / LocalDensity.current.fontScale < 480
    fun change(it: ListedVideo, on: Boolean) { picked = if (on) picked + it.key else picked - it.key }
    if (sheet.videos.any { it.thumbnail != null }) LazyVerticalGrid(
        GridCells.Adaptive(96.dp), Modifier.weight(1f, fill = false).padding(top = 4.dp).clip(RoundedCornerShape(16.dp)),
        rememberLazyGridState(sheet.videos.indexOfFirst { it.key in sheet.picked }.coerceAtLeast(0)),
        verticalArrangement = Arrangement.spacedBy(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        gridItems(sheet.videos, { it.key }) { Picture(it, it.key in picked) { on -> change(it, on) } }
        if (sheet.more) item(span = { GridItemSpan(maxLineSpan) }) { More() }
        if (low) item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.padding(top = 10.dp)) { HowToSave() } }
    } else LazyColumn(Modifier.weight(1f, fill = false).padding(top = 4.dp).clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        itemsIndexed(sheet.videos, { _, it -> it.key }) { index, it ->
            Check(it.title, it.key in picked, segment(index, sheet.videos.size), photo = it.photo) { on -> change(it, on) }
        }
        if (sheet.more) item { More() }
        if (low) item { Box(Modifier.padding(top = 10.dp)) { HowToSave() } }
    }
    Column(Modifier.padding(top = 14.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
        if (!low) HowToSave()
        BigButton(if (picked.isEmpty()) stringResource(R.string.pick_some) else stringResource(R.string.download_count, picked.size), enabled = picked.isNotEmpty(), icon = R.drawable.ic_get.takeIf { picked.isNotEmpty() }) {
            start(sheet.videos.filter { it.key in picked }, choice, hidden)
        }
    }
}

/** Names like "Summer 7" say nothing, so these are chosen by eye. The tick and the edge both show the choice. */
@Composable
private fun Picture(item: ListedVideo, on: Boolean, change: (Boolean) -> Unit) {
    val ink = LocalFormats.current.video
    val shape = RoundedCornerShape(16.dp)
    val (icon, kind) = when { item.photo -> R.drawable.ic_photo to R.string.photo; item.post -> R.drawable.ic_post to R.string.post; else -> R.drawable.ic_video to R.string.video }
    val time = item.seconds?.takeIf { !item.photo }?.let(::length)
    val name = listOfNotNull(item.title, stringResource(kind), time).joinToString()
    val picture by produceState(item.thumbnail?.let(Pictures::ready), item.thumbnail) { if (value == null) value = item.thumbnail?.let { Pictures.load(it) } }
    val edge by animateColorAsState(if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainerHigh, tween(150), label = "edge")
    Box(
        Modifier.aspectRatio(3f / 4).clip(shape).background(edge).toggleable(on, role = Role.Checkbox, onValueChange = change).semantics { contentDescription = name }
            .padding(if (on) 4.dp else 0.dp).clip(if (on) RoundedCornerShape(12.dp) else shape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Glyph(icon, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.align(Alignment.Center))
        // The same dark ink over every picture, or the marks would vanish on a bright one.
        Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(26.dp).clip(CircleShape).background(if (on) ink.fill else ink.on.copy(alpha = .6f)).border(2.dp, if (on) ink.on else ink.fill, CircleShape), Alignment.Center) {
            if (on) Glyph(R.drawable.ic_check, ink.on, Modifier.size(18.dp))
        }
        Row(
            Modifier.align(Alignment.BottomStart).padding(6.dp).clip(CircleShape).background(ink.on.copy(alpha = .8f)).padding(horizontal = 8.dp, vertical = 4.dp).clearAndSetSemantics {},
            Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
        ) {
            Glyph(icon, ink.fill, Modifier.size(16.dp))
            time?.let { Text(it, color = ink.fill, maxLines = 1, style = MaterialTheme.typography.labelMedium) }
        }
    }
}

@Composable
private fun ColumnScope.Failed(sheet: Sheet.Failed, model: MainViewModel, actions: Actions) = Column(
    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp), Arrangement.spacedBy(8.dp),
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Tile(R.drawable.ic_alert, colors.errorContainer, colors.onErrorContainer)
        val noStory = sheet.failure == Failure.GONE && Instagram.stories(sheet.url) != null
        Text(stringResource(if (noStory) R.string.no_story else sheet.failure.text()), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Assertive }, style = MaterialTheme.typography.titleLarge)
    }
    val site = Site.of(sheet.url)
    val again = sheet.failure != Failure.GONE && sheet.failure != Failure.UNSUPPORTED
    var main = true // The first button is the one most likely to help.
    @Composable fun Step(text: Int, enabled: Boolean = true, onClick: () -> Unit) {
        if (main) BigButton(stringResource(text), enabled = enabled, onClick = onClick) else QuietButton(stringResource(text), enabled = enabled, onClick = onClick)
        main = false
    }
    if (sheet.failure == Failure.SIGN_IN && site != null) {
        Text(stringResource(R.string.sign_in_note), Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Step(R.string.sign_in) { actions.signIn(site, sheet.url.takeIf { sheet.item == null }) }
    }
    if (sheet.failure == Failure.SITE_CHANGED) {
        engineText(model.engine)?.let { Text(it, Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = colors.onSurfaceVariant) }
        Step(R.string.update_engine, model.engine != EngineState.Checking) { model.updateEngine() }
    }
    if (again) Step(R.string.retry) { model.again(sheet) }
    if (sheet.failure == Failure.UNKNOWN || sheet.failure == Failure.SITE_CHANGED) TextButton({ actions.copy(MainViewModel.publicReport(sheet.url, sheet.report, model.engineVersion)) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.copy_report)) }
    if (!again) Step(R.string.close, onClick = model::close)
}

@Composable
internal fun engineText(state: EngineState): String? = when (state) {
    EngineState.Idle -> null
    EngineState.Checking -> stringResource(R.string.checking)
    EngineState.Nothing -> stringResource(R.string.engine_busy)
    EngineState.Failed -> stringResource(R.string.engine_failed)
    is EngineState.Updated -> stringResource(R.string.engine_updated, state.version)
}
