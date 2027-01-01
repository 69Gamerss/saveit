package app.saveit

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(model: MainViewModel, updates: UpdateViewModel, actions: Actions, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val saved = LocalFormats.current.video
    Scaffold(topBar = { TopAppBar(
        { Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineMedium) }, navigationIcon = { Action(R.drawable.ic_back, R.string.back, onClick = onBack) },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface, scrolledContainerColor = colors.surface),
    ) }) { inner ->
        Column(Modifier.padding(top = inner.calculateTopPadding()).fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).widthIn(max = PAGE).padding(start = 12.dp, end = 12.dp, bottom = inner.calculateBottomPadding() + 24.dp),
                Arrangement.spacedBy(2.dp),
            ) {
                GroupTitle(stringResource(R.string.downloads))
                Segment(0, 1) { HideSwitch(R.string.hide_default, model.hideNew, onChange = model::changeHideNew) }

                GroupTitle(stringResource(R.string.sign_ins))
                Text(stringResource(R.string.sign_ins_text), Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Site.entries.forEachIndexed { index, site ->
                    val on = model.signedIn[site] == true
                    Segment(index, Site.entries.size) {
                        Setting(
                            site.label, stringResource(if (on) R.string.signed_in else R.string.not_signed_in),
                            tile = { Box(Modifier.size(TILE_HEIGHT).clip(CircleShape).background(if (on) saved.fill else colors.surfaceContainerHigh), Alignment.Center) {
                                if (on) Glyph(R.drawable.ic_check, saved.on)
                                else Text(site.label.take(1), Modifier.clearAndSetSemantics {}, colors.onSurfaceVariant, style = MaterialTheme.typography.titleLarge)
                            } },
                        ) { SmallButton(stringResource(if (on) R.string.sign_out else R.string.sign_in)) { if (on) model.signOut(site) else actions.signIn(site, null) } }
                    }
                }

                GroupTitle(stringResource(R.string.updates))
                val state = updates.state
                val waiting = state is UpdateState.Available || state is UpdateState.Downloading || state is UpdateState.Downloaded || state is UpdateState.Failed
                val autoBlocker = actions.autoBlocker.takeIf { waiting }
                val rows = if (autoBlocker == null) 2 else 3
                Segment(0, rows) {
                    Setting(
                        stringResource(R.string.app_version, updates.installed), appText(state), Modifier.arriving(updates),
                        problem = state is UpdateState.Failed || state == UpdateState.CheckFailed,
                    ) { when (state) {
                        is UpdateState.Available, is UpdateState.Failed -> SmallButton(stringResource(R.string.update_get), strong = true, onClick = updates::download)
                        is UpdateState.Downloaded -> SmallButton(stringResource(R.string.update_install), strong = true) { actions.install(state.file) }
                        is UpdateState.Downloading, UpdateState.Checking -> {}
                        else -> SmallButton(stringResource(R.string.check), onClick = updates::check)
                    } }
                }
                autoBlocker?.let { open ->
                    Segment(1, rows) { Setting(stringResource(R.string.blocker), stringResource(R.string.blocker_text)) { SmallButton(stringResource(R.string.open_file), onClick = open) } }
                }
                Segment(rows - 1, rows) {
                    Setting(
                        stringResource(R.string.engine_version, model.engineVersion.orEmpty()), engineText(model.engine) ?: stringResource(R.string.engine_text),
                        problem = model.engine == EngineState.Failed,
                    ) { SmallButton(stringResource(R.string.check), enabled = model.engine != EngineState.Checking) { model.updateEngine() } }
                }
            }
        }
    }
}

@Composable
private fun Setting(title: String, text: String?, modifier: Modifier = Modifier, problem: Boolean = false, tile: (@Composable () -> Unit)? = null, button: @Composable () -> Unit) = Row(
    modifier.fillMaxWidth().heightIn(min = 76.dp).padding(EDGE), Arrangement.spacedBy(EDGE), Alignment.CenterVertically,
) {
    tile?.invoke()
    Column(Modifier.weight(1f).padding(start = if (tile == null) 4.dp else 0.dp), Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        text?.let { Text(it, style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Heading), color = if (problem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    button()
}

@Composable
private fun appText(state: UpdateState): String? = when (state) {
    UpdateState.Idle -> null
    UpdateState.Checking -> stringResource(R.string.checking)
    UpdateState.UpToDate -> stringResource(R.string.up_to_date)
    UpdateState.CheckFailed -> stringResource(R.string.update_check_failed)
    is UpdateState.Available -> stringResource(R.string.update_available, state.version)
    is UpdateState.Downloading -> stringResource(R.string.downloading)
    is UpdateState.Downloaded -> stringResource(R.string.update_available, state.version)
    is UpdateState.Failed -> stringResource(state.reason)
}

/** The app's own update fills its row, like any download. */
@Composable
private fun Modifier.arriving(updates: UpdateViewModel): Modifier {
    if (updates.state !is UpdateState.Downloading) return this
    val color = LocalFormats.current.video.wash
    val part by animateFloatAsState(updates.progress, tween(500), label = "update")
    return semantics { progressBarRangeInfo = ProgressBarRangeInfo(updates.progress, 0f..1f) }.drawBehind { arrived(color, part) }
}
