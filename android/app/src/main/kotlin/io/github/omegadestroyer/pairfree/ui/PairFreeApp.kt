package io.github.omegadestroyer.pairfree.ui

import io.github.omegadestroyer.pairfree.Hub
import androidx.activity.compose.BackHandler
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.omegadestroyer.pairfree.AppViewModel
import io.github.omegadestroyer.pairfree.R
import io.github.omegadestroyer.pairfree.brands.Brands
import io.github.omegadestroyer.pairfree.bluetooth.LinkStatus
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.bluetooth.SoundLink
import io.github.omegadestroyer.pairfree.bluetooth.SoundOnly
import io.github.omegadestroyer.pairfree.bluetooth.SpeakerDevice
import io.github.omegadestroyer.pairfree.protocol.speakers.SpeakerKind
import io.github.omegadestroyer.pairfree.capture.Capture
import io.github.omegadestroyer.pairfree.status.StatusChoice
import io.github.omegadestroyer.pairfree.ui.theme.Look
import androidx.compose.animation.core.animateFloat

@Composable
internal fun PairFreeApp(vm: AppViewModel = viewModel(), requestedTab: Tab? = null, onRequestedTabDone: () -> Unit = {}) {
    LifecycleStartEffect(vm) {
        vm.onStart()
        onStopOrDispose { vm.onStop() }
    }
    val hasPermission by vm.hasPermission.collectAsStateWithLifecycle()
    val status by vm.connection.status.collectAsStateWithLifecycle()
    val capture by vm.capture.collectAsStateWithLifecycle()
    val localSleep = rememberLocalSleepSelection()
    var automationFor by remember { mutableStateOf<String?>(null) }
    var automationOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    // A recognised speaker or soundbar open on its own screen, by address.
    var speakerOpen by rememberSaveable { mutableStateOf<String?>(null) }
    // A shortcut asked for a tab: automation and settings open even with nothing connected;
    // earbuds and profiles land on the connected screen's tab, or on the list to connect from.
    LaunchedEffect(requestedTab) {
        when (requestedTab) {
            Tab.AUTOMATION -> { automationOpen = true; onRequestedTabDone() }
            Tab.SETTINGS -> if (status !is LinkStatus.Connected && status !is LinkStatus.Reconnecting && status !is LinkStatus.Connecting) {
                settingsOpen = true; onRequestedTabDone()
            }
            else -> Unit
        }
    }
    BackHandler(enabled = settingsOpen) { settingsOpen = false }
    // Back from a speaker returns to the list before it can close the app.
    BackHandler(enabled = speakerOpen != null && !settingsOpen && !automationOpen) { speakerOpen = null }
    // Back closes automation and returns to the screen under it before it can close the app.
    BackHandler(enabled = automationOpen) { automationOpen = false }
    val pairedForAutomation by vm.paired.collectAsStateWithLifecycle()
    val handoffNotice by vm.handoffNotice.collectAsStateWithLifecycle()
    val speakers by vm.speakers.collectAsStateWithLifecycle()
    Box(
        Modifier
            .fillMaxSize()
            .background(Look.colors.background)
            .safeDrawingPadding(),
    ) {
        val preview = Look.newInterface
        val current = status
        // One call site for both, so the open tab survives a reconnect.
        // A drop gets a short grace on the connected screen; past it the list returns
        // while the last retries finish behind it, so earbuds that left Bluetooth do
        // not hold a reconnecting screen, and a legit restart still lands back here.
        var reconnectGraceOver by remember { mutableStateOf(false) }
        LaunchedEffect(current is LinkStatus.Reconnecting) {
            reconnectGraceOver = false
            if (current is LinkStatus.Reconnecting) {
                delay(6_000)
                reconnectGraceOver = true
            }
        }
        val shown = (current as? LinkStatus.Connected)?.device
            ?: (current as? LinkStatus.Reconnecting)?.device?.takeIf { !reconnectGraceOver }
            ?: (current as? LinkStatus.Connecting)?.device
        // Without earbuds connected the floating bar stays on every tab, Settings and
        // Automation included, so navigation is the bar alone and never a top button.
        fun disconnectedBar(selected: Tab): @Composable () -> Unit = {
            FloatingTabBar(selected, Modifier.align(Alignment.BottomCenter), profilesVisible = false) { tab ->
                when (tab) {
                    Tab.EARBUDS -> { settingsOpen = false; automationOpen = false; speakerOpen = null }
                    Tab.AUTOMATION -> { settingsOpen = false; automationFor = null; automationOpen = true }
                    Tab.SETTINGS -> { automationOpen = false; settingsOpen = true }
                    else -> Unit
                }
            }
        }
        when {
            settingsOpen && shown == null -> Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().padding(bottom = if (preview) 96.dp else 88.dp)) {
                    SettingsScreen(vm) { settingsOpen = false; automationFor = null; automationOpen = true }
                }
                disconnectedBar(Tab.SETTINGS)()
            }
            automationOpen && shown == null -> Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().padding(bottom = if (preview) 96.dp else 88.dp)) {
                    AutomationScreen(pairedForAutomation, automationFor) { automationOpen = false }
                }
                disconnectedBar(Tab.AUTOMATION)()
            }
            capture != Capture.Closed -> {
                // Read here, not above: battery updates must not recompose the rest of the app.
                val earbuds by vm.connection.state.collectAsStateWithLifecycle()
                CaptureScreen(capture, vm, earbuds.firmware?.code.takeIf { status is LinkStatus.Connected })
            }
            !hasPermission -> PermissionScreen(vm::onPermissionResult)
            shown != null -> ConnectedScreen(
                vm, shown, live = current is LinkStatus.Connected, localSleep = localSleep,
                onAutomation = { automationFor = shown.address; automationOpen = true },
                requestedTab = requestedTab, onRequestedTabDone = onRequestedTabDone,
            )
            speakerOpen != null && speakers.any { it.address == speakerOpen } -> Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().padding(bottom = if (preview) 96.dp else 88.dp)) {
                    SpeakerScreen(vm, speakers.first { it.address == speakerOpen }) { speakerOpen = null }
                }
                disconnectedBar(Tab.EARBUDS)()
            }
            else -> Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().padding(bottom = if (preview) 96.dp else 88.dp)) {
                    NotConnectedScreen(
                        vm, current,
                        onAutomation = { automationFor = null; automationOpen = true },
                        onSettings = { settingsOpen = true },
                        onSpeaker = { speakerOpen = it },
                    )
                }
                disconnectedBar(Tab.EARBUDS)()
            }
        }
        // Once per opening, over whichever screen: the paired computer holds
        // the QCY control channel and the choice is to ask.
        HandoffPopup(vm)
        handoffNotice?.let { notice ->
            val body = stringResource(
                when (notice) {
                    AppViewModel.HandoffNotice.RELEASE_FAILED -> R.string.handoff_release_failed
                    AppViewModel.HandoffNotice.TOKEN_REJECTED -> R.string.handoff_token_rejected
                    AppViewModel.HandoffNotice.NOT_PAIRED -> R.string.handoff_not_paired
                },
            )
            if (vm.handoffRetryDevice != null && notice != AppViewModel.HandoffNotice.NOT_PAIRED) {
                ConfirmDialog(
                    title = stringResource(R.string.handoff_title),
                    body = body,
                    confirm = stringResource(R.string.handoff_retry),
                    onConfirm = vm::retryHandoff,
                    onDismiss = vm::clearHandoffNotice,
                )
            } else {
                NoticeDialog(stringResource(R.string.handoff_title), body) { vm.clearHandoffNotice() }
            }
        }
    }
}

@Composable
private fun PermissionScreen(onResult: (Boolean) -> Unit) {
    var denied by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        onResult(granted)
    }
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        SoninHeader()
        Text(stringResource(R.string.permission_title), style = Look.type.title)
        Text(stringResource(R.string.permission_body), color = Look.colors.secondaryText)
        AppButton(
            stringResource(R.string.permission_allow),
            { launcher.launch(Manifest.permission.BLUETOOTH_CONNECT) },
            Modifier.fillMaxWidth(),
            primary = true,
        )
        if (denied) {
            Text(stringResource(R.string.permission_denied), color = Look.colors.secondaryText)
            AppButton(
                stringResource(R.string.permission_settings),
                {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                },
                Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun NotConnectedScreen(
    vm: AppViewModel,
    status: LinkStatus,
    onAutomation: () -> Unit = {},
    onSettings: () -> Unit = {},
    onSpeaker: (String) -> Unit = {},
) {
    val paired by vm.paired.collectAsStateWithLifecycle()
    val speakers by vm.speakers.collectAsStateWithLifecycle()
    val speakerSound by vm.speakerSound.collectAsStateWithLifecycle()
    val soundOnly by vm.soundOnly.collectAsStateWithLifecycle()
    val bluetoothOn by vm.bluetoothOn.collectAsStateWithLifecycle()
    // The sound profiles answer a moment after the screen opens, and earbuds can
    // connect for sound while the list is on view: re-read while it is, foreground
    // only, without opening any control channel.
    LaunchedEffect(Unit) {
        while (true) {
            vm.refreshSoundOnly()
            delay(SOUND_ONLY_REFRESH_MS)
        }
    }
    val context = LocalContext.current
    // JBL's LE models may need a scan to be found (docs/jbl/PROTOCOL.md section 3), and QCY's always do
    // (docs/qcy/PROTOCOL.md section 2). The permission is asked for only here, when the user opens one, and
    // connecting goes ahead whatever the answer.
    var opening by remember { mutableStateOf<Paired?>(null) }
    var confirmForget by remember { mutableStateOf<Paired?>(null) }
    val scan = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        opening?.let(vm::connect)
        opening = null
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (Look.newInterface) {
            SoninHeader(subtitle = stringResource(R.string.header_no_earbuds))
            Panel {
                // The preview's searching card: 70 over 24 around the ring,
                // the title 26 under it and the hint 10 under that.
                Column(
                    Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 50.dp, bottom = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SearchingRing()
                    Spacer(Modifier.height(26.dp))
                    Text(stringResource(R.string.searching_title), style = Look.type.heading.copy(fontSize = 18.sp, lineHeight = 22.sp), textAlign = TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.searching_hint),
                        style = Look.type.body.copy(fontSize = 13.5.sp, lineHeight = 21.sp),
                        color = Look.colors.secondaryText,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            SoninHeader()
            Image(
                deviceArtPainter(R.drawable.device_h3_case),
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 150.dp, height = 120.dp),
            )
            Text(stringResource(R.string.connect_title), style = Look.type.title)
            Text(stringResource(R.string.connect_hint), style = Look.type.small, color = Look.colors.secondaryText)
        }
        failure(status)?.let { message ->
            Panel {
                Text(message, color = Look.colors.destructive)
                // What PairFree tried, for any brand, so a failure can be looked into (issue #3).
                vm.connectionReport()?.let { report ->
                    var copied by remember(status) { mutableStateOf(false) }
                    val label = stringResource(R.string.copy_connection_report)
                    AppButton(
                        label,
                        {
                            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, report))
                            copied = true
                        },
                        Modifier.fillMaxWidth(),
                    )
                    if (copied) Text(stringResource(R.string.connection_report_copied), style = Look.type.small, color = Look.colors.secondaryText)
                }
            }
        }
        when {
            !bluetoothOn -> Text(stringResource(R.string.bluetooth_off))
            paired.isEmpty() && speakers.isEmpty() -> Text(stringResource(R.string.no_paired))
            paired.isEmpty() -> Unit
            else -> Panel {
                for (device in paired) {
                    PairedRow(
                        device,
                        connecting = (status as? LinkStatus.Connecting)?.device == device,
                        soundOnly = soundOnly[device.address],
                        onForget = { confirmForget = device },
                    ) {
                        val needsScan = Brands[device.brand].needsScan(device) &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED
                        if (needsScan) {
                            opening = device
                            scan.launch(Manifest.permission.BLUETOOTH_SCAN)
                        } else {
                            vm.connect(device)
                        }
                    }
                }
            }
        }
        confirmForget?.let { device ->
            ConfirmDialog(
                title = stringResource(R.string.forget_device_title, device.shownName),
                body = stringResource(R.string.forget_device_body),
                confirm = stringResource(R.string.forget_device_confirm),
                onConfirm = { vm.forgetDevice(device) },
                onDismiss = { confirmForget = null },
                destructive = true,
            )
        }
        // Recognised speakers and soundbars: basic support and the phone equalizer, no control
        // channel to open, so the row opens their screen instead of connecting.
        if (bluetoothOn && speakers.isNotEmpty()) Panel {
            for (speaker in speakers) {
                SpeakerRow(speaker, speakerSound[speaker.address]) { onSpeaker(speaker.address) }
            }
        }
        if (bluetoothOn) MissingDevice(vm)
        if (Look.newInterface) {
            Panel {
                Row(
                    Modifier.fillMaxWidth()
                        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onSettings)
                        .padding(vertical = 15.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    PreviewRowIcon(PreviewRowIconKind.SETTINGS)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.tab_settings), style = Look.type.heading)
                        Text(stringResource(R.string.settings_card_hint), style = Look.type.small, color = Look.colors.secondaryText)
                    }
                    Chevron()
                }
            }
        }
        LanguageButton(Modifier.fillMaxWidth())
        LookButton(Modifier.fillMaxWidth())
        Text(
            stringResource(R.string.privacy_line),
            Modifier.fillMaxWidth(),
            style = Look.type.small,
            color = Look.colors.label,
            textAlign = TextAlign.Center,
        )
    }
}

/** For a paired device that is not in the list: the user picks it, and what Android says about it goes on the clipboard (issues #95 and #103). */
@Composable
private fun MissingDevice(vm: AppViewModel) {
    val context = LocalContext.current
    var offered by remember { mutableStateOf<List<Hub.Unlisted>?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    val label = stringResource(R.string.missing_device)
    val copied = stringResource(R.string.missing_device_copied)
    val none = stringResource(R.string.missing_device_none)
    AppButton(
        label,
        {
            val devices = vm.unlistedDevices()
            result = if (devices.isEmpty()) none else null
            offered = devices.takeIf { it.isNotEmpty() }
        },
        Modifier.fillMaxWidth(),
    )
    result?.let { Text(it, style = Look.type.small, color = Look.colors.secondaryText) }
    // A pair whose name tells nothing is placed by the adverts its brand's own app reads (docs/DESIGN.md, Finding the earbuds). The permission is asked for
    // here, when the user chooses to scan, and nowhere else.
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var scanResult by remember { mutableStateOf<String?>(null) }
    val nothingFound = stringResource(R.string.scan_renamed_none)
    val failed = stringResource(R.string.scan_renamed_failed)
    val denied = stringResource(R.string.scan_renamed_denied)
    val found = stringResource(R.string.scan_renamed_found)
    fun run() {
        scanning = true
        scanResult = null
        scope.launch {
            val placed = vm.scanForRenamed()
            scanResult = when {
                placed == null -> failed
                placed == 0 -> nothingFound
                else -> found
            }
            scanning = false
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) run() else scanResult = denied
    }
    Text(stringResource(R.string.scan_renamed_hint), style = Look.type.small, color = Look.colors.secondaryText)
    AppButton(
        stringResource(if (scanning) R.string.scan_renamed_scanning else R.string.scan_renamed),
        {
            if (!scanning) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED) run()
                else permission.launch(Manifest.permission.BLUETOOTH_SCAN)
            }
        },
        Modifier.fillMaxWidth(),
    )
    scanResult?.let { Text(it, style = Look.type.small, color = Look.colors.secondaryText) }
    offered?.let { devices ->
        PickerDialog(
            title = stringResource(R.string.missing_device_pick),
            options = devices,
            selected = null,
            label = { it.shownName },
            onPick = {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, vm.unlistedReport(it)))
                result = copied
            },
            onDismiss = { offered = null },
        )
    }
}

@Composable
private fun PairedRow(device: Paired, connecting: Boolean, soundOnly: SoundOnly? = null, onForget: () -> Unit, onConnect: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(device.shownName, style = Look.type.heading)
            if (soundOnly != null && !connecting) {
                // Connected for sound, control free or with the other device: say so,
                // with the last battery this phone received, instead of a plain row.
                Text(stringResource(R.string.qcy_sound_only), style = Look.type.small, color = Look.colors.secondaryText)
                soundOnly.battery?.let { battery ->
                    val parts = listOfNotNull(
                        battery.left?.let { stringResource(R.string.status_battery_left, "$it%") },
                        battery.case?.let { stringResource(R.string.status_battery_case, "$it%") },
                        battery.right?.let { stringResource(R.string.status_battery_right, "$it%") },
                    )
                    if (parts.isNotEmpty()) {
                        Text(
                            stringResource(R.string.qcy_sound_only_battery, parts.joinToString("  ")),
                            style = Look.type.small,
                            color = Look.colors.secondaryText,
                        )
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (connecting) {
                Label(stringResource(R.string.connecting))
            } else {
                AppButton(
                    stringResource(if (soundOnly != null) R.string.qcy_resume_control else R.string.connect),
                    onConnect,
                )
            }
            AppButton(stringResource(R.string.forget_device), onForget, destructive = true)
        }
    }
}

/** A recognised speaker in the list: its drawing, its model and route, opening its screen. */
@Composable
private fun SpeakerRow(speaker: SpeakerDevice, sound: SoundLink?, onOpen: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        DeviceFormatDrawing(speakerFormat(speaker.model.kind), Modifier.size(width = 72.dp, height = 48.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(speaker.shownName, style = Look.type.heading)
            Text(
                listOf(
                    speaker.model.name,
                    stringResource(
                        when (speaker.model.kind) {
                            SpeakerKind.SOUNDBAR -> R.string.speaker_soundbar
                            SpeakerKind.PORTABLE -> R.string.speaker_portable
                        },
                    ),
                ).distinct().joinToString("  ·  "),
                style = Look.type.small,
                color = Look.colors.secondaryText,
            )
            Text(
                stringResource(
                    when (sound) {
                        SoundLink.ACTIVE -> R.string.speaker_route_active
                        SoundLink.CONNECTED -> R.string.speaker_route_connected
                        SoundLink.NOT_CONNECTED -> R.string.speaker_route_not_connected
                        SoundLink.UNKNOWN, null -> R.string.speaker_route_unknown
                    },
                ),
                style = Look.type.small,
                color = if (sound == SoundLink.ACTIVE) Look.colors.accent else Look.colors.secondaryText,
            )
        }
        AppButton(stringResource(R.string.speaker_open), onOpen)
    }
}

/** How often the list re-reads the sound connection while it is on view. */
private const val SOUND_ONLY_REFRESH_MS = 3_000L

@Composable
private fun failure(status: LinkStatus): String? {
    if (status !is LinkStatus.Failed) return null
    val name = status.device.shownName
    return when (status.reason) {
        LinkStatus.Reason.COULD_NOT_OPEN -> {
            // The brand's own app holds the channel while it is open; AirPods have none on Android to close (issue #3).
            val officialApp = Brands[status.device.soldAs ?: status.device.brand].officialApp
            if (Brands[status.device.brand].officialApp.isEmpty()) stringResource(R.string.failed_could_not_open_airpods, name)
            else stringResource(R.string.failed_could_not_open, name, officialApp)
        }
        LinkStatus.Reason.LOST -> stringResource(R.string.failed_lost, name)
        LinkStatus.Reason.BLUETOOTH_OFF -> stringResource(R.string.failed_bluetooth_off)
        LinkStatus.Reason.NO_PERMISSION -> stringResource(R.string.failed_no_permission)
        LinkStatus.Reason.NO_SCAN_PERMISSION -> stringResource(R.string.failed_no_scan_permission, name)
        LinkStatus.Reason.NEEDS_NEWER_ANDROID -> stringResource(R.string.failed_needs_newer_android, name)
        LinkStatus.Reason.HIDDEN_BY_ANDROID -> stringResource(R.string.failed_hidden_by_android, name)
        LinkStatus.Reason.NOT_FOUND -> stringResource(R.string.failed_not_found, name)
    }
}

@Composable
private fun NotificationSettingsSection(vm: AppViewModel) {
    val paired by vm.paired.collectAsStateWithLifecycle()
    // The battery notification choice for each paired pair, reachable without connecting:
    // it used to live only on the connected Device tab, so a pair that would not connect
    // could not have its notification turned off (MeloBuds A30, 2026-12-15).
    if (paired.isNotEmpty()) {
        var settingsOpen by remember { mutableStateOf(false) }
        var settingsTick by remember { mutableStateOf(0) }
        // One pair open at a time: every pair's section stacked at once buried the
        // rest of this screen under the first pair's panel (2026-12-16).
        var openAddress by remember { mutableStateOf<String?>(null) }
        // Back folds the open pair first, then the notification settings, before closing.
        BackHandler(enabled = settingsOpen) { if (openAddress != null) openAddress = null else settingsOpen = false }
        AppButton(
            stringResource(R.string.notification_settings),
            { settingsOpen = !settingsOpen },
            Modifier.fillMaxWidth(),
        )
        if (settingsOpen) {
            for (device in paired) {
                val open = openAddress == device.address
                AppButton(
                    device.shownName + if (open) " ▾" else " ▸",
                    { openAddress = if (open) null else device.address },
                    Modifier.fillMaxWidth(),
                )
                // Reading the tick makes the section redraw with the choice just made.
                if (open && settingsTick >= 0) StatusSection(
                    vm.statusUiFor(device),
                    object : EarbudsActions by vm {
                        override fun chooseStatus(choice: StatusChoice) {
                            vm.chooseStatusFor(device, choice)
                            settingsTick++
                        }
                        override fun chooseStatusButton(n: Int, action: String) {
                            vm.chooseStatusButtonFor(device, n, action)
                            settingsTick++
                        }
                        override fun statusChanged() {
                            vm.statusChangedFor(device)
                            settingsTick++
                        }
                    },
                )
            }
        }
    }
}

/** Settings with nothing connected: language, look, update, Ko-fi and the privacy line. */
@Composable
private fun SettingsScreen(vm: AppViewModel, onAutomation: () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SoninHeader()
        Text(stringResource(R.string.tab_settings), style = Look.type.title)
        // Disconnected, the preview's bar is Fones and Ajustes alone, so
        // automation is reached from here.
        if (Look.newInterface) {
            AppButton(stringResource(R.string.tab_automation), onAutomation, Modifier.fillMaxWidth())
        }
        InterfaceChoiceSection(Modifier.fillMaxWidth())
        HandoffSection(vm)
        NotificationSettingsSection(vm)
        LanguageButton(Modifier.fillMaxWidth())
        LookButton(Modifier.fillMaxWidth())
        val context = LocalContext.current
        AppButton(
            stringResource(R.string.bluetooth_settings),
            { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
            Modifier.fillMaxWidth(),
        )
        UpdateButton(Modifier.fillMaxWidth())
        KofiPanel()
        Text(
            stringResource(R.string.privacy_line),
            Modifier.fillMaxWidth(),
            style = Look.type.small,
            color = Look.colors.label,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * The preview's searching ring: a hairline circle with the earbuds drawing
 * inside and two orange pulses expanding out of it, 2.2s each, half a cycle
 * apart. Still when the phone's animator scale is off.
 */
@Composable
private fun SearchingRing() {
    val c = Look.colors
    val context = LocalContext.current
    val reduceMotion = remember {
        android.provider.Settings.Global.getFloat(
            context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
        ) == 0f
    }
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "searching")
    val pulse = if (reduceMotion) {
        remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    } else {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = androidx.compose.animation.core.tween(2_200, easing = androidx.compose.animation.core.LinearEasing),
                repeatMode = androidx.compose.animation.core.RepeatMode.Restart,
            ),
            label = "pulse",
        )
    }
    Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            drawCircle(c.hairline, r - 1f, center, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()))
            for (offset in listOf(0f, 0.5f)) {
                val t = (pulse.value + offset) % 1f
                val scale = 0.62f + t * 0.63f
                drawCircle(
                    c.accent.copy(alpha = (1f - t) * 0.5f),
                    r * scale,
                    center,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
                )
            }
        }
        DeviceFormatDrawing(DeviceFormat.STEM_BUDS, Modifier.size(width = 96.dp, height = 72.dp))
    }
}
