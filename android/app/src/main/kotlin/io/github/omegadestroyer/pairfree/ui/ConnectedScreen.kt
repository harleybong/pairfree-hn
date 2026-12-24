package io.github.omegadestroyer.pairfree.ui

import io.github.omegadestroyer.pairfree.brands.modelOf
import androidx.activity.compose.BackHandler


import io.github.omegadestroyer.pairfree.protocol.hearing.HearingTables
import io.github.omegadestroyer.pairfree.protocol.hearing.HearingTable
import io.github.omegadestroyer.pairfree.eq.BandEqTarget
import io.github.omegadestroyer.pairfree.protocol.SoundpeatsBandEq
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.omegadestroyer.pairfree.AppViewModel
import io.github.omegadestroyer.pairfree.R
import io.github.omegadestroyer.pairfree.bluetooth.Brand
import io.github.omegadestroyer.pairfree.bluetooth.EarbudsConnection
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.bluetooth.BatteryEstimates
import io.github.omegadestroyer.pairfree.bluetooth.BatteryMonths
import io.github.omegadestroyer.pairfree.bluetooth.ReapplyResult
import io.github.omegadestroyer.pairfree.bluetooth.BatteryPart
import io.github.omegadestroyer.pairfree.bluetooth.BatteryParts
import io.github.omegadestroyer.pairfree.bluetooth.Profiles
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import kotlinx.coroutines.delay
import io.github.omegadestroyer.pairfree.eq.EqActions
import io.github.omegadestroyer.pairfree.eq.EqState
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.BatteryLevel
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Form
import io.github.omegadestroyer.pairfree.protocol.Model
import io.github.omegadestroyer.pairfree.protocol.SettingGroup
import io.github.omegadestroyer.pairfree.protocol.SettingTab
import io.github.omegadestroyer.pairfree.protocol.SoundpeatsSettings
import io.github.omegadestroyer.pairfree.protocol.apple.AppleModels
import io.github.omegadestroyer.pairfree.protocol.soundcore.SoundcoreState
import io.github.omegadestroyer.pairfree.protocol.soundcore.SoundcoreTouch
import io.github.omegadestroyer.pairfree.brands.Brands
import io.github.omegadestroyer.pairfree.brands.OwnHearingTest
import io.github.omegadestroyer.pairfree.protocol.blockedByLdac
import io.github.omegadestroyer.pairfree.status.StatusUi
import io.github.omegadestroyer.pairfree.ui.theme.Look

/** The Sonin tabs (direction F): earbuds, profiles, automation, settings. Sound and controls live inside Earbuds. */
internal enum class Tab(@StringRes val title: Int) {
    EARBUDS(R.string.tab_earbuds),
    PROFILES(R.string.tab_profiles),
    DEVICES(R.string.tab_devices),
    AUTOMATION(R.string.tab_automation),
    SETTINGS(R.string.tab_settings),
}

/** A screen inside the Earbuds tab, reached from its action tiles; back returns to the tab first. */
internal enum class EarbudsSub { SOUND, CONTROLS, ANC }

/** The tabs for connected earbuds. [live] is false while the channel is being reopened; the last state stays. */
@Composable
internal fun ConnectedScreen(vm: AppViewModel, device: Paired, live: Boolean, localSleep: LocalSleepSelection, onAutomation: () -> Unit = {}, requestedTab: Tab? = null, onRequestedTabDone: () -> Unit = {}) {
    val state by vm.connection.state.collectAsStateWithLifecycle()
    val model = remember(device, state.firmware?.code, state.firmware?.text, state.supports(Command.BATTERY_RIGHT)) { modelOf(device, state) }
    LaunchedEffect(device.address, model) { vm.openEqualizer(device, model) }
    val eq by vm.equalizer.state.collectAsStateWithLifecycle()
    val extra by vm.connection.extra.collectAsStateWithLifecycle()
    val soundcore = extra as? SoundcoreState
    val brandSettings by vm.connection.settings.collectAsStateWithLifecycle()
    // The driver's rows, or for SOUNDPEATS earbuds the rows that follow from the state they answered. Battery and
    // signal updates leave the rows alone: only the values they read are part of the key.
    val settingsState = if (device.brand == Brand.SOUNDPEATS) {
        state.values.filterKeys { it in SoundpeatsSettings.stateCommands }
    } else {
        null
    }
    val settings = remember(device.brand, model, brandSettings, settingsState) { Brands[device.brand].groups(state, model, brandSettings) }
    val lastReapply by vm.connection.lastReapply.collectAsStateWithLifecycle()
    val status by vm.statusUi.collectAsStateWithLifecycle()
    val prompt by vm.statusPrompt.collectAsStateWithLifecycle()
    val pendingProfile by vm.pendingProfile.collectAsStateWithLifecycle()
    val openBatteryFor by vm.openBatteryFor.collectAsStateWithLifecycle()
    val pairedDevices by vm.paired.collectAsStateWithLifecycle()
    LaunchedEffect(device.address) { vm.refreshSoundOnly() }
    StatusPrompts(prompt, device.address, vm::statusPromptDone)
    ConnectedScreen(
        device, state, vm, eq, vm.equalizer, live = live, touch = soundcore?.let(SoundcoreTouch::of), settings = settings,
        status = status?.takeIf { it.address == device.address }, localSleep = localSleep,
        connection = vm.connection, profileGroups = brandSettings, lastReapply = lastReapply,
        pendingProfile = pendingProfile?.takeIf { it.address == device.address }?.profile,
        onPendingProfileDone = vm::clearPendingProfile,
        openBattery = openBatteryFor == device.address,
        pairedDevices = pairedDevices,
        requestedTab = requestedTab,
        onRequestedTabDone = onRequestedTabDone,
        onOpenBatteryDone = vm::clearOpenBattery,
    )
}

/**
 * [touch] is the Soundcore earbuds' touch controls, from the last state they sent; null for other
 * brands. [settings] are the brand's own settings beyond the shared ones, drawn on their tabs.
 * [status] is the choice of battery notification, on the Device tab.
 */
@Composable
internal fun ConnectedScreen(
    device: Paired,
    state: EarbudState,
    actions: EarbudsActions,
    eq: EqState?,
    eqActions: EqActions,
    startTab: Tab = Tab.EARBUDS,
    startSub: EarbudsSub? = null,
    live: Boolean = true,
    touch: SoundcoreTouch? = null,
    settings: List<SettingGroup> = emptyList(),
    status: StatusUi? = null,
    localSleep: LocalSleepSelection? = null,
    /** The connection the profiles and the reapply choice act on; null in previews, which show neither. */
    connection: EarbudsConnection? = null,
    /** The connection's own setting rows, which a profile is planned from; [settings] may hold rows derived for the screens. */
    profileGroups: List<SettingGroup> = emptyList(),
    /** What the reapply on this connection did, announced once below; null while nothing was reapplied. */
    lastReapply: ReapplyResult? = null,
    /** A profile a notification button asked for on this device, if any. */
    pendingProfile: UseProfile? = null,
    onPendingProfileDone: () -> Unit = {},
    /** A low case alert asked for this device's battery screen. */
    openBattery: Boolean = false,
    onOpenBatteryDone: () -> Unit = {},
    /** Every paired pair, for the automation tab; empty in previews. */
    pairedDevices: List<Paired> = emptyList(),
    /** A tab a shortcut asked for, applied once. */
    requestedTab: Tab? = null,
    onRequestedTabDone: () -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(startTab) }
    // The multipoint peer list, only where the protocol exposes it (Baseus, Soundcore,
    // Huawei, OnePlus, Yandex): its own tab, and nowhere else. No list, no tab.
    val peerGroups = settings.filter { it.key.contains("peers") && it.settings.isNotEmpty() }
    val devicesVisible = peerGroups.isNotEmpty()
    var sub by rememberSaveable { mutableStateOf(startSub) }
    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            tab = requestedTab
            sub = null
            onRequestedTabDone()
        }
    }
    // Back walks inside the app first: a sub-screen returns to Earbuds, any tab returns to
    // Earbuds, and only Earbuds itself lets back close the app.
    BackHandler(enabled = sub != null) { sub = null }
    BackHandler(enabled = sub == null && tab != Tab.EARBUDS) { tab = Tab.EARBUDS }
    var editProfiles by rememberSaveable { mutableStateOf(false) }
    // A short notice at the foot of the screen, as the profiles preview has it; the count makes the
    // same words shown twice in a row count as a new notice each time.
    var notice by remember(device.address) { mutableStateOf<Pair<Int, String>?>(null) }
    val showNotice: (String) -> Unit = { text -> notice = ((notice?.first ?: 0) + 1) to text }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(NOTICE_MS)
            notice = null
        }
    }
    // The profile applying now, held here so switching tabs mid-application keeps the cards
    // disabled and the outcome still lands.
    var applyingProfile by remember(device.address) { mutableStateOf<UseProfile?>(null) }
    // A reapply that finished before this screen opened is not announced again; one that
    // finishes while it is open is, on whichever tab.
    val resources = LocalResources.current
    var announcedReapply by remember(device.address) { mutableStateOf(lastReapply) }
    LaunchedEffect(lastReapply) {
        val result = lastReapply
        if (result != null && result !== announcedReapply) {
            announcedReapply = result
            showNotice(resources.getString(if (result.failed > 0) R.string.reapply_failed else R.string.reapply_done))
        }
    }
    var batteryScreen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openBattery) {
        if (openBattery) {
            batteryScreen = true
            onOpenBatteryDone()
        }
    }
    // A profile from a notification button: with the channel open it asks the restart
    // confirmation here; with no channel yet it says to tap the profile, as the preview
    // has it, instead of holding the QCY channel in the background.
    var confirmingPending by remember(device.address) { mutableStateOf<UseProfile?>(null) }
    // The guard is redone here from the live state and rows, not trusted from
    // when the notification was built or tapped. State and rows are effect keys
    // so a first reading that lands after the tap decides, and a channel that
    // just opened gets a moment to report before an empty state is believed.
    LaunchedEffect(pendingProfile, live, state, profileGroups) {
        val profile = pendingProfile ?: return@LaunchedEffect
        if (!live || connection == null) {
            showNotice(resources.getString(R.string.status_profile_tap))
            onPendingProfileDone()
            return@LaunchedEffect
        }
        if (state.values.isEmpty() && profileGroups.isEmpty()) delay(FIRST_READ_WAIT_MS)
        val settings = connection.profileStore(device.address)?.load(profile) ?: Profiles.defaults(profile)
        if (Profiles.needsRestart(settings, state, profileGroups)) {
            confirmingPending = profile
        } else {
            applyingProfile = profile
            connection.applyProfile(profile) { result ->
                applyingProfile = null
                val name = resources.getString(profileName(profile))
                showNotice(
                    when {
                        result.failed > 0 -> resources.getString(R.string.profile_failed)
                        result.skipped > 0 -> resources.getQuantityString(
                            R.plurals.profile_applied_skipped, result.skipped, name, result.skipped,
                        )
                        else -> resources.getString(R.string.profile_applied, name)
                    },
                )
            }
        }
        onPendingProfileDone()
    }
    confirmingPending?.let { profile ->
        ConfirmDialog(
            title = stringResource(R.string.profile_restart_title, stringResource(profileName(profile))),
            body = stringResource(R.string.profile_restart_body),
            confirm = stringResource(R.string.profile_apply_button),
            onConfirm = {
                applyingProfile = profile
                connection?.applyProfile(profile) { result ->
                    applyingProfile = null
                    val name = resources.getString(profileName(profile))
                    showNotice(
                        when {
                            result.failed > 0 -> resources.getString(R.string.profile_failed)
                            result.skipped > 0 -> resources.getQuantityString(
                                R.plurals.profile_applied_skipped, result.skipped, name, result.skipped,
                            )
                            else -> resources.getString(R.string.profile_applied, name)
                        },
                    )
                }
            },
            onDismiss = { confirmingPending = null },
        )
    }
    var fitTest by rememberSaveable { mutableStateOf(false) }
    var hearingTest by rememberSaveable { mutableStateOf(false) }
    var sealCheck by rememberSaveable { mutableStateOf(false) }
    var sleepSounds by rememberSaveable { mutableStateOf(false) }
    var finder by rememberSaveable { mutableStateOf(false) }
    val model = remember(device, state.firmware?.code, state.firmware?.text, state.supports(Command.BATTERY_RIGHT)) { modelOf(device, state) }
    if (batteryScreen && connection != null) {
        BatteryScreen(device, state, connection) { batteryScreen = false }
        return
    }
    if (editProfiles && connection != null) {
        EditProfilesScreen(device, state, profileGroups, connection) { editProfiles = false }
        return
    }
    if (sealCheck) {
        SealCheckScreen(onClose = { sealCheck = false })
        return
    }
    val uploader = if (Brands[device.brand].offersSleepSounds(device)) actions.sleepUploader() else null
    if (sleepSounds && uploader != null) {
        SleepSoundScreen(device.address, uploader, settings, onClose = { sleepSounds = false })
        return
    }
    if (fitTest) {
        FitTestScreen(device, state, actions, onClose = { fitTest = false })
        return
    }
    val oneplusTest = remember(device.address, state.firmware?.code, live) { actions.oneplusHearingTest() }
    if (hearingTest && oneplusTest != null) {
        // The test that was there when the screen opened stays until it closes; a new one mid-test would start its points over.
        val running = remember { oneplusTest }
        OneplusHearingTestScreen(running, actions::sendFrames, onClose = { hearingTest = false })
        return
    }
    val ownHearing = Brands[device.brand].ownHearingTest(device)
    val jblPersonifi = if (ownHearing is OwnHearingTest.Jbl) remember(device.address, state.firmware?.code, live) { actions.jblPersonifi() } else null
    if (hearingTest && jblPersonifi != null) {
        // As the Oneplus test: the hold on the channel that was there when the screen opened stays until it closes.
        val host = remember { jblPersonifi }
        JblPersonifiScreen(host, onClose = { hearingTest = false })
        return
    }
    val soundcoreHearing = if (ownHearing is OwnHearingTest.Soundcore) remember(device.address, state.firmware?.code, live) { actions.soundcoreHearing() } else null
    if (hearingTest && soundcoreHearing != null) {
        // As the Oneplus test: the hold on the channel that was there when the screen opened stays until it closes.
        val host = remember { soundcoreHearing }
        SoundcoreHearingScreen(host, onClose = { hearingTest = false })
        return
    }
    val soundcoreHearId5 = if (ownHearing is OwnHearingTest.SoundcoreHearId5) remember(device.address, state) { actions.soundcoreHearId5() } else null
    if (hearingTest && soundcoreHearId5 != null) {
        // As the Oneplus test: the hold on the channel that was there when the screen opened stays until it closes.
        val host = remember { soundcoreHearId5 }
        SoundcoreHearId5Screen(host, onClose = { hearingTest = false })
        return
    }
    val qcyHearing = ownHearing as? OwnHearingTest.Qcy
    if (hearingTest && qcyHearing != null) {
        QcyPersonalScreen(qcyHearing.spec, actions::sendFrames, onClose = { hearingTest = false })
        return
    }
    val samsungHearing = ownHearing is OwnHearingTest.Samsung
    if (hearingTest && ownHearing is OwnHearingTest.Samsung) {
        SamsungHearingTestScreen(ownHearing.legacy, actions::sendFrames, onClose = { hearingTest = false })
        return
    }
    if (finder && eq != null && eq.target.hasCustom) {
        EqFinderScreen(eq, eqActions, stringResource(R.string.finder_result), onClose = { finder = false })
        return
    }
    val hearing = hearingTable(device, eq)
    if (hearingTest && eq != null && hearing != null) {
        HearingTestScreen(eq, hearing, (eq.target as? BandEqTarget)?.source is SoundpeatsBandEq, stringResource(R.string.hearing_test_result), eqActions::applyCurve, onClose = { hearingTest = false })
        return
    }
    // Direction F: a floating bar on the phone; from 600 dp a side rail and the same screens in
    // two columns where they have blocks to split, in portrait, landscape and split window alike,
    // because the width decides, not the device.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tablet = maxWidth >= 600.dp
        LaunchedEffect(devicesVisible) { if (!devicesVisible && tab == Tab.DEVICES) tab = Tab.EARBUDS }
        val content: @Composable () -> Unit = {
            val reduceMotion = androidx.compose.ui.platform.LocalContext.current.contentResolver.let {
                android.provider.Settings.Global.getFloat(it, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
            }
            val tabMs = if (Look.newInterface) 320 else 180
            AnimatedContent(
                targetState = sub to tab,
                transitionSpec = {
                    if (reduceMotion) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    else (fadeIn(tween(tabMs)) + slideInHorizontally(tween(tabMs)) { it / 12 }) togetherWith
                        (fadeOut(tween(tabMs * 2 / 3)) + slideOutHorizontally(tween(tabMs * 2 / 3)) { -it / 12 })
                },
                label = "tabTransition",
            ) { (currentSub, currentTab) ->
            Box(Modifier.fillMaxSize()) {
                when {
                    currentSub == EarbudsSub.SOUND -> SubScreen(stringResource(R.string.tab_sound), { sub = null }) {
                        SoundScreen(
                            eq, eqActions, if (Brands[device.brand].offersRecording) actions::openCapture else null, settings, actions::changeSetting,
                            unavailableNote = Brands[device.brand].eqNote(device).text,
                            onHearingTest = if (samsungHearing || qcyHearing != null || jblPersonifi != null || soundcoreHearing != null || soundcoreHearId5 != null || oneplusTest != null || hearing != null) ({ hearingTest = true }) else null,
                            onFinder = if (eq != null && eq.target.hasCustom) ({ finder = true }) else null,
                        )
                    }
                    currentSub == EarbudsSub.CONTROLS -> SubScreen(stringResource(R.string.tab_controls), { sub = null }) {
                        ControlsScreen(device, state, actions, touch, settings, model)
                    }
                    currentSub == EarbudsSub.ANC -> SubScreen(stringResource(R.string.noise_control), { sub = null }) {
                        TabContent {
                            if (state.supports(Command.ANC_MODE) && model?.code != "A3954") NoiseControl(state, actions)
                            SettingGroups(settings.filter { group -> group.settings.any { it.key.contains("anc") || it.key.contains("qcy_ai") } }, SettingTab.HOME, actions::changeSetting)
                        }
                    }
                    currentTab == Tab.EARBUDS -> HomeScreen(
                        device, state, model, actions, live, eq,
                        connection = connection,
                        onOpenBattery = { batteryScreen = true },
                        onOpenControls = { sub = EarbudsSub.CONTROLS },
                        onOpenAnc = { sub = EarbudsSub.ANC },
                    ) { sub = EarbudsSub.SOUND }
                    currentTab == Tab.PROFILES -> ProfilesTab(
                        device, state, profileGroups, connection, live, applyingProfile,
                        { applyingProfile = it }, { editProfiles = true }, showNotice,
                    )
                    currentTab == Tab.DEVICES && devicesVisible -> TabContent {
                        SoninHeader()
                        Text(stringResource(R.string.tab_devices), style = Look.type.title)
                        SettingGroups(peerGroups, SettingTab.DEVICE, actions::changeSetting)
                    }
                    currentTab == Tab.AUTOMATION -> AutomationScreen(
                        pairedDevices.ifEmpty { listOf(device) }, device.address,
                    ) { tab = Tab.EARBUDS }
                    else -> DeviceScreen(device, state, model, actions, settings.filterNot { it.key.contains("peers") }, status, { fitTest = true }, { sealCheck = true }, if (uploader != null) ({ sleepSounds = true }) else null, localSleep)
                }
                notice?.let { (_, text) ->
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(start = 16.dp, end = 16.dp, bottom = if (tablet) 16.dp else 104.dp)
                            .surface(Look.shape.control, Look.colors.raised, Look.colors.outline)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(text, style = Look.type.small)
                    }
                }
            }
            }
            if (false) Box(Modifier.fillMaxSize()) {
                when {
                    sub == EarbudsSub.SOUND -> SubScreen(stringResource(R.string.tab_sound), { sub = null }) {
                        // With no equalizer to offer yet, a recording from the official app adds it.
                        SoundScreen(
                            eq, eqActions, if (Brands[device.brand].offersRecording) actions::openCapture else null, settings, actions::changeSetting,
                            unavailableNote = Brands[device.brand].eqNote(device).text,
                            onHearingTest = if (samsungHearing || qcyHearing != null || jblPersonifi != null || soundcoreHearing != null || soundcoreHearId5 != null || oneplusTest != null || hearing != null) ({ hearingTest = true }) else null,
                            onFinder = if (eq != null && eq.target.hasCustom) ({ finder = true }) else null,
                        )
                    }
                    sub == EarbudsSub.CONTROLS -> SubScreen(stringResource(R.string.tab_controls), { sub = null }) {
                        ControlsScreen(device, state, actions, touch, settings, model)
                    }
                    sub == EarbudsSub.ANC -> SubScreen(stringResource(R.string.noise_control), { sub = null }) {
                        TabContent {
                            if (state.supports(Command.ANC_MODE) && model?.code != "A3954") NoiseControl(state, actions)
                            SettingGroups(settings.filter { group -> group.settings.any { it.key.contains("anc") || it.key.contains("qcy_ai") } }, SettingTab.HOME, actions::changeSetting)
                        }
                    }
                    tab == Tab.EARBUDS -> HomeScreen(
                        device, state, model, actions, live, eq,
                        connection = connection,
                        onOpenBattery = { batteryScreen = true },
                        onOpenControls = { sub = EarbudsSub.CONTROLS },
                        onOpenAnc = { sub = EarbudsSub.ANC },
                    ) { sub = EarbudsSub.SOUND }
                    tab == Tab.PROFILES -> ProfilesTab(
                        device, state, profileGroups, connection, live, applyingProfile,
                        { applyingProfile = it }, { editProfiles = true }, showNotice,
                    )
                    tab == Tab.AUTOMATION -> AutomationScreen(
                        pairedDevices.ifEmpty { listOf(device) }, device.address,
                    ) { tab = Tab.EARBUDS }
                    else -> DeviceScreen(device, state, model, actions, settings.filterNot { it.key.contains("peers") }, status, { fitTest = true }, { sealCheck = true }, if (uploader != null) ({ sleepSounds = true }) else null, localSleep)
                }
                notice?.let { (_, text) ->
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(start = 16.dp, end = 16.dp, bottom = if (tablet) 16.dp else 104.dp)
                            .surface(Look.shape.control, Look.colors.raised, Look.colors.outline)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(text, style = Look.type.small)
                    }
                }
            }
        }
        if (tablet) {
            Row(Modifier.fillMaxSize()) {
                TabRail(tab, devicesVisible) { tab = it; sub = null }
                Box(Modifier.weight(1f)) { content() }
            }
        } else {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().padding(bottom = 88.dp)) { content() }
                FloatingTabBar(tab, Modifier.align(Alignment.BottomCenter), devicesVisible = devicesVisible) { tab = it; sub = null }
            }
        }
    }
}

/**
 * The hearing test PairFree runs for [device], where its brand's app has one that becomes an EQ PairFree can set: so far
 * SOUNDPEATS' (docs/soundpeats/PROTOCOL.md section 13), on the models whose EQ PairFree knows.
 */
private fun hearingTable(device: Paired, eq: EqState?): HearingTable? = when {
    eq == null -> null
    device.brand == Brand.SOUNDPEATS && (eq.target as? BandEqTarget)?.source is SoundpeatsBandEq -> HearingTables.SOUNDPEATS
    // Above the vendors' apps (owner, 2026-11-10): any earbuds with a custom curve of three bands or more can take the same phone-run test, with the
    // SOUNDPEATS tone table and PairFree's own merge onto their bands (HearingEq.interpolated). Their apps' hearing tests (Samsung, Soundcore, JBL ...)
    // are a different kind: see docs/FIT_AND_HEARING_TESTS.md.
    eq.target.hasCustom && eq.layout.bands.size >= HEARING_MIN_BANDS -> HearingTables.SOUNDPEATS
    else -> null
}

private const val HEARING_MIN_BANDS = 3

/** How long a short notice (a profile applied, settings reapplied) stays at the foot of the screen. */
private const val NOTICE_MS = 4_000L

/** How long a pending profile waits for the first state reading on a channel that just opened. */
private const val FIRST_READ_WAIT_MS = 3_000L

/** The model's table entry, as its brand finds it from the name and what the earbuds have answered so far. */

/** A tab's content: scrolls if it must, 16 px gutters, 16 px between blocks. On a wide window it keeps a readable measure. */
@Composable
internal fun TabContent(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = if (maxWidth >= 600.dp) ((maxWidth - 760.dp) / 2).coerceAtLeast(16.dp) else 16.dp
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = side, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            content()
        }
    }
}

/** Blocks in one column on the phone and two columns from 600 dp, the same blocks in the same order. */
@Composable
internal fun BlocksContent(blocks: List<@Composable () -> Unit>) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 600.dp) {
            val split = (blocks.size + 1) / 2
            Row(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    blocks.take(split).forEach { it() }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    blocks.drop(split).forEach { it() }
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                blocks.forEach { it() }
            }
        }
    }
}

/** A screen inside the Earbuds tab, with its way back named at the top. */
@Composable
private fun SubScreen(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SoninHeader(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppButton("‹ " + stringResource(R.string.tab_earbuds), onBack)
            Text(title, style = Look.type.heading)
        }
        Box(Modifier.weight(1f)) { content() }
    }
}

/** The Profiles tab: the three profiles, editing them and what happens on reconnect. */
@Composable
private fun ProfilesTab(
    device: Paired,
    state: EarbudState,
    profileGroups: List<SettingGroup>,
    connection: EarbudsConnection?,
    live: Boolean,
    applyingProfile: UseProfile?,
    onApplyingChange: (UseProfile?) -> Unit,
    onEditProfiles: () -> Unit,
    onNotice: (String) -> Unit,
) {
    if (connection == null) {
        TabContent { SoninHeader(); Text(stringResource(R.string.profiles_title), style = Look.type.title) }
        return
    }
    BlocksContent(
        listOf(
            { SoninHeader() },
            { Text(stringResource(R.string.tab_profiles), style = Look.type.title) },
            {
                ProfilesSection(
                    device, state, profileGroups, connection, live, applyingProfile,
                    onApplyingChange, onEditProfiles, onNotice,
                )
            },
            { ReapplySection(device, connection) },
        ),
    )
}

@Composable
private fun HomeScreen(
    device: Paired,
    state: EarbudState,
    model: Model?,
    actions: EarbudsActions,
    live: Boolean,
    eq: EqState?,
    connection: EarbudsConnection? = null,
    onOpenBattery: () -> Unit = {},
    onOpenControls: () -> Unit = {},
    onOpenAnc: () -> Unit = {},
    onOpenSound: () -> Unit,
) {
    val form = model?.form ?: Form.EARBUDS
    val art = remember(state.firmware?.code, device.name, form) { deviceArt(state.firmware?.code, device.name, form) }
    // Battery by part: earbuds show left, case and right; headphones and speakers show their one
    // battery and no case or sides (BatteryParts).
    val wholeProduct = AppleModels.b2p(device.name) != null
    val reported = buildSet {
        if (state.supports(Command.BATTERY_LEFT)) add(BatteryPart.LEFT)
        if (state.supports(Command.BATTERY_RIGHT)) add(BatteryPart.RIGHT)
        if (state.supports(Command.BATTERY_CASE)) add(BatteryPart.CASE)
    }
    val parts = if (wholeProduct) {
        listOf(BatteryPart.LEFT).filter { it in reported }
    } else {
        BatteryParts.shown(model?.form, reported).filter { it in reported }
    }
    val batteries = listOf(BatteryPart.LEFT, BatteryPart.CASE, BatteryPart.RIGHT)
        .filter { it in parts }
        .map { part ->
            when (part) {
                BatteryPart.LEFT -> Battery(
                    when {
                        wholeProduct -> R.string.earbuds_battery
                        form == Form.SPEAKER -> R.string.speaker
                        form == Form.HEADPHONES -> R.string.headphones
                        else -> R.string.left
                    },
                    state.battery(Command.BATTERY_LEFT), art.bud, mirrored = false, part = part,
                )
                BatteryPart.CASE -> Battery(R.string.case_label, state.battery(Command.BATTERY_CASE), art.case, mirrored = false, part = part)
                BatteryPart.RIGHT -> Battery(R.string.right, state.battery(Command.BATTERY_RIGHT), art.bud, mirrored = true, part = part)
            }
        }
    val reportOnly = model?.reportOnly == true || Brands[device.brand].reportOnlyWhenUnknown && model == null
    if (Look.newInterface) {
        BlocksContent(
            listOf(
                { SoninHeader(subtitle = stringResource(if (live) R.string.header_connected_now else R.string.reconnecting), connected = live) },
                {
                    NewHeroPanel(device, state, model, live, batteries, connection, onOpenBattery)
                },
                {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (live) SoundLinkCard(device.address)
                        if (reportOnly) {
                            Panel {
                                Text(stringResource(R.string.report_only_title), style = Look.type.heading)
                                Text(stringResource(R.string.report_only_note), style = Look.type.small, color = Look.colors.secondaryText)
                            }
                        }
                        ActionTiles(state, model, actions, eq, onOpenSound, onOpenAnc)
                        AppButton(stringResource(R.string.tab_controls), onOpenControls, Modifier.fillMaxWidth())
                        AppButton(stringResource(R.string.other_earbuds), actions::switchEarbuds, Modifier.fillMaxWidth())
                    }
                },
            ),
        )
        return
    }
    // Direction F, block by block: hero with the earbuds and their batteries, the four actions,
    // then the detailed controls. Profiles, automation and other devices live in their own tabs
    // or in the device picker, never duplicated on the connected home. Two columns on a tablet.
    BlocksContent(
        listOf(
            { SoninHeader() },
            {
                HeroPanel {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(device.shownName, style = Look.type.title.copy(fontSize = 26.sp, lineHeight = 32.sp))
                            val firmware = state.firmware?.let { stringResource(R.string.firmware, it.version) }
                            val link = stringResource(if (live) R.string.connected else R.string.reconnecting)
                            Label(listOfNotNull(link, firmware).joinToString("  ·  "), color = if (live) Look.colors.secondaryText else Look.colors.accent)
                        }
                        AppButton(stringResource(R.string.other_earbuds), actions::switchEarbuds)
                    }
                    if (form == Form.EARBUDS) {
                        EarbudsHeroDrawing(Modifier.align(Alignment.CenterHorizontally).fillMaxWidth().height(150.dp))
                    } else {
                        val hero = art.case ?: art.bud
                        if (hero != null) {
                            Image(
                                deviceArtPainter(hero),
                                contentDescription = null,
                                modifier = Modifier.align(Alignment.CenterHorizontally).fillMaxWidth().height(150.dp),
                            )
                        }
                    }
                    if (batteries.isEmpty()) {
                        if (AppleModels.bcd(device.name) != null) Label(stringResource(R.string.beats_bcd_home))
                        else if (state.pairing == 0) Label(stringResource(R.string.waiting_pairing))
                        else if (!reportOnly) Label(stringResource(R.string.reading))
                    } else {
                        // Tick while on view so the last reading keeps up even
                        // when the percent, and so the state, does not change.
                        var now by remember(device.address) { mutableStateOf(System.currentTimeMillis() / 1000) }
                        LaunchedEffect(device.address) {
                            while (true) {
                                delay(30_000L)
                                now = System.currentTimeMillis() / 1000
                            }
                        }
                        val history = remember(device.address) { connection?.batteryHistory(device.address) }
                        val lastCase = if (BatteryPart.CASE in parts) history?.lastReading(BatteryPart.CASE, now) else null
                        Column(
                            Modifier.clickable(role = Role.Button, onClick = onOpenBattery),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Label(stringResource(R.string.battery))
                            Physical {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    for (b in batteries) BatteryItem(b, Modifier.weight(1f), history, now)
                                }
                            }
                            if (BatteryPart.CASE in parts) {
                                Text(lastReadingText(lastCase?.epochSeconds, now), style = Look.type.small, color = Look.colors.secondaryText)
                            }
                            Text(stringResource(R.string.battery_tap_history), style = Look.type.small, color = Look.colors.secondaryText)
                        }
                    }
                }
            },
            {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (live) SoundLinkCard(device.address)
                    if (reportOnly) {
                        Panel {
                            Text(stringResource(R.string.report_only_title), style = Look.type.heading)
                            Text(stringResource(R.string.report_only_note), style = Look.type.small, color = Look.colors.secondaryText)
                        }
                    }
                    ActionTiles(state, model, actions, eq, onOpenSound, onOpenAnc)
                    AppButton(stringResource(R.string.tab_controls), onOpenControls, Modifier.fillMaxWidth())
                }
            },
        ),
    )
}

/**
 * The preview's hero: the device name and state centred, the drawing of its
 * format (stem buds in front of the case, stemless buds, headset, speaker),
 * battery cards with the big number and bar, and the learned forecast row.
 */
@Composable
private fun NewHeroPanel(
    device: Paired,
    state: EarbudState,
    model: Model?,
    live: Boolean,
    batteries: List<Battery>,
    connection: EarbudsConnection?,
    onOpenBattery: () -> Unit,
) {
    val c = Look.colors
    Panel {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(device.shownName, style = Look.type.heading.copy(fontSize = 17.sp, lineHeight = 22.sp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            val meta = listOfNotNull(
                state.firmware?.let { stringResource(R.string.firmware, it.version) },
                stringResource(if (live) R.string.connected else R.string.reconnecting),
                if (state.switch(Command.LDAC) == true) stringResource(R.string.ldac) else null,
            ).joinToString("  ·  ")
            Text(meta, style = Look.type.small, color = c.secondaryText, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        DeviceFormatDrawing(
            deviceFormat(model?.form, device.name),
            Modifier.align(Alignment.CenterHorizontally).fillMaxWidth().height(168.dp),
        )
        if (batteries.isEmpty()) {
            Text(stringResource(R.string.reading), style = Look.type.small, color = c.secondaryText, modifier = Modifier.align(Alignment.CenterHorizontally))
        } else {
            var now by remember(device.address) { mutableStateOf(System.currentTimeMillis() / 1000) }
            LaunchedEffect(device.address) {
                while (true) {
                    delay(30_000L)
                    now = System.currentTimeMillis() / 1000
                }
            }
            val history = remember(device.address) { connection?.batteryHistory(device.address) }
            Column(
                Modifier.clickable(role = Role.Button, onClick = onOpenBattery),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Physical {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        for (b in batteries) NewBatteryCard(b, Modifier.weight(1f))
                    }
                }
                // One forecast row, from the part that runs out first (or fills
                // last while charging), learned from this phone's readings.
                val forecast = remember(history, batteries, now) {
                    val today = java.time.LocalDate.now()
                    batteries.mapNotNull { b ->
                        val f = history?.let {
                            BatteryEstimates.forecast(
                                it.samples(now), b.part, now, it.monthlySummaries(),
                                BatteryMonths.key(today.year, today.monthValue),
                            )
                        }
                        val minutes = if (b.reading?.charging == true) f?.minutesToFull else f?.minutesToEmpty
                        minutes?.let { it to (b.reading?.charging == true) }
                    }.minByOrNull { it.first }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.battery_forecast_learned), style = Look.type.small, color = c.secondaryText)
                    Text(
                        forecast?.let {
                            stringResource(
                                if (it.second) R.string.battery_forecast_full_short else R.string.battery_forecast_empty_short,
                                forecastDurationText(it.first),
                            )
                        } ?: stringResource(R.string.battery_forecast_learning),
                        style = Look.type.small.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                    )
                }
            }
        }
    }
}

/** One preview battery card: raised, radius 16, number 26, label, orange bar. */
@Composable
private fun NewBatteryCard(battery: Battery, modifier: Modifier = Modifier) = Reading {
    val c = Look.colors
    Column(
        modifier
            .surface(RoundedCornerShape(16.dp), c.raised, null)
            .padding(horizontal = 8.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        val reading = battery.reading
        val percent = reading?.takeIf { it.isPercent }?.percent
        Text(
            when {
                percent != null -> stringResource(R.string.percent, percent)
                reading?.level != null -> "${reading.level}/${reading.levels}"
                else -> stringResource(R.string.unknown)
            },
            style = Look.type.bigNumber,
        )
        Text(stringResource(battery.label), style = Look.type.small, color = c.secondaryText)
        if (reading?.charging == true) {
            Text(stringResource(R.string.battery_charging), style = Look.type.small, color = c.accent)
        }
        Spacer(Modifier.height(7.dp))
        LevelBar(percent)
    }
}

/**
 * The actions of direction F: game mode, multipoint, in-ear detection and LDAC as switches, ANC
 * and EQ opening their screens inside the Earbuds tab. A tile the earbuds did not answer for is
 * left out, so in-ear detection and LDAC only show when the earbuds report them.
 */
@Composable
private fun ActionTiles(
    state: EarbudState,
    model: Model?,
    actions: EarbudsActions,
    eq: EqState? = null,
    onOpenSound: () -> Unit,
    onOpenAnc: () -> Unit,
) {
    var ldacDialog by remember { mutableStateOf(false) }
    if (ldacDialog) LdacPhoneDialog { ldacDialog = false }
    if (Look.newInterface) {
        // The preview's action list: one card, icon square, title and state,
        // the switch at the end; ANC and EQ open their screens.
        Panel {
            Column {
                val rows = buildList<@Composable () -> Unit> {
                    if (state.supports(Command.ANC_MODE)) add {
                        NewActionRow(stringResource(R.string.noise_control), ancModeName(state), onClick = onOpenAnc)
                    }
                    if (state.supports(Command.GAME_MODE)) add {
                        NewSwitchRow(Command.GAME_MODE, stringResource(R.string.game_mode), state, model, actions)
                    }
                    if (state.supports(Command.MULTIPOINT)) add {
                        NewSwitchRow(Command.MULTIPOINT, stringResource(R.string.profile_multipoint), state, model, actions)
                    }
                    if (state.supports(Command.IN_EAR_DETECTION)) add {
                        NewSwitchRow(Command.IN_EAR_DETECTION, stringResource(R.string.in_ear_detection), state, model, actions)
                    }
                    if (state.supports(Command.LDAC)) add {
                        NewSwitchRow(Command.LDAC, stringResource(R.string.ldac), state, model, actions) { ldacDialog = true }
                    }
                    add {
                        NewActionRow(
                            stringResource(R.string.profile_eq),
                            eq?.let { currentProfileName(it) } ?: stringResource(R.string.tab_sound),
                            onClick = onOpenSound,
                        )
                    }
                }
                rows.forEachIndexed { i, row ->
                    if (i > 0) Divider()
                    row()
                }
            }
        }
        return
    }
    val tiles = buildList<@Composable (Modifier) -> Unit> {
        if (state.supports(Command.GAME_MODE)) add { m ->
            SwitchTile(Command.GAME_MODE, stringResource(R.string.game_mode), state, model, actions, m)
        }
        if (state.supports(Command.MULTIPOINT)) add { m ->
            SwitchTile(Command.MULTIPOINT, stringResource(R.string.profile_multipoint), state, model, actions, m)
        }
        if (state.supports(Command.IN_EAR_DETECTION)) add { m ->
            SwitchTile(Command.IN_EAR_DETECTION, stringResource(R.string.in_ear_detection), state, model, actions, m)
        }
        if (state.supports(Command.LDAC)) add { m ->
            SwitchTile(Command.LDAC, stringResource(R.string.ldac), state, model, actions, m) {
                ldacDialog = true
            }
        }
        if (state.supports(Command.ANC_MODE)) add { m ->
            ActionTile(stringResource(R.string.profile_anc), ancModeName(state), m, onOpenAnc)
        }
        add { m -> ActionTile(stringResource(R.string.profile_eq), eq?.let { currentProfileName(it) } ?: stringResource(R.string.tab_sound), m, onOpenSound) }
    }
    if (tiles.isEmpty()) return
    Panel {
        for (row in tiles.chunked(2)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (tile in row) tile(Modifier.weight(1f))
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ancModeName(state: EarbudState): String {
    val value = state.number(Command.ANC_MODE) ?: return stringResource(R.string.unknown)
    return when (Command.ANC_MODE.labels[value]) {
        "anc" -> stringResource(R.string.anc_cancelling)
        "transparency" -> stringResource(R.string.anc_transparency)
        "off" -> stringResource(R.string.anc_off)
        else -> stringResource(R.string.unknown)
    }
}

/** One preview action row: 38dp icon square, title, state under it, chevron. */
@Composable
private fun NewActionRow(title: String, subtitle: String, onClick: () -> Unit) {
    val c = Look.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 15.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        NewRowIcon()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Look.type.heading)
            Text(subtitle, style = Look.type.small, color = c.secondaryText)
        }
        Chevron()
    }
}

/** A preview switch row, with the state in words and the LDAC block named. */
@Composable
private fun NewSwitchRow(
    command: Command,
    title: String,
    state: EarbudState,
    model: Model?,
    actions: EarbudsActions,
    onTurnedOn: () -> Unit = {},
) {
    val c = Look.colors
    val on = state.switch(command) == true
    val blocked = state.blockedByLdac(command, model)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = on, enabled = !blocked, role = Role.Switch) {
                actions.set(command, if (it) 1 else 0)
                if (it) onTurnedOn()
            }
            .padding(vertical = 15.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        NewRowIcon()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Look.type.heading, color = if (blocked) c.secondaryText else c.text)
            Text(
                when {
                    blocked -> stringResource(R.string.needs_ldac_off)
                    on -> stringResource(R.string.on)
                    else -> stringResource(R.string.off)
                },
                style = Look.type.small,
                color = c.secondaryText,
            )
        }
        SwitchMark(on, enabled = !blocked)
    }
}

/** The preview's 38dp raised icon square with an orange mark. */
@Composable
private fun NewRowIcon() {
    val c = Look.colors
    Box(
        Modifier.size(38.dp).surface(RoundedCornerShape(12.dp), c.raised, null),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(20.dp)) {
            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            val ink = c.softAccent
            drawArc(ink, 180f, 180f, false, topLeft = Offset(size.width * 0.14f, size.height * 0.18f), size = Size(size.width * 0.72f, size.height * 0.64f), style = stroke)
            drawCircle(ink, size.width * 0.07f, Offset(size.width * 0.5f, size.height * 0.78f))
        }
    }
}

@Composable
private fun ActionTile(title: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Look.colors
    Column(
        modifier
            .fillMaxHeight()
            .surface(Look.shape.control, c.raised, c.outline)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.weight(1f))
            Chevron()
        }
        Text(value, style = Look.type.small, color = c.secondaryText)
    }
}

private data class Battery(@StringRes val label: Int, val reading: BatteryLevel?, @DrawableRes val drawing: Int?, val mirrored: Boolean, val part: BatteryPart)

/**
 * One battery: its drawing and name, then a percentage over a bar, or for earbuds that report
 * steps (fifths on the Space A40) one bar per step and no number, as their own app shows it.
 */
@Composable
private fun BatteryItem(battery: Battery, modifier: Modifier = Modifier, history: io.github.omegadestroyer.pairfree.bluetooth.BatteryHistoryStore? = null, now: Long = 0) = Reading {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (battery.drawing != null) {
            Image(
                deviceArtPainter(battery.drawing),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .graphicsLayer(scaleX = if (battery.mirrored) -1f else 1f),
            )
        }
        Label(stringResource(battery.label))
        if (battery.reading?.charging == true) {
            Text("⚡ " + stringResource(R.string.battery_charging), style = Look.type.small, color = Look.colors.accent)
        }
        val reading = battery.reading
        val level = reading?.level
        if (reading == null || level == null || reading.isPercent) {
            val percent = reading?.percent
            Text(
                percent?.let { stringResource(R.string.percent, it) } ?: stringResource(R.string.unknown),
                style = Look.type.bigNumber,
            )
            LevelBar(percent)
            val forecast = remember(history, battery.part, now, percent, reading?.charging) {
                history?.let {
                    val today = java.time.LocalDate.now()
                    BatteryEstimates.forecast(
                        it.samples(now), battery.part, now, it.monthlySummaries(),
                        BatteryMonths.key(today.year, today.monthValue),
                    )
                }
            }
            val minutes = if (reading?.charging == true) forecast?.minutesToFull else forecast?.minutesToEmpty
            Text(
                if (minutes != null) {
                    stringResource(
                        if (reading?.charging == true) R.string.battery_forecast_full_short else R.string.battery_forecast_empty_short,
                        forecastDurationText(minutes),
                    )
                } else {
                    stringResource(R.string.battery_forecast_learning)
                },
                style = Look.type.small,
                color = Look.colors.secondaryText,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        } else {
            // The bars take the place of the number, as tall as it, so a row that mixes them lines up.
            val bars = pluralStringResource(R.plurals.battery_bars, reading.levels, level, reading.levels)
            Box(
                Modifier
                    .fillMaxWidth()
                    .clearAndSetSemantics { contentDescription = bars },
                contentAlignment = Alignment.Center,
            ) {
                Text("0", style = Look.type.bigNumber, color = Color.Transparent)
                StepBar(level, reading.levels)
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun forecastDurationText(minutes: Int): String = when {
    minutes < 60 -> stringResource(R.string.battery_forecast_minutes, minutes)
    minutes % 60 == 0 -> stringResource(R.string.battery_forecast_hours, minutes / 60)
    else -> stringResource(R.string.battery_forecast_hours_minutes, minutes / 60, minutes % 60)
}

/** Translucent graphite hero with the orange glow of direction F. */
@Composable
private fun HeroPanel(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val c = Look.colors
    Box(
        Modifier.fillMaxWidth().clip(Look.shape.panel)
            .background(Brush.radialGradient(listOf(c.accent.copy(alpha = 0.20f), c.panel.copy(alpha = 0.92f)), center = Offset(0.78f, 0.08f), radius = 520f))
            .background(c.panel.copy(alpha = 0.72f)),
    ) {
        androidx.compose.foundation.layout.Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** Two earbuds drawn as earbuds, with stems and orange accents, never the oval case. */
@Composable
private fun EarbudsHeroDrawing(modifier: Modifier = Modifier) {
    val c = Look.colors
    Canvas(modifier) {
        val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
        fun bud(cx: Float, mirror: Float) {
            val cy = size.height * 0.38f
            val r = size.minDimension * 0.20f
            drawCircle(c.text, r, Offset(cx, cy), style = stroke)
            drawCircle(c.accent, r * 0.52f, Offset(cx + mirror * r * 0.18f, cy), style = stroke)
            drawLine(c.text, Offset(cx + mirror * r * 0.72f, cy + r * 0.55f), Offset(cx + mirror * r * 0.95f, size.height * 0.86f), stroke.width, StrokeCap.Round)
            drawCircle(c.accent, 3.dp.toPx(), Offset(cx + mirror * r * 0.95f, size.height * 0.88f))
        }
        bud(size.width * 0.36f, -1f)
        bud(size.width * 0.64f, 1f)
        drawRoundRect(c.outline, Offset(size.width * 0.43f, size.height * 0.68f), Size(size.width * 0.14f, size.height * 0.16f), androidx.compose.ui.geometry.CornerRadius(18f, 18f), style = stroke)
        drawCircle(c.accent, 3.dp.toPx(), Offset(size.width * 0.50f, size.height * 0.76f))
    }
}

/** The three noise modes, in the order docs/DESIGN.md gives. Their numbers come from data/soundpeats/commands.json. */
private enum class NoiseMode(val key: String, @StringRes val title: Int) {
    OFF("off", R.string.anc_off),
    CANCELLING("anc", R.string.anc_cancelling),
    TRANSPARENCY("transparency", R.string.anc_transparency),
    ;

    val value: Int get() = numberOf(Command.ANC_MODE, key)
}

/**
 * Off, Cancelling, Transparency. Under Cancelling, the scenes the earbuds report; under
 * Transparency, the levels they report. Modes outside these three select nothing.
 */
@Composable
private fun NoiseControl(state: EarbudState, actions: EarbudsActions) {
    val modes = NoiseMode.entries.filter { state.noiseModeValues?.contains(it.value) != false }
    val mode = modes.firstOrNull { it.value == state.number(Command.ANC_MODE) }
    val levels = when (mode) {
        NoiseMode.CANCELLING -> Command.ANC_LEVEL
        NoiseMode.TRANSPARENCY -> Command.TRANSPARENCY_LEVEL
        else -> null
    }
    val choices = levels?.let(state::levels).orEmpty()
    Panel {
        Label(stringResource(R.string.noise_control))
        Segmented(modes, mode, { stringResource(it.title) }, { actions.set(Command.ANC_MODE, it.value) })
        if (levels != null && choices.isNotEmpty()) {
            Label(stringResource(if (levels == Command.ANC_LEVEL) R.string.scene else R.string.transparency_level))
            Segmented(
                choices.map { it.code },
                choices.firstOrNull { it.active }?.code,
                { if (levels == Command.ANC_LEVEL) sceneName(it) else transparencyName(it) },
                { actions.set(levels, it) },
                primary = false,
            )
        }
    }
}

/** A switch as a tile: name, switch, and its state in words, or why it cannot be used now. */
@Composable
private fun SwitchTile(
    command: Command,
    title: String,
    state: EarbudState,
    model: Model?,
    actions: EarbudsActions,
    modifier: Modifier = Modifier,
    onTurnedOn: () -> Unit = {},
) {
    val c = Look.colors
    val shape = Look.shape.control
    val on = state.switch(command) == true
    val blocked = state.blockedByLdac(command, model)
    Column(
        modifier
            .fillMaxHeight()
            .surface(shape, c.raised, if (on && !blocked) c.accent else c.outline, raised = !blocked)
            .toggleable(value = on, enabled = !blocked, role = Role.Switch) {
                actions.set(command, if (it) 1 else 0)
                if (it) onTurnedOn()
            }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.weight(1f), color = if (blocked) c.secondaryText else c.text)
            SwitchMark(on, enabled = !blocked)
        }
        Text(
            when {
                blocked -> stringResource(R.string.needs_ldac_off)
                on -> stringResource(R.string.on)
                else -> stringResource(R.string.off)
            },
            style = Look.type.small,
            color = c.secondaryText,
        )
    }
}

/**
 * The floating bar of direction F: four tabs in a rounded panel lifted off the bottom edge, the
 * chosen one filled in the accent's highlight with its mark and name in the accent, the others in
 * a readable secondary tone on every look, OLED included, never colour alone.
 */
@Composable
internal fun FloatingTabBar(selected: Tab, modifier: Modifier = Modifier, profilesVisible: Boolean = true, devicesVisible: Boolean = false, onSelect: (Tab) -> Unit) {
    val c = Look.colors
    val preview = Look.newInterface
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = if (preview) 18.dp else 16.dp, vertical = if (preview) 18.dp else 12.dp)
            .surface(
                if (preview) RoundedCornerShape(26.dp) else Look.shape.panel,
                if (preview) c.panel.copy(alpha = 0.88f) else c.panel,
                c.outline,
            )
            .animateContentSize()
            .padding(if (preview) 10.dp else 6.dp),
        horizontalArrangement = Arrangement.spacedBy(if (preview) 6.dp else 4.dp),
    ) {
        for (tab in Tab.entries) {
            if (tab == Tab.PROFILES || tab == Tab.DEVICES) {
                val visible = if (tab == Tab.PROFILES) profilesVisible else devicesVisible
                var shown by remember { mutableStateOf(false) }
                LaunchedEffect(visible) { shown = visible }
                AnimatedVisibility(shown, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
                    TabItem(tab, tab == selected, Modifier.weight(1f)) { onSelect(tab) }
                }
            } else {
                TabItem(tab, tab == selected, Modifier.weight(1f)) { onSelect(tab) }
            }
        }
    }
}

/** The tablet side rail: the same four tabs, the same marks and names, down the side. */
@Composable
private fun TabRail(selected: Tab, devicesVisible: Boolean = false, onSelect: (Tab) -> Unit) {
    val c = Look.colors
    Column(
        Modifier
            .width(96.dp)
            .fillMaxHeight()
            .background(c.panel)
            .padding(horizontal = 10.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.app_name), style = Look.type.heading, color = c.accent)
        Spacer(Modifier.height(8.dp))
        for (tab in Tab.entries) {
            if (tab == Tab.PROFILES || tab == Tab.DEVICES) {
                val visible = tab == Tab.PROFILES || devicesVisible
                var shown by remember { mutableStateOf(false) }
                LaunchedEffect(visible) { shown = visible }
                AnimatedVisibility(shown, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    TabItem(tab, tab == selected, Modifier.fillMaxWidth()) { onSelect(tab) }
                }
            } else {
                TabItem(tab, tab == selected, Modifier.fillMaxWidth()) { onSelect(tab) }
            }
        }
    }
}

@Composable
private fun TabItem(tab: Tab, on: Boolean, modifier: Modifier = Modifier, onSelect: () -> Unit) {
    val c = Look.colors
    val preview = Look.newInterface
    Column(
        modifier
            .heightIn(min = 56.dp)
            .surface(
                if (preview) RoundedCornerShape(18.dp) else Look.shape.control,
                when {
                    on && preview -> c.accent
                    on -> c.highlight
                    else -> Color.Transparent
                },
                if (on && !preview) c.accent else null,
            )
            .selectable(selected = on, role = Role.Tab) { onSelect() }
            .padding(vertical = if (preview) 10.dp else 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (preview) 5.dp else 4.dp),
    ) {
        TabMark(tab, when {
            on && preview -> c.onAccent
            on -> c.accent
            else -> c.secondaryText
        })
        // Five tabs in three languages: the long names shrink instead of wrapping or cutting.
        val label = stringResource(tab.title)
        val labelSize = when {
            label.length >= 13 -> 8.sp
            label.length >= 11 -> 9.sp
            label.length >= 9 -> 10.sp
            else -> 12.sp
        }
        Text(
            label,
            style = Look.type.small.copy(fontSize = labelSize, lineHeight = labelSize * 1.2f),
            color = when {
                on && preview -> c.onAccent
                on -> c.text
                else -> c.secondaryText
            },
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/** A tab's mark, drawn: earbuds, profiles, automation, settings. */
@Composable
private fun TabMark(tab: Tab, color: Color) {
    Canvas(Modifier.size(24.dp)) {
        val w = 1.8.dp.toPx()
        val stroke = Stroke(width = w, cap = StrokeCap.Round)
        when (tab) {
            Tab.EARBUDS -> {
                drawCircle(color, size.width * 0.16f, androidx.compose.ui.geometry.Offset(size.width * 0.32f, size.height * 0.38f), style = stroke)
                drawCircle(color, size.width * 0.16f, androidx.compose.ui.geometry.Offset(size.width * 0.68f, size.height * 0.38f), style = stroke)
                drawLine(color, androidx.compose.ui.geometry.Offset(size.width * 0.32f, size.height * 0.54f), androidx.compose.ui.geometry.Offset(size.width * 0.32f, size.height * 0.82f), w, StrokeCap.Round)
                drawLine(color, androidx.compose.ui.geometry.Offset(size.width * 0.68f, size.height * 0.54f), androidx.compose.ui.geometry.Offset(size.width * 0.68f, size.height * 0.82f), w, StrokeCap.Round)
            }
            Tab.PROFILES -> {
                for ((i, y) in listOf(0.28f, 0.52f, 0.76f).withIndex()) {
                    drawLine(color, androidx.compose.ui.geometry.Offset(size.width * 0.14f, size.height * y), androidx.compose.ui.geometry.Offset(size.width * 0.86f, size.height * y), w, StrokeCap.Round)
                    drawCircle(color, w * 1.6f, androidx.compose.ui.geometry.Offset(size.width * (0.32f + i * 0.18f), size.height * y))
                }
            }
            Tab.DEVICES -> {
                // Monitor and phone, as approved: the multipoint pair.
                drawRect(color, androidx.compose.ui.geometry.Offset(size.width * 0.08f, size.height * 0.18f),
                    androidx.compose.ui.geometry.Size(size.width * 0.52f, size.height * 0.40f), style = stroke)
                drawLine(color, androidx.compose.ui.geometry.Offset(size.width * 0.34f, size.height * 0.58f),
                    androidx.compose.ui.geometry.Offset(size.width * 0.34f, size.height * 0.72f), w, StrokeCap.Round)
                drawLine(color, androidx.compose.ui.geometry.Offset(size.width * 0.20f, size.height * 0.72f),
                    androidx.compose.ui.geometry.Offset(size.width * 0.48f, size.height * 0.72f), w, StrokeCap.Round)
                drawRect(color, androidx.compose.ui.geometry.Offset(size.width * 0.66f, size.height * 0.34f),
                    androidx.compose.ui.geometry.Size(size.width * 0.24f, size.height * 0.48f), style = stroke)
            }
            Tab.AUTOMATION -> {
                drawCircle(color, size.width * 0.34f, center, style = stroke)
                drawLine(color, center, androidx.compose.ui.geometry.Offset(center.x, size.height * 0.28f), w, StrokeCap.Round)
                drawLine(color, center, androidx.compose.ui.geometry.Offset(size.width * 0.66f, center.y), w, StrokeCap.Round)
            }
            Tab.SETTINGS -> {
                drawCircle(color, size.width * 0.14f, center, style = stroke)
                for (a in 0 until 6) {
                    val angle = a * Math.PI / 3
                    val from = androidx.compose.ui.geometry.Offset(
                        center.x + (kotlin.math.cos(angle) * size.width * 0.24f).toFloat(),
                        center.y + (kotlin.math.sin(angle) * size.height * 0.24f).toFloat(),
                    )
                    val to = androidx.compose.ui.geometry.Offset(
                        center.x + (kotlin.math.cos(angle) * size.width * 0.40f).toFloat(),
                        center.y + (kotlin.math.sin(angle) * size.height * 0.40f).toFloat(),
                    )
                    drawLine(color, from, to, w, StrokeCap.Round)
                }
            }
        }
    }
}
