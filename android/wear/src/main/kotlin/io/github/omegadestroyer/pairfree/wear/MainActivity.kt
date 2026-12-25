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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.delay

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
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(horizontal = 26.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                !state.hasEarbuds -> {
                    Brand()
                    Text(stringResource(R.string.no_earbuds), color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
                    Text(stringResource(R.string.open_phone), color = Faint, fontSize = 10.sp, textAlign = TextAlign.Center)
                }
                state.owner == "pc" -> PcScreen(state) {
                    optimistic = state.copy(owner = "phone")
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
        }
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
    Text(name, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                            "anc" -> R.string.anc_short
                            "transparency" -> R.string.transparency_short
                            else -> R.string.noise_off_short
                        },
                    ),
                    on = state.noise == mode,
                    small = true,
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
private fun Pill(label: String, on: Boolean, small: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (on) Orange else PillBg)
            .clickable(onClick = onClick)
            .padding(horizontal = if (small) 9.dp else 16.dp, vertical = if (small) 6.dp else 8.dp),
    ) {
        Text(
            label,
            color = if (on) Color(0xFF1A1206) else Ink,
            fontSize = if (small) 12.sp else 13.sp,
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
