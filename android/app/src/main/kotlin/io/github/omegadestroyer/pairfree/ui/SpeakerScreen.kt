package io.github.omegadestroyer.pairfree.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.omegadestroyer.pairfree.AppViewModel
import io.github.omegadestroyer.pairfree.R
import io.github.omegadestroyer.pairfree.bluetooth.SoundLink
import io.github.omegadestroyer.pairfree.bluetooth.SpeakerDevice
import io.github.omegadestroyer.pairfree.eq.PhoneEq
import io.github.omegadestroyer.pairfree.eq.PhoneEqApply
import io.github.omegadestroyer.pairfree.eq.PhoneEqProfile
import io.github.omegadestroyer.pairfree.eq.PhoneEqSetting
import io.github.omegadestroyer.pairfree.protocol.speakers.SpeakerInput
import io.github.omegadestroyer.pairfree.protocol.speakers.SpeakerKind
import io.github.omegadestroyer.pairfree.protocol.speakers.SupportRoute
import io.github.omegadestroyer.pairfree.protocol.speakers.SpeakerCapability
import io.github.omegadestroyer.pairfree.ui.theme.Look
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * A recognised speaker or soundbar (Sonin 3.0): its drawing, where the phone's sound stands with
 * it, the honest basic support (what can be done and where, from the catalogue), and the
 * phone-side equalizer with this device's own curve and presets. No control protocol is offered,
 * because none is known: the screen says so instead of showing dead controls.
 */
@Composable
internal fun SpeakerScreen(vm: AppViewModel, device: SpeakerDevice, onClose: () -> Unit) {
    val sound by vm.speakerSound.collectAsStateWithLifecycle()
    val runtime by vm.phoneEqRuntime.collectAsStateWithLifecycle()
    // The route can change while the screen is open (the TV takes the soundbar, the phone takes
    // it back): re-read it at the list's cadence, foreground only.
    LaunchedEffect(device.address) {
        while (true) {
            vm.refreshSoundOnly()
            delay(3_000L)
        }
    }
    val route = sound[device.address] ?: SoundLink.UNKNOWN
    BlocksContent(
        listOf(
            {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    SoninHeader(subtitle = stringResource(R.string.speaker_route_active).takeIf { route == SoundLink.ACTIVE }, connected = route == SoundLink.ACTIVE)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AppButton("‹ " + stringResource(R.string.tab_earbuds), onClose)
                        Text(stringResource(kindLabel(device.model.kind)), style = Look.type.heading)
                    }
                }
            },
            {
                Panel {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            device.shownName,
                            style = Look.type.heading.copy(fontSize = 17.sp, lineHeight = 22.sp),
                            textAlign = TextAlign.Center,
                        )
                        val meta = listOf(device.model.name, stringResource(kindLabel(device.model.kind))).distinct().joinToString("  ·  ")
                        Text(meta, style = Look.type.small, color = Look.colors.secondaryText, textAlign = TextAlign.Center)
                    }
                    DeviceFormatDrawing(
                        speakerFormat(device.model.kind),
                        Modifier.align(Alignment.CenterHorizontally).fillMaxWidth().height(168.dp),
                    )
                    Text(
                        stringResource(routeLabel(route)),
                        style = Look.type.small,
                        color = if (route == SoundLink.ACTIVE) Look.colors.accent else Look.colors.secondaryText,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                        textAlign = TextAlign.Center,
                    )
                    Text(stringResource(R.string.speaker_basic_note), style = Look.type.small, color = Look.colors.secondaryText)
                }
            },
            {
                PhoneEqPanel(
                    vm, device,
                    applied = runtime.address == device.address && runtime.result == PhoneEqApply.APPLIED,
                    unavailable = runtime.address == device.address && runtime.result == PhoneEqApply.UNAVAILABLE,
                )
            },
            {
                Panel {
                    Text(stringResource(R.string.speaker_support_title), style = Look.type.heading)
                    if (device.model.inputs.isNotEmpty()) {
                        val inputs = device.model.inputs.map { stringResource(inputLabel(it)) }.joinToString(", ")
                        Text(stringResource(R.string.speaker_inputs, inputs), style = Look.type.small, color = Look.colors.secondaryText)
                    }
                    device.model.batteryHours?.let { hours ->
                        Text(stringResource(R.string.speaker_battery_hours, hours), style = Look.type.small, color = Look.colors.secondaryText)
                    }
                    Column {
                        device.model.capabilities.forEachIndexed { i, capability ->
                            if (i > 0) Divider()
                            CapabilityRow(capability)
                        }
                    }
                }
            },
        ),
    )
}

@Composable
private fun CapabilityRow(capability: SpeakerCapability) {
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(capabilityLabel(capability.id)), Modifier.weight(1f))
            Text(
                stringResource(supportRouteLabel(capability.route)),
                style = Look.type.small,
                color = if (capability.route == SupportRoute.PHONE_AUDIO || capability.route == SupportRoute.PHONE_EQ) {
                    Look.colors.accent
                } else {
                    Look.colors.secondaryText
                },
                textAlign = TextAlign.End,
            )
        }
        when {
            capability.id == "battery" && capability.route == SupportRoute.NOT_AVAILABLE ->
                Text(stringResource(R.string.speaker_battery_none), style = Look.type.small, color = Look.colors.secondaryText)
            capability.options.isNotEmpty() ->
                Text(
                    capability.options.map { stringResource(optionLabel(it)) }.joinToString(", "),
                    style = Look.type.small,
                    color = Look.colors.secondaryText,
                )
        }
    }
}

/** The phone equalizer for one device: switch, presets, the curve, one band at a time, saved profiles. */
@Composable
private fun PhoneEqPanel(vm: AppViewModel, device: SpeakerDevice, applied: Boolean, unavailable: Boolean) {
    var tick by remember(device.address) { mutableIntStateOf(0) }
    val setting = remember(device.address, tick) { vm.phoneEqSetting(device) }
    val profiles = remember(device.address, tick) { vm.phoneEqProfiles(device) }
    var band by rememberSaveable(device.address) { mutableIntStateOf(2) }
    var saving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<PhoneEqProfile?>(null) }
    fun save(next: PhoneEqSetting) {
        vm.savePhoneEqSetting(device, next)
        tick++
    }
    val selectedBand = band.coerceIn(PhoneEq.BANDS_HZ.indices)
    val gain = setting.gainsDb.getOrElse(selectedBand) { 0.0 }

    Panel {
        Text(stringResource(R.string.phone_eq_title), style = Look.type.heading)
        Text(stringResource(R.string.phone_eq_note), style = Look.type.small, color = Look.colors.secondaryText)
        if (device.model.hasHdmiArc) {
            Text(stringResource(R.string.phone_eq_hdmi_limit), style = Look.type.small, color = Look.colors.accent)
        } else if (SpeakerInput.AUX in device.model.inputs) {
            Text(stringResource(R.string.phone_eq_wired_limit), style = Look.type.small, color = Look.colors.accent)
        }
        SwitchRow(
            stringResource(R.string.phone_eq_switch),
            setting.enabled,
            { on -> save(setting.copy(enabled = on)) },
        )
        Text(
            stringResource(
                when {
                    !setting.enabled -> R.string.phone_eq_off
                    applied -> R.string.phone_eq_applied
                    unavailable -> R.string.phone_eq_unavailable
                    else -> R.string.phone_eq_waiting
                },
            ),
            style = Look.type.small,
            color = if (applied) Look.colors.accent else Look.colors.secondaryText,
        )
        // Presets first (bass among them), then this device's own saved profiles.
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(profiles, key = { it.id }) { profile ->
                val on = setting.profileId == profile.id && PhoneEq.clamp(setting.gainsDb) == PhoneEq.clamp(profile.gainsDb)
                Chip(phoneEqProfileName(profile), on) {
                    save(PhoneEqSetting(enabled = true, profileId = profile.id, gainsDb = profile.gainsDb))
                }
            }
        }
        if (setting.profileId == null) {
            Label(stringResource(R.string.phone_eq_custom))
        }
        Physical {
            PhoneEqGraph(setting.gainsDb, selectedBand) { band = it }
        }
        Physical {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PhoneEq.BANDS_HZ.forEachIndexed { i, hz ->
                    PhoneEqBandButton(shortHz(hz), setting.gainsDb.getOrElse(i) { 0.0 }, i == selectedBand) { band = i }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(bandHzLabel(PhoneEq.BANDS_HZ[selectedBand]), Modifier.weight(1f), style = Look.type.heading)
            Text(dbText(gain), style = Look.type.number, color = Look.colors.accent)
        }
        Physical {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StepButton(
                    plus = false,
                    { save(setting.edited(selectedBand, gain - PhoneEq.STEP_DB)) },
                    enabled = gain > -PhoneEq.MAX_DB,
                )
                // The slider counts half-decibel steps, as the model keeps them.
                val steps = (PhoneEq.MAX_DB / PhoneEq.STEP_DB).roundToInt()
                AppSlider(
                    (gain / PhoneEq.STEP_DB).roundToInt(), -steps..steps,
                    { save(setting.edited(selectedBand, it * PhoneEq.STEP_DB)) },
                    Modifier.weight(1f),
                    stringResource(R.string.phone_eq_band, bandHzLabel(PhoneEq.BANDS_HZ[selectedBand])),
                    origin = 0,
                )
                StepButton(
                    plus = true,
                    { save(setting.edited(selectedBand, gain + PhoneEq.STEP_DB)) },
                    enabled = gain < PhoneEq.MAX_DB,
                )
            }
        }
        AppButton(stringResource(R.string.phone_eq_save), { saving = true }, Modifier.fillMaxWidth(), primary = true)
        profiles.firstOrNull { it.id == setting.profileId && !it.builtIn }?.let { profile ->
            AppButton(stringResource(R.string.eq_delete, profile.name), { deleting = profile }, Modifier.fillMaxWidth(), destructive = true)
        }
    }
    if (saving) {
        TextEntryDialog(
            title = stringResource(R.string.phone_eq_save),
            initial = profiles.firstOrNull { it.id == setting.profileId && !it.builtIn }?.name.orEmpty(),
            hint = stringResource(R.string.eq_name_hint),
            confirm = stringResource(R.string.save),
            maxLength = 24,
            onDone = { name ->
                val saved = vm.savePhoneEqProfile(
                    device,
                    PhoneEqProfile(PhoneEqProfile.USER + name, name, setting.gainsDb),
                )
                save(setting.copy(profileId = saved.id))
                saving = false
            },
            onDismiss = { saving = false },
        )
    }
    deleting?.let { profile ->
        ConfirmDialog(
            title = stringResource(R.string.eq_delete_title, profile.name),
            body = stringResource(R.string.eq_delete_body),
            confirm = stringResource(R.string.delete),
            onConfirm = {
                vm.deletePhoneEqProfile(device, profile.id)
                save(setting.copy(profileId = null))
                deleting = null
            },
            onDismiss = { deleting = null },
            destructive = true,
        )
    }
}

/** A hand-edited curve is custom again: it no longer is the preset it came from. */
private fun PhoneEqSetting.edited(band: Int, gainDb: Double): PhoneEqSetting = copy(
    profileId = null,
    gainsDb = PhoneEq.clamp(gainsDb.toMutableList().also { it[band] = gainDb }),
)

@Composable
private fun phoneEqProfileName(profile: PhoneEqProfile): String = if (!profile.builtIn) {
    profile.name
} else {
    stringResource(
        when (profile.name) {
            "flat" -> R.string.phone_eq_preset_flat
            "bass" -> R.string.phone_eq_preset_bass
            "vocal" -> R.string.phone_eq_preset_vocal
            "treble" -> R.string.phone_eq_preset_treble
            "movie" -> R.string.phone_eq_preset_movie
            "night" -> R.string.phone_eq_preset_night
            else -> R.string.unknown
        },
    )
}

@Composable
private fun bandHzLabel(hz: Int): String =
    if (hz < 1000) stringResource(R.string.hz, "$hz") else stringResource(R.string.khz, shortHz(hz).removeSuffix("k"))

/** The ten-band curve, low to high going right in every language; tap a point to pick its band. */
@Composable
private fun PhoneEqGraph(gainsDb: List<Double>, selected: Int, onSelect: (Int) -> Unit) {
    val c = Look.colors
    val gains = PhoneEq.clamp(gainsDb)
    Canvas(
        Modifier.fillMaxWidth().height(140.dp).pointerInput(gains.size) {
            detectTapGestures { at ->
                val left = 8.dp.toPx()
                val right = size.width - 8.dp.toPx()
                val i = ((at.x - left) / (right - left) * (gains.size - 1)).roundToInt()
                onSelect(i.coerceIn(gains.indices))
            }
        },
    ) {
        val left = 8.dp.toPx()
        val right = size.width - 8.dp.toPx()
        val top = 10.dp.toPx()
        val bottom = size.height - 10.dp.toPx()
        fun x(i: Int) = left + (right - left) * i / (gains.size - 1).coerceAtLeast(1)
        fun y(db: Double) = top + ((PhoneEq.MAX_DB - db) / (2 * PhoneEq.MAX_DB)).toFloat() * (bottom - top)
        for (db in listOf(PhoneEq.MAX_DB, 0.0, -PhoneEq.MAX_DB)) {
            drawLine(if (db == 0.0) c.label else c.hairline, Offset(left, y(db)), Offset(right, y(db)), 1.dp.toPx())
        }
        for (i in 0 until gains.size - 1) {
            drawLine(c.accent, Offset(x(i), y(gains[i])), Offset(x(i + 1), y(gains[i + 1])), 2.dp.toPx(), StrokeCap.Round)
        }
        gains.forEachIndexed { i, db ->
            val at = Offset(x(i), y(db))
            if (i == selected) {
                drawCircle(c.accent, 8.dp.toPx(), at)
                drawCircle(c.onAccent, 3.dp.toPx(), at)
            } else {
                drawCircle(c.panel, 4.dp.toPx(), at)
                drawCircle(c.accent, 4.dp.toPx(), at, style = Stroke(1.5.dp.toPx()))
            }
        }
    }
}

@Composable
private fun PhoneEqBandButton(label: String, gain: Double, selected: Boolean, onClick: () -> Unit) {
    val c = Look.colors
    Column(
        Modifier
            .width(56.dp)
            .heightIn(min = Look.shape.touch)
            .surface(Look.shape.control, if (selected) c.accent else c.panel, if (selected) c.accent else c.outline, raised = false)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = Look.type.label.copy(letterSpacing = 0.sp), color = if (selected) c.onAccent else c.secondaryText)
        Text(dbText(gain).removeSuffix(" dB"), style = Look.type.number, color = if (selected) c.onAccent else c.text)
    }
}

private fun kindLabel(kind: SpeakerKind): Int = when (kind) {
    SpeakerKind.SOUNDBAR -> R.string.speaker_soundbar
    SpeakerKind.PORTABLE -> R.string.speaker_portable
}

private fun routeLabel(route: SoundLink): Int = when (route) {
    SoundLink.ACTIVE -> R.string.speaker_route_active
    SoundLink.CONNECTED -> R.string.speaker_route_connected
    SoundLink.NOT_CONNECTED -> R.string.speaker_route_not_connected
    SoundLink.UNKNOWN -> R.string.speaker_route_unknown
}

private fun inputLabel(input: SpeakerInput): Int = when (input) {
    SpeakerInput.BLUETOOTH -> R.string.speaker_input_bluetooth
    SpeakerInput.HDMI_ARC -> R.string.speaker_input_hdmi_arc
    SpeakerInput.HDMI_IN -> R.string.speaker_input_hdmi_in
    SpeakerInput.OPTICAL -> R.string.speaker_input_optical
    SpeakerInput.ANALOG -> R.string.speaker_input_analog
    SpeakerInput.USB -> R.string.speaker_input_usb
    SpeakerInput.AUX -> R.string.speaker_input_aux
}

private fun supportRouteLabel(route: SupportRoute): Int = when (route) {
    SupportRoute.PHONE_AUDIO -> R.string.speaker_support_route_phone_audio
    SupportRoute.PHONE_EQ -> R.string.speaker_support_route_phone_eq
    SupportRoute.ON_DEVICE -> R.string.speaker_support_route_on_device
    SupportRoute.MAKER_APP -> R.string.speaker_support_route_maker_app
    SupportRoute.NOT_AVAILABLE -> R.string.speaker_support_route_not_available
}

private fun capabilityLabel(id: String): Int = when (id) {
    "bluetooth_audio" -> R.string.speaker_cap_bluetooth_audio
    "phone_eq" -> R.string.speaker_cap_phone_eq
    "source" -> R.string.speaker_cap_source
    "bass" -> R.string.speaker_cap_bass
    "surround" -> R.string.speaker_cap_surround
    "battery" -> R.string.speaker_cap_battery
    "eq_modes" -> R.string.speaker_cap_eq_modes
    "lighting" -> R.string.speaker_cap_lighting
    "lighting_custom" -> R.string.speaker_cap_lighting_custom
    "dual_play" -> R.string.speaker_cap_dual_play
    "battery_percent" -> R.string.speaker_cap_battery_percent
    else -> R.string.unknown
}

private fun optionLabel(id: String): Int = when (id) {
    "clear_vocal_enhanced_bass" -> R.string.speaker_option_clear_vocal_enhanced_bass
    "clear_vocal" -> R.string.speaker_option_clear_vocal
    "enhanced_bass" -> R.string.speaker_option_enhanced_bass
    "standard" -> R.string.speaker_option_standard
    "party" -> R.string.speaker_option_party
    "water" -> R.string.speaker_option_water
    "forest" -> R.string.speaker_option_forest
    "my_style" -> R.string.speaker_option_my_style
    "off" -> R.string.speaker_option_off
    "high" -> R.string.speaker_option_high
    "mid" -> R.string.speaker_option_mid
    "low" -> R.string.speaker_option_low
    else -> R.string.unknown
}
