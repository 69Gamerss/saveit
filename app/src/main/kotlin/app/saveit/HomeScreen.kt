package app.saveit

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import saveit.core.Failure



@Composable
internal fun HomeScreen(model: MainViewModel, updates: UpdateViewModel, actions: Actions, link: MutableState<String>, place: LazyListState, onSettings: () -> Unit) {
    val downloads by model.downloads.all.collectAsState()
    val messages = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val noPlayer = stringResource(R.string.no_player)
    var deleting by remember { mutableStateOf<Download?>(null) }
    val newVersion = updates.state is UpdateState.Available || updates.state is UpdateState.Downloaded
    val panel = LocalFormats.current.panel
    val list: LazyListScope.() -> Unit = {
        val (active, rest) = downloads.partition(Download::active)
        @Composable fun Card(item: Download, index: Int, count: Int, modifier: Modifier) = DownloadCard(
            item, index, count, modifier,
            onOpen = { if (item.status == Status.FAILED) model.explain(item) else if (!actions.open(item)) scope.launch { messages.showSnackbar(noPlayer) } },
            onCancel = { model.downloads.cancel(item.id) }, onRetry = { model.downloads.retry(item.id) },
            onRemove = { if (item.hidden && item.file != null) deleting = item else model.remove(item) },
            onSignIn = Site.of(item.url)?.let { site -> { actions.signIn(site, null) } },
            // The sheet shows how the update goes.
            onUpdate = { model.updateEngine(); model.explain(item) },
        )
        fun group(title: Int, items: List<Download>) {
            if (items.isEmpty()) return
            item("title $title") { GroupTitle(stringResource(title), Modifier.page().animateItem()) }
            itemsIndexed(items, { _, it -> it.id }) { index, it -> Card(it, index, items.size, Modifier.page().padding(bottom = 2.dp).animateItem()) }
        }
        if (downloads.isEmpty()) item("empty") { Empty(Modifier.page()) }
        group(R.string.downloading, active)
        group(if (active.isEmpty()) R.string.downloads else R.string.earlier, rest)
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
        val foot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp
        if (maxWidth >= PAGE) Row {
            Column(Modifier.width(372.dp).verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))) {
                Column(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp).clip(RoundedCornerShape(32.dp)).background(panel.fill)) {
                    PanelBar(newVersion, Modifier, onSettings)
                    LinkField(model, actions, link)
                }
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Top)),
                place, PaddingValues(bottom = foot), horizontalAlignment = Alignment.CenterHorizontally, content = list,
            )
        } else Column {
            PanelBar(newVersion, Modifier.background(panel.fill).statusBarsPadding().windowInsetsPadding(sides), onSettings)
            LazyColumn(Modifier.weight(1f), place, PaddingValues(bottom = foot), horizontalAlignment = Alignment.CenterHorizontally) {
                item("link") {
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp)).background(panel.fill).windowInsetsPadding(sides), Alignment.Center) { LinkField(model, actions, link) }
                }
                list()
            }
        }
        SnackbarHost(messages, Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
    }
    deleting?.let { item -> AlertDialog(
        { deleting = null }, icon = { Glyph(R.drawable.ic_delete) }, title = { Text(stringResource(R.string.remove_title)) }, text = { Text(stringResource(R.string.remove_text)) },
        confirmButton = { Button({ model.remove(item); deleting = null }, colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)) { Text(stringResource(R.string.remove_yes)) } },
        dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.keep)) } },
    ) }
}

@Composable
private fun Modifier.page() = windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(horizontal = 12.dp).widthIn(max = PAGE).fillMaxWidth()

@Composable
private fun PanelBar(newVersion: Boolean, modifier: Modifier, onSettings: () -> Unit) {
    val on = LocalFormats.current.panel.on
    Row(modifier.fillMaxWidth().heightIn(min = 72.dp).padding(start = 20.dp, end = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_mark, if (isSystemInDarkTheme()) MaterialTheme.colorScheme.primary else on, Modifier.size(32.dp))
        Text(stringResource(R.string.app_name), Modifier.weight(1f).semantics { heading() }, on, style = MaterialTheme.typography.headlineMedium)
        BadgedBox({ if (newVersion) Badge(Modifier.offset((-8).dp, 8.dp).size(10.dp)) }) { Action(R.drawable.ic_settings, R.string.settings, on, onSettings) }
    }
}

@Composable
private fun LinkField(model: MainViewModel, actions: Actions, link: MutableState<String>) {
    var text by link
    val on = LocalFormats.current.panel.on
    val field = if (isSystemInDarkTheme()) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerLowest
    fun go(with: String) { model.open(with); if (!model.noLink) text = "" }
    Column(Modifier.widthIn(max = PAGE).padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 20.dp), Arrangement.spacedBy(8.dp)) {
        TextField(
            text, { text = it; model.typed() }, Modifier.fillMaxWidth().heightIn(min = 68.dp), label = { Text(stringResource(R.string.link)) }, singleLine = true, isError = model.noLink,
            shape = RoundedCornerShape(34.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = field, unfocusedContainerColor = field, errorContainerColor = field,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent,
                focusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            trailingIcon = {
                Button({ if (text.isBlank()) go(actions.paste().orEmpty()) else go(text) }, Modifier.padding(horizontal = 8.dp).heightIn(min = 52.dp), contentPadding = PaddingValues(horizontal = 20.dp)) {
                    if (text.isBlank()) Label(stringResource(R.string.paste), R.drawable.ic_paste) else Label(stringResource(R.string.get), R.drawable.ic_get)
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false), keyboardActions = KeyboardActions(onGo = { go(text) }),
        )
        if (model.noLink) Row(Modifier.padding(horizontal = 12.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Glyph(R.drawable.ic_alert, on)
            Text(stringResource(R.string.no_link), color = on, style = MaterialTheme.typography.titleSmall)
        }
        if (model.signedIn[Site.INSTAGRAM] == true) OutlinedButton(
            actions.browse, Modifier.fillMaxWidth().heightIn(min = 56.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = on), border = BorderStroke(2.dp, on),
        ) { Label(stringResource(R.string.browse), R.drawable.ic_browse) }
    }
}

/** Teaches Share, the way most people will use the app. The steps fill up like a download. */
@Composable
private fun Empty(modifier: Modifier) = Column(modifier, Arrangement.spacedBy(2.dp)) {
    GroupTitle(stringResource(R.string.empty_title))
    val wash = LocalFormats.current.video.wash
    val steps = listOf(R.drawable.ic_video to R.string.empty_open, R.drawable.ic_share to R.string.empty_share, R.drawable.ic_mark to R.string.empty_pick)
    steps.forEachIndexed { index, (icon, text) ->
        Segment(index, steps.size) {
            Row(
                Modifier.fillMaxWidth().drawBehind { arrived(wash, (index + 1f) / steps.size) }.heightIn(min = 96.dp).padding(horizontal = 24.dp, vertical = 16.dp),
                Arrangement.spacedBy(20.dp), Alignment.CenterVertically,
            ) {
                Glyph(icon, modifier = Modifier.size(32.dp))
                Text(stringResource(text), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            }
        }
    }
    Text(stringResource(R.string.empty_paste), Modifier.padding(horizontal = 8.dp, vertical = 14.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun DownloadCard(
    item: Download, index: Int, count: Int, modifier: Modifier, onOpen: () -> Unit, onCancel: () -> Unit, onRetry: () -> Unit, onRemove: () -> Unit,
    onSignIn: (() -> Unit)?, onUpdate: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val done = item.status == Status.DONE
    val failed = item.status == Status.FAILED
    val running = item.status == Status.RUNNING
    val look = format(item.choice, item.hidden)
    val part by animateFloatAsState(if (running || done) item.progress else 0f, tween(500), label = "part")
    val settled by animateFloatAsState(if (done) 1f else 0f, tween(450, 100, FastOutSlowInEasing), label = "settled")
    val rest = if (failed) colors.errorContainer else colors.surfaceContainerHigh
    val quiet = if (running) colors.onSurface else colors.onSurfaceVariant
    Segment(index, count, modifier) {
        Column(
            Modifier.fillMaxWidth()
                .drawBehind { fill(look, rest, part, settled) }
                .then(if (done || failed) Modifier.clickable(onClickLabel = stringResource(if (done) R.string.open_file else R.string.explain), role = Role.Button, onClick = onOpen) else Modifier)
                .padding(start = EDGE, top = EDGE, bottom = EDGE, end = 6.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(EDGE)) {
                Box(Modifier.size(TILE_WIDTH, TILE_HEIGHT), Alignment.Center) {
                    Glyph(if (failed) R.drawable.ic_alert else look.icon, if (failed) colors.onErrorContainer else if (done) look.ink.on else if (running) colors.onSurface else colors.onSurfaceVariant)
                }
                Column(Modifier.weight(1f).heightIn(min = TILE_HEIGHT), Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                    Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    if (running && item.progress > 0f) Text(
                        stringResource(R.string.percent, (item.progress * 100).toInt()), Modifier.semantics { progressBarRangeInfo = ProgressBarRangeInfo(item.progress, 0f..1f) },
                        style = MaterialTheme.typography.headlineMedium,
                    ) else Text(
                        stringResource(when (item.status) {
                            Status.WAITING -> R.string.waiting
                            Status.RUNNING -> R.string.starting
                            Status.CANCELLED -> R.string.cancelled
                            Status.FAILED -> (item.failure ?: Failure.UNKNOWN).text()
                            Status.DONE -> if (item.hidden) R.string.saved_hidden else if (look.round) R.string.saved_music else R.string.saved
                        }),
                        color = if (failed) colors.error else quiet, style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Heading),
                    )
                }
                Row {
                    if (item.active) Action(R.drawable.ic_close, R.string.cancel, quiet, onCancel)
                    else Action(R.drawable.ic_delete, R.string.remove, quiet, onRemove)
                }
            }
            if (failed || item.status == Status.CANCELLED) FlowRow(Modifier.fillMaxWidth().padding(end = 8.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                val fix = when (item.failure) { Failure.SIGN_IN -> onSignIn; Failure.SITE_CHANGED -> onUpdate; else -> null }
                fix?.let { SmallButton(stringResource(if (item.failure == Failure.SIGN_IN) R.string.sign_in else R.string.update_engine), strong = true, onClick = it) }
                SmallButton(stringResource(R.string.retry), onClick = onRetry)
            }
        }
    }
}

/** The colour covers the part that has arrived. Once saved it draws back into the tile, and brightens only when it has left the text. */
private fun DrawScope.fill(look: Format, rest: Color, part: Float, settled: Float) {
    val at = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - EDGE.toPx() - TILE_WIDTH.toPx() else EDGE.toPx(), EDGE.toPx())
    val tile = if (look.round) Rect(at + Offset((TILE_WIDTH - TILE_HEIGHT).toPx() / 2, 0f), Size(TILE_HEIGHT.toPx(), TILE_HEIGHT.toPx())) else Rect(at, Size(TILE_WIDTH.toPx(), TILE_HEIGHT.toPx()))
    val corner = if (look.round) TILE_HEIGHT.toPx() / 2 else 16.dp.toPx()
    if (settled < 1f) drawRoundRect(rest, tile.topLeft, tile.size, CornerRadius(corner))
    if (part <= 0f && settled <= 0f) return
    val wide = size.width * part
    val whole = if (layoutDirection == LayoutDirection.Rtl) Rect(size.width - wide, 0f, size.width, size.height) else Rect(0f, 0f, wide, size.height)
    val now = lerp(whole, tile, settled)
    drawRoundRect(lerp(look.ink.wash, look.ink.fill, ((settled - .7f) / .3f).coerceIn(0f, 1f)), now.topLeft, now.size, CornerRadius(corner * settled))
}
