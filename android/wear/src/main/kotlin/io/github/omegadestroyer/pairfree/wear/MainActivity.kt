package io.github.omegadestroyer.pairfree.wear

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.wear.compose.material3.Text
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Identical to the approved preview (sonin-relogio.html): graphite radial, orange
// only on the live state, brand SONIN. with the orange dot.
private val Orange = Color(0xFFFF7A1A)
private val Ink = Color(0xFFF2F3F5)
private val Muted = Color(0xFF9AA1AD)
private val Faint = Color(0xFF767E8B)
private val PillBg = Color(0xFF1C1F25)
private val PillBorder = Color(0xFF3A3F49)
private val Green = Color(0xFF8FE3A8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SoninWatch() }
    }
}

/** Tile tap: cycle the noise on the phone and close at once. */
class TileTapActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WearLink.send(this, "cycle")
        finish()
    }
}

@Composable
private fun SoninWatch() {
    val context = LocalContext.current
    val remote by remember { WearLink.states(context) }.collectAsState(initial = WearState())
    // Optimistic state: a tap shows at once and reverts if the phone does not
    // confirm within a few seconds (docs/WEAR.md).
    var optimistic by remember { mutableStateOf<WearState?>(null) }
    LaunchedEffect(remote) { optimistic = null }
    LaunchedEffect(optimistic) {
        if (optimistic != null) { delay(6_000); optimistic = null }
    }
    val state = optimistic ?: remote

    Box(
        Modifier.fillMaxSize().background(
            Brush.radialGradient(listOf(Color(0xFF23262E), Color(0xFF14161B), Color(0xFF0C0E11))),
        ),
    ) {
        // Every screen scrolls: the connected screen with its update button
        // is taller than a small round watch, and the button used to be cut
        // off at the bottom in all three languages. Centred while it fits,
        // reachable by scrolling when it does not, top included.
        BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            when {
                !state.hasEarbuds -> {
                    Brand()
                    Text(stringResource(R.string.no_earbuds), color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
                    Text(stringResource(R.string.open_phone), color = Faint, fontSize = 10.sp, textAlign = TextAlign.Center)
                }
                state.owner == "pc" -> PcScreen(state) {
                    optimistic = state.copy(owner = "phone", connected = true)
                    WearLink.send(context, "resume")
                }
                else -> AppScreen(state,
                    onNoise = { mode ->
                        optimistic = state.copy(noise = mode)
                        WearLink.send(context, "noise:$mode")
                    },
                    onGame = {
                        optimistic = state.copy(game = if (state.game == 1) 0 else 1)
                        WearLink.send(context, "game")
                    },
                    onProfile = { profile ->
                        optimistic = state.copy(profile = profile)
                        WearLink.send(context, "profile:$profile")
                    },
                )
            }
            UpdateControl()
        }
        }
    }
}

private sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Downloading(val version: String, val percent: Int?) : UpdateState
    data class Ready(val version: String, val file: File, val needsPermission: Boolean) : UpdateState
    data object Failed : UpdateState
}

@Composable
private fun UpdateControl() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }
    var installWhenAllowed by remember { mutableStateOf(false) }
    val currentState by rememberUpdatedState(state)
    val lifecycleOwner = LocalLifecycleOwner.current

    fun openInstaller(file: File) {
        runCatching { context.startActivity(WearUpdates.installerIntent(context, file)) }
            .onFailure { state = UpdateState.Failed }
    }

    // Returning from the unknown-sources screen resumes the same downloaded
    // APK at once; no second download and no polling while away.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && installWhenAllowed) {
                val ready = currentState as? UpdateState.Ready
                if (ready != null && WearUpdates.canInstall(context)) {
                    installWhenAllowed = false
                    state = ready.copy(needsPermission = false)
                    openInstaller(ready.file)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun installOrAsk(file: File, version: String) {
        if (WearUpdates.canInstall(context)) {
            state = UpdateState.Ready(version, file, needsPermission = false)
            openInstaller(file)
        } else {
            state = UpdateState.Ready(version, file, needsPermission = true)
            installWhenAllowed = true
            runCatching { context.startActivity(WearUpdates.installPermissionIntent(context)) }
                .onFailure { state = UpdateState.Failed }
        }
    }

    fun start() {
        val ready = state as? UpdateState.Ready
        if (ready != null && ready.file.isFile) {
            installOrAsk(ready.file, ready.version)
            return
        }
        state = UpdateState.Checking
        scope.launch {
            runCatching {
                val release = WearUpdates.fetchLatest()
                if (!WearUpdates.isNewer(release.version, WearUpdates.currentVersion(context))) {
                    state = UpdateState.UpToDate
                    return@launch
                }
                state = UpdateState.Downloading(release.version, null)
                val file = WearUpdates.download(context, release) { percent ->
                    state = UpdateState.Downloading(release.version, percent)
                }
                installOrAsk(file, release.version)
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                state = UpdateState.Failed
            }
        }
    }

    val busy = state is UpdateState.Checking || state is UpdateState.Downloading
    val label = when (val current = state) {
        UpdateState.Idle -> stringResource(R.string.update_check)
        UpdateState.Checking -> stringResource(R.string.update_checking)
        UpdateState.UpToDate -> stringResource(R.string.update_up_to_date)
        is UpdateState.Downloading -> if (current.percent == null) {
            stringResource(R.string.update_downloading_unknown, current.version)
        } else {
            stringResource(R.string.update_downloading, current.version, current.percent)
        }
        is UpdateState.Ready -> if (current.needsPermission) {
            stringResource(R.string.update_allow_install)
        } else {
            stringResource(R.string.update_install, current.version)
        }
        UpdateState.Failed -> stringResource(R.string.update_retry)
    }
    if (state is UpdateState.Failed) {
        Text(
            stringResource(R.string.update_failed), color = Muted, fontSize = 10.sp,
            modifier = Modifier.widthIn(max = 156.dp),
            textAlign = TextAlign.Center, maxLines = 2,
        )
    }
    val downloading = state as? UpdateState.Downloading
    if (downloading?.percent != null) {
        Box(Modifier.width(120.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF2B2F37))) {
            Box(
                Modifier.width((120 * downloading.percent.coerceIn(0, 100) / 100).dp)
                    .height(4.dp).background(Orange),
            )
        }
    }
    Box(
        Modifier.widthIn(max = 156.dp).clip(RoundedCornerShape(999.dp)).background(PillBg)
            .clickable(enabled = !busy) { start() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Two lines where the round screen is narrow: the longest labels
        // (Verificar atualização, Buscar actualización) wrap, never cut.
        Text(
            label, color = if (busy) Muted else Ink, fontSize = 11.sp, lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 2, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Brand() {
    Row {
        Text("SONIN", color = Color(0xFFC8CDD6), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Text(".", color = Orange, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun DeviceName(name: String) {
    Text(
        name, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun AppScreen(state: WearState, onNoise: (String) -> Unit, onGame: () -> Unit, onProfile: (String) -> Unit) {
    Text(
        stringResource(R.string.connected_phone), color = Green, fontSize = 11.sp,
        letterSpacing = 1.sp, textAlign = TextAlign.Center,
    )
    DeviceName(state.name)
    if (state.noiseModes.size >= 2) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (mode in listOf("off", "anc", "transparency").filter { it in state.noiseModes }) {
                Pill(
                    label = stringResource(
                        when (mode) {
                            "anc" -> R.string.anc_on_short
                            "transparency" -> R.string.transparency_short
                            else -> R.string.anc_off_short
                        },
                    ),
                    on = state.noise == mode,
                    small = true,
                    compact = true,
                ) { onNoise(mode) }
            }
        }
    }
    if (state.game >= 0) {
        Pill(stringResource(if (state.game == 1) R.string.game_on else R.string.game_off), on = state.game == 1) { onGame() }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((profile, label) in listOf(
            "GAME" to R.string.profile_game, "MUSIC" to R.string.profile_music, "STREET" to R.string.profile_street,
        )) {
            Pill(stringResource(label), on = state.profile == profile, small = true) { onProfile(profile) }
        }
    }
}

@Composable
private fun PcScreen(state: WearState, onResume: () -> Unit) {
    Brand()
    DeviceName(state.name)
    Text(stringResource(R.string.pc_control), color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 19.sp)
    Pill(stringResource(R.string.resume_control), on = true) { onResume() }
    val parts = listOfNotNull(
        state.left.takeIf { it >= 0 }?.let { "${stringResource(R.string.left_short)} $it%" },
        state.caseLevel.takeIf { it >= 0 }?.let { "${stringResource(R.string.case_label)} $it%" },
        state.right.takeIf { it >= 0 }?.let { "${stringResource(R.string.right_short)} $it%" },
        state.single.takeIf { it >= 0 }?.let { "$it%" },
    )
    if (parts.isNotEmpty()) Text(parts.joinToString(" · "), color = Faint, fontSize = 10.sp)
}

@Composable
private fun Pill(label: String, on: Boolean, small: Boolean = false, compact: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (on) Orange else PillBg)
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 6.dp else if (small) 9.dp else 16.dp, vertical = if (small) 6.dp else 8.dp),
    ) {
        Text(
            label,
            color = if (on) Color(0xFF1A1206) else Ink,
            fontSize = if (compact) 11.sp else if (small) 12.sp else 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** Battery column of the tile, reused by previews: percent, label, orange bar. */
@Composable
internal fun BatteryColumn(percent: Int, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$percent", color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Text("%", color = Muted, fontSize = 11.sp)
        }
        Text(label.uppercase(), color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
        Box(Modifier.padding(top = 4.dp).width(34.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF2B2F37))) {
            Box(Modifier.width((34 * percent.coerceIn(0, 100) / 100).dp).height(4.dp).background(Orange))
        }
    }
}
