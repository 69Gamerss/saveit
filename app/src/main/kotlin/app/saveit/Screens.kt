package app.saveit

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.launch
import saveit.core.Choice
import saveit.core.Failure
import saveit.core.ListedVideo

/** Things only the activity can do. */
class Actions(
    val paste: () -> String?, val copy: (String) -> Unit, val open: (Download) -> Boolean, val install: (File) -> Unit,
    val signIn: (Site, String?) -> Unit, val started: () -> Unit,
)

@StringRes fun Failure.text() = when (this) {
    Failure.SIGN_IN -> R.string.fail_sign_in
    Failure.GONE -> R.string.fail_gone
    Failure.BLOCKED -> R.string.fail_blocked
    Failure.SITE_CHANGED -> R.string.fail_changed
    Failure.NO_INTERNET -> R.string.fail_internet
    Failure.NO_SPACE -> R.string.fail_space
    Failure.UNSUPPORTED -> R.string.fail_unsupported
    Failure.UNKNOWN -> R.string.fail_unknown
}

@Composable
fun SaveItApp(model: MainViewModel, updates: UpdateViewModel, actions: Actions) {
    var settings by rememberSaveable { mutableStateOf(false) }
    BackHandler(settings) { settings = false }
    if (settings) SettingsScreen(model, updates, actions) { settings = false } else HomeScreen(model, updates, actions) { settings = true }
    model.sheet?.let { DownloadSheet(it, model, actions) }
}

@Composable
private fun Action(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) =
    IconButton(onClick) { Icon(painterResource(icon), stringResource(label)) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(model: MainViewModel, updates: UpdateViewModel, actions: Actions, onSettings: () -> Unit) {
    val downloads by model.downloads.all.collectAsState()
    val messages = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val noPlayer = stringResource(R.string.no_player)
    var deleting by remember { mutableStateOf<Download?>(null) }
    val newVersion = updates.state is UpdateState.Available || updates.state is UpdateState.Downloaded
    Scaffold(
        topBar = { TopAppBar({ Text(stringResource(R.string.app_name)) }, actions = {
            IconButton(onSettings) { BadgedBox({ if (newVersion) Badge() }) { Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings)) } }
        }) },
        snackbarHost = { SnackbarHost(messages) },
    ) { inner ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = inner.calculateTopPadding(), bottom = inner.calculateBottomPadding() + 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item { LinkField(model, actions) }
            if (downloads.isEmpty()) item {
                Column(Modifier.widthIn(max = 480.dp).padding(horizontal = 32.dp, vertical = 48.dp), Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.empty_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(downloads, key = Download::id) { item ->
                DownloadRow(
                    item, Modifier.widthIn(max = 720.dp),
                    onOpen = { if (item.status == Status.FAILED) model.explain(item) else if (!actions.open(item)) scope.launch { messages.showSnackbar(noPlayer) } },
                    onCancel = { model.downloads.cancel(item.id) }, onRetry = { model.downloads.retry(item.id) },
                    onRemove = { if (item.hidden && item.file != null) deleting = item else model.remove(item) },
                )
            }
        }
    }
    deleting?.let { item -> AlertDialog(
        { deleting = null }, title = { Text(stringResource(R.string.remove_title)) }, text = { Text(stringResource(R.string.remove_text)) },
        confirmButton = { TextButton({ model.remove(item); deleting = null }) { Text(stringResource(R.string.remove_yes), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.keep)) } },
    ) }
}

@Composable
private fun LinkField(model: MainViewModel, actions: Actions) {
    var text by rememberSaveable { mutableStateOf("") }
    fun go(link: String) { model.open(link); if (!model.noLink) text = "" }
    Column(Modifier.widthIn(max = 720.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            text, { text = it; model.typed() }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.link)) }, singleLine = true, isError = model.noLink,
            supportingText = if (model.noLink) { { Text(stringResource(R.string.no_link), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) } } else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false), keyboardActions = KeyboardActions(onGo = { go(text) }),
        )
        Button({ if (text.isBlank()) go(actions.paste().orEmpty()) else go(text) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(if (text.isBlank()) R.string.paste else R.string.get))
        }
    }
}

@Composable
private fun DownloadRow(item: Download, modifier: Modifier, onOpen: () -> Unit, onCancel: () -> Unit, onRetry: () -> Unit, onRemove: () -> Unit) {
    val done = item.status == Status.DONE
    ListItem(
        modifier = if (done || item.status == Status.FAILED) modifier.clickable(onClick = onOpen) else modifier,
        headlineContent = { Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column(Modifier.padding(top = 4.dp), Arrangement.spacedBy(6.dp)) {
                val failed = item.status == Status.FAILED
                Text(
                    when (item.status) {
                        Status.WAITING -> stringResource(R.string.waiting)
                        Status.RUNNING -> stringResource(R.string.percent, (item.progress * 100).toInt())
                        Status.CANCELLED -> stringResource(R.string.cancelled)
                        Status.FAILED -> stringResource((item.failure ?: Failure.UNKNOWN).text())
                        Status.DONE -> stringResource(if (item.hidden) R.string.saved_hidden else if (item.choice is Choice.Audio) R.string.saved_music else R.string.saved)
                    },
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (item.status == Status.RUNNING) LinearProgressIndicator({ item.progress }, Modifier.fillMaxWidth())
            }
        },
        trailingContent = { Row {
            if (item.active) Action(R.drawable.ic_close, R.string.cancel, onCancel)
            else {
                if (!done) Action(R.drawable.ic_retry, R.string.retry, onRetry)
                Action(R.drawable.ic_delete, R.string.remove, onRemove)
            }
        } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadSheet(sheet: Sheet, model: MainViewModel, actions: Actions) {
    ModalBottomSheet(model::close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { SheetContent(sheet, model, actions) }
}

@Composable
internal fun ColumnScope.SheetContent(sheet: Sheet, model: MainViewModel, actions: Actions) {
    fun start(videos: List<ListedVideo>, choice: Choice, hidden: Boolean) { model.download(videos, choice, hidden); actions.started() }
    when (sheet) {
        is Sheet.Reading -> Column(Modifier.fillMaxWidth().padding(24.dp).navigationBarsPadding(), Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.reading), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        is Sheet.Pick -> {
            Text(sheet.details.title, Modifier.padding(horizontal = 24.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Options(sheet.details.qualities, sheet.audio, model.hideNew, stringResource(R.string.download), true) { choice, hidden ->
                start(listOf(ListedVideo(sheet.url, sheet.details.title)), choice, hidden)
            }
        }
        is Sheet.PickMany -> Many(sheet, model, ::start)
        is Sheet.Failed -> Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(), Arrangement.spacedBy(12.dp)) {
            Text(stringResource(sheet.failure.text()), Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, style = MaterialTheme.typography.titleMedium)
            val site = Site.of(sheet.url)
            if (sheet.failure == Failure.SIGN_IN && site != null) Button({ actions.signIn(site, sheet.url.takeIf { sheet.item == null }) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.sign_in)) }
            if (sheet.failure == Failure.SITE_CHANGED) {
                Button({ model.updateEngine() }, Modifier.fillMaxWidth(), enabled = model.engine != EngineState.Checking) { Text(stringResource(R.string.update_engine)) }
                engineText(model.engine)?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (sheet.failure != Failure.GONE && sheet.failure != Failure.UNSUPPORTED) OutlinedButton({ model.again(sheet) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.retry)) }
            if (sheet.failure == Failure.UNKNOWN || sheet.failure == Failure.SITE_CHANGED) TextButton({ actions.copy(MainViewModel.publicReport(sheet.url, sheet.report, model.engineVersion)) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.copy_report)) }
        }
    }
}

@Composable
private fun ColumnScope.Many(sheet: Sheet.PickMany, model: MainViewModel, start: (List<ListedVideo>, Choice, Boolean) -> Unit) {
    var picked by remember(sheet.url) { mutableStateOf(emptySet<String>()) }
    if (sheet.videos.isEmpty()) {
        Text(stringResource(R.string.empty_list), Modifier.padding(24.dp).navigationBarsPadding(), style = MaterialTheme.typography.titleMedium)
        return
    }
    @Composable fun Check(label: String, on: Boolean, strong: Boolean = false, change: (Boolean) -> Unit) = Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox, onValueChange = change).heightIn(min = 48.dp).padding(horizontal = 24.dp, vertical = 6.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Checkbox(on, null)
        Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis, style = if (strong) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
    }
    val all = picked.size == sheet.videos.size
    Check(stringResource(R.string.select_all), all, strong = true) { picked = if (it) sheet.videos.map(ListedVideo::url).toSet() else emptySet() }
    HorizontalDivider()
    LazyColumn(Modifier.weight(1f, fill = false)) {
        items(sheet.videos, key = ListedVideo::url) { video -> Check(video.title, video.url in picked) { picked = if (it) picked + video.url else picked - video.url } }
        if (sheet.more) item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
                sheet.failure?.let { Text(stringResource(it.text()), color = MaterialTheme.colorScheme.error) }
                OutlinedButton(model::loadMore, Modifier.fillMaxWidth(), enabled = !sheet.loading) { Text(stringResource(R.string.load_more)) }
                if (sheet.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
    HorizontalDivider()
    // Each video has its own qualities, so these are upper limits.
    Options(listOf(1080, 720, 480), true, model.hideNew, if (picked.isEmpty()) stringResource(R.string.pick_some) else stringResource(R.string.download_count, picked.size), picked.isNotEmpty(), compact = true) { choice, hidden ->
        start(sheet.videos.filter { it.url in picked }, choice, hidden)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Options(qualities: List<Int>, audio: Boolean, hide: Boolean, action: String, enabled: Boolean, compact: Boolean = false, onStart: (Choice, Boolean) -> Unit) {
    var choice by remember { mutableStateOf<Choice>(Choice.Video(null)) }
    var hidden by remember { mutableStateOf(hide) }
    val choices = listOf(Choice.Video(null)) + qualities.map { Choice.Video(it) } + if (audio) listOf(Choice.Audio) else emptyList()
    @Composable fun label(it: Choice) = when (it) {
        is Choice.Video -> it.lines?.let { lines -> stringResource(R.string.lines, lines) } ?: stringResource(R.string.best)
        Choice.Audio -> stringResource(R.string.audio)
    }
    Column((if (compact) Modifier else Modifier.verticalScroll(rememberScrollState())).navigationBarsPadding().padding(bottom = 16.dp)) {
        if (choices.size > 1) androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 24.dp, vertical = 12.dp).selectableGroup(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            choices.forEach { FilterChip(choice == it, { choice = it }, { Text(label(it)) }, Modifier.heightIn(min = 48.dp)) }
        }
        SwitchRow(R.string.hide, if (compact) null else R.string.hide_text, hidden, 24) { hidden = it }
        Button({ onStart(choice, hidden) }, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp).heightIn(min = 48.dp), enabled = enabled) { Text(action) }
    }
}

@Composable
private fun SwitchRow(@StringRes title: Int, @StringRes text: Int?, on: Boolean, side: Int = 16, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp).padding(horizontal = side.dp, vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
        text?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    Switch(on, null)
}

@Composable
private fun engineText(state: EngineState): String? = when (state) {
    EngineState.Idle -> null
    EngineState.Checking -> stringResource(R.string.checking)
    EngineState.Nothing -> stringResource(R.string.engine_busy)
    EngineState.Failed -> stringResource(R.string.engine_failed)
    is EngineState.Updated -> stringResource(R.string.engine_updated, state.version)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(model: MainViewModel, updates: UpdateViewModel, actions: Actions, onBack: () -> Unit) {
    @Composable fun Section(@StringRes title: Int) = Text(
        stringResource(title), Modifier.padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
    )
    Scaffold(topBar = { TopAppBar({ Text(stringResource(R.string.settings)) }, navigationIcon = { Action(R.drawable.ic_back, R.string.back, onBack) }) }) { inner ->
        Column(Modifier.padding(inner).fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) { Column(Modifier.widthIn(max = 720.dp).padding(bottom = 24.dp)) {
            Section(R.string.downloads)
            SwitchRow(R.string.hide_default, R.string.hide_text, model.hideNew, onChange = model::changeHideNew)
            Section(R.string.sign_ins)
            Text(stringResource(R.string.sign_ins_text), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Site.entries.forEach { site ->
                val on = model.signedIn[site] == true
                ListItem({ Text(site.label) }, supportingContent = { Text(stringResource(if (on) R.string.signed_in else R.string.not_signed_in)) }, trailingContent = {
                    TextButton({ if (on) model.signOut(site) else actions.signIn(site, null) }) { Text(stringResource(if (on) R.string.sign_out else R.string.sign_in)) }
                })
            }
            Section(R.string.updates)
            ListItem({ Text(stringResource(R.string.app_version, updates.installed)) }, supportingContent = { AppUpdateText(updates) }, trailingContent = {
                when (val state = updates.state) {
                    is UpdateState.Available, is UpdateState.Failed -> TextButton(updates::download) { Text(stringResource(R.string.update_get)) }
                    is UpdateState.Downloaded -> TextButton({ actions.install(state.file) }) { Text(stringResource(R.string.update_install)) }
                    is UpdateState.Downloading, UpdateState.Checking -> {}
                    else -> TextButton(updates::check) { Text(stringResource(R.string.check)) }
                }
            })
            ListItem({ Text(stringResource(R.string.engine_version, model.engineVersion.orEmpty())) }, supportingContent = { Text(engineText(model.engine) ?: stringResource(R.string.engine_text)) }, trailingContent = {
                TextButton({ model.updateEngine() }, enabled = model.engine != EngineState.Checking) { Text(stringResource(R.string.check)) }
            })
        } }
    }
}

@Composable
private fun AppUpdateText(updates: UpdateViewModel) {
    when (val state = updates.state) {
        UpdateState.Idle -> {}
        UpdateState.Checking -> Text(stringResource(R.string.checking))
        UpdateState.UpToDate -> Text(stringResource(R.string.up_to_date))
        UpdateState.CheckFailed -> Text(stringResource(R.string.update_check_failed))
        is UpdateState.Available -> Text(stringResource(R.string.update_available, state.version))
        is UpdateState.Downloading -> LinearProgressIndicator({ updates.progress }, Modifier.fillMaxWidth().padding(top = 8.dp))
        is UpdateState.Downloaded -> Text(stringResource(R.string.update_available, state.version))
        is UpdateState.Failed -> Text(stringResource(state.reason), color = MaterialTheme.colorScheme.error)
    }
}
