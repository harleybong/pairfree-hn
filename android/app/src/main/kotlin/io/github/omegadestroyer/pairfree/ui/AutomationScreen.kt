package io.github.omegadestroyer.pairfree.ui

import android.Manifest
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.omegadestroyer.pairfree.R
import io.github.omegadestroyer.pairfree.automation.Automation
import io.github.omegadestroyer.pairfree.automation.AutomationRule
import io.github.omegadestroyer.pairfree.automation.DAYS_MASK_ALL
import io.github.omegadestroyer.pairfree.automation.DAYS_MASK_WEEKDAYS
import io.github.omegadestroyer.pairfree.automation.DAYS_MASK_WEEKENDS
import io.github.omegadestroyer.pairfree.automation.AutomationTrigger
import io.github.omegadestroyer.pairfree.automation.PlaceMoment
import io.github.omegadestroyer.pairfree.automation.launchableApps
import io.github.omegadestroyer.pairfree.bluetooth.GameExitChoice
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import io.github.omegadestroyer.pairfree.ui.theme.Look
import java.text.DateFormat
import java.util.Date

/**
 * Automation by time, place and opening a game (the approved preview, section 5). Time
 * and place are Android's; the game rule also exists on Windows. No permission is asked
 * for on opening: each is explained inside Sonin first, and asked only when a rule that
 * needs it is saved.
 */
@Composable
internal fun AutomationScreen(paired: List<Paired>, startAddress: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf<AutomationRule?>(null) }
    // The rule being created is made once, when the button is tapped, and kept in state.
    // Making it during composition gave it a fresh id on every recomposition of this
    // screen, and the editor, keyed by that id, reset its draft (the typed name first)
    // each time the parent recomposed.
    var creating by remember { mutableStateOf<AutomationRule?>(null) }
    // Back leaves the rule editor first, then the automation screen itself.
    BackHandler(enabled = creating != null || editing != null) { creating = null; editing = null }
    val rules = remember(tick) { Automation.store(context).rules() }
    LifecycleStartEffect(Unit) {
        Automation.rescheduleAll(context)
        onStopOrDispose { }
    }
    // On a tablet the column keeps a readable measure instead of stretching edge to
    // edge; the floating bar and side rail around it are the shell's.
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val side = if (maxWidth >= 600.dp) ((maxWidth - 760.dp) / 2).coerceAtLeast(16.dp) else 16.dp
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = side, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SoninHeader()
        Text(stringResource(R.string.automation_title), style = Look.type.title)
        Text(stringResource(R.string.automation_note), color = Look.colors.secondaryText)
        if (batteryRestricted(context)) {
            Panel {
                Text(stringResource(R.string.automation_battery_title), style = Look.type.heading)
                Text(stringResource(R.string.automation_battery_body), style = Look.type.small, color = Look.colors.secondaryText)
                AppButton(
                    stringResource(R.string.automation_open_android_settings),
                    { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) },
                    Modifier.fillMaxWidth(),
                )
            }
        }
        val editorRule = editing ?: creating
        if (editorRule != null) {
            RuleEditor(
                paired = paired,
                initial = editorRule,
                onCancel = { creating = null; editing = null },
                onSaved = { creating = null; editing = null; tick++ },
                onDeleted = { creating = null; editing = null; tick++ },
            )
        } else {
            if (rules.isEmpty()) {
                Panel {
                    Text(stringResource(R.string.automation_empty_title), style = Look.type.heading)
                    Text(stringResource(R.string.automation_empty_body), color = Look.colors.secondaryText)
                }
            }
            for (rule in rules) {
                RuleRow(
                    rule = rule,
                    onToggle = { on ->
                        Automation.store(context).save(rule.copy(enabled = on))
                        Automation.rescheduleAll(context)
                        tick++
                    },
                    onEdit = { editing = rule },
                )
            }
            // One create button per trigger, so time, place and game are
            // all visible without opening the editor first.
            Label(stringResource(R.string.automation_create))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (trigger in AutomationTrigger.entries) {
                    Chip(
                        stringResource(
                            when (trigger) {
                                AutomationTrigger.SCHEDULE -> R.string.automation_trigger_time
                                AutomationTrigger.PLACE -> R.string.automation_trigger_place
                                AutomationTrigger.GAME -> R.string.automation_trigger_game
                            },
                        ),
                        selected = false,
                    ) { if (paired.isNotEmpty()) creating = newRule(paired, startAddress, trigger) }
                }
            }
            AppButton(
                stringResource(if (rules.isEmpty()) R.string.automation_create else R.string.automation_new),
                { creating = newRule(paired, startAddress) },
                Modifier.fillMaxWidth(),
                primary = true,
                enabled = paired.isNotEmpty(),
            )
            AppButton(stringResource(R.string.close), onClose, Modifier.fillMaxWidth())
        }
    }
    }
}

private fun newRule(paired: List<Paired>, startAddress: String?, trigger: AutomationTrigger = AutomationTrigger.SCHEDULE): AutomationRule {
    val device = paired.firstOrNull { it.address == startAddress } ?: paired.firstOrNull()
    return AutomationRule(
        id = System.currentTimeMillis(),
        name = "",
        address = device?.address.orEmpty(),
        deviceName = device?.shownName.orEmpty(),
        trigger = trigger,
        profile = if (trigger == AutomationTrigger.GAME) UseProfile.GAME else UseProfile.STREET,
    )
}

private fun batteryRestricted(context: Context): Boolean {
    val power = context.getSystemService(PowerManager::class.java) ?: return false
    return !power.isIgnoringBatteryOptimizations(context.packageName)
}

@Composable
private fun RuleRow(rule: AutomationRule, onToggle: (Boolean) -> Unit, onEdit: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    Panel {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(rule.name.trim().ifBlank { rule.deviceName }, style = Look.type.heading)
            SwitchMark(rule.enabled)
        }
        Text(ruleLine(rule), color = Look.colors.secondaryText)
        rule.lastRunMs?.let { last ->
            val whenText = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(last))
            Text(stringResource(R.string.automation_last_run, whenText), style = Look.type.small, color = Look.colors.secondaryText)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Text(stringResource(R.string.automation_no_notifications), style = Look.type.small, color = Look.colors.secondaryText)
        }
        if (rule.trigger == AutomationTrigger.SCHEDULE && rule.approximate) {
            Text(stringResource(R.string.automation_approximate), style = Look.type.small, color = Look.colors.secondaryText)
        }
        if (rule.trigger == AutomationTrigger.GAME && rule.enabled && !Automation.hasUsageAccess(context)) {
            Text(stringResource(R.string.automation_usage_needed), style = Look.type.small, color = Look.colors.destructive)
            AppButton(
                stringResource(R.string.automation_review_permission),
                { openUsageAccess(context) },
                Modifier.fillMaxWidth(),
            )
        }
        if (rule.trigger == AutomationTrigger.PLACE && rule.enabled && !Automation.hasBackgroundLocation(context)) {
            Text(resources.getString(R.string.automation_location_needed), style = Look.type.small, color = Look.colors.destructive)
            AppButton(
                stringResource(R.string.automation_review_permission),
                { openAppSettings(context) },
                Modifier.fillMaxWidth(),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppButton(stringResource(R.string.automation_edit), onEdit, Modifier.weight(1f))
            AppButton(
                stringResource(R.string.automation_rule_on),
                { onToggle(!rule.enabled) },
                Modifier.weight(1f),
                primary = rule.enabled,
            )
        }
    }
}

@Composable
private fun ruleLine(rule: AutomationRule): String {
    val profile = stringResource(
        when (rule.profile) {
            UseProfile.GAME -> R.string.profile_game
            UseProfile.MUSIC -> R.string.profile_music
            UseProfile.STREET -> R.string.profile_street
        },
    )
    return when (rule.trigger) {
        AutomationTrigger.SCHEDULE -> {
            val days = daysLabel(rule.daysMask)
            val time = "%02d:%02d".format(rule.hour, rule.minute)
            stringResource(R.string.automation_days_line, days, time, profile)
        }
        AutomationTrigger.PLACE -> stringResource(
            if (rule.moment == PlaceMoment.ARRIVE) R.string.automation_place_line_arrive else R.string.automation_place_line_leave,
            rule.placeName.ifBlank { rule.deviceName }, profile,
        )
        AutomationTrigger.GAME -> stringResource(
            R.string.automation_game_line,
            stringResource(R.string.profile_game),
            exitLabel(rule.gameExit),
        )
    }
}

@Composable
private fun daysLabel(mask: Int): String = when (mask) {
    0, DAYS_MASK_ALL -> stringResource(R.string.automation_every_day)
    DAYS_MASK_WEEKDAYS -> stringResource(R.string.automation_weekdays)
    DAYS_MASK_WEEKENDS -> stringResource(R.string.automation_weekends)
    else -> listOf(
        R.string.automation_day_mon, R.string.automation_day_tue, R.string.automation_day_wed,
        R.string.automation_day_thu, R.string.automation_day_fri, R.string.automation_day_sat,
        R.string.automation_day_sun,
    ).filterIndexed { index, _ -> mask and (1 shl index) != 0 }
        .map { stringResource(it) }
        .joinToString(" ")
}

@Composable
private fun exitLabel(choice: GameExitChoice): String = stringResource(
    when (choice) {
        GameExitChoice.GAME -> R.string.profile_game
        GameExitChoice.MUSIC -> R.string.profile_music
        GameExitChoice.STREET -> R.string.profile_street
        GameExitChoice.PREVIOUS -> R.string.automation_exit_previous
        GameExitChoice.GAME_OFF -> R.string.automation_exit_game_off
    },
)

private enum class PermissionStep { NOTIFICATIONS, EXACT, LOCATION, BACKGROUND, USAGE }

@Composable
private fun RuleEditor(
    paired: List<Paired>,
    initial: AutomationRule,
    onCancel: () -> Unit,
    onSaved: () -> Unit,
    onDeleted: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var draft by remember(initial.id) { mutableStateOf(initial) }
    var pickingDevice by remember { mutableStateOf(false) }
    var permissionStep by remember { mutableStateOf<PermissionStep?>(null) }
    var locationNote by remember { mutableStateOf<String?>(null) }
    var locationForPlace by remember { mutableStateOf(false) }

    fun finishSave() {
        // The typed name, trimmed, or a sensible localized default for this trigger and
        // profile when the field was left blank, so the list and notifications name it.
        val profileName = resources.getString(
            when (draft.profile) {
                UseProfile.GAME -> R.string.profile_game
                UseProfile.MUSIC -> R.string.profile_music
                UseProfile.STREET -> R.string.profile_street
            },
        )
        val defaultName = resources.getString(
            when (draft.trigger) {
                AutomationTrigger.GAME -> R.string.automation_default_name_game
                AutomationTrigger.SCHEDULE -> R.string.automation_default_name_time
                AutomationTrigger.PLACE -> R.string.automation_default_name_place
            },
            profileName,
        )
        val toSave = draft.savedCopy(defaultName)
        draft = toSave
        Automation.store(context).save(toSave)
        Automation.rescheduleAll(context)
        onSaved()
    }

    // Permissions are explained first and asked in turn, only for what this rule needs.
    fun saveFlow(step: PermissionStep?) {
        when (step) {
            null -> saveFlow(PermissionStep.NOTIFICATIONS)
            PermissionStep.NOTIFICATIONS -> {
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    permissionStep = PermissionStep.NOTIFICATIONS
                } else {
                    saveFlow(PermissionStep.EXACT)
                }
            }
            PermissionStep.EXACT -> {
                if (draft.trigger == AutomationTrigger.SCHEDULE && !draft.approximate && !Automation.canExact(context)) {
                    permissionStep = PermissionStep.EXACT
                } else {
                    saveFlow(PermissionStep.LOCATION)
                }
            }
            PermissionStep.LOCATION -> {
                if (draft.trigger == AutomationTrigger.PLACE &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                ) {
                    permissionStep = PermissionStep.LOCATION
                } else {
                    saveFlow(PermissionStep.BACKGROUND)
                }
            }
            PermissionStep.BACKGROUND -> {
                if (draft.trigger == AutomationTrigger.PLACE && !Automation.hasBackgroundLocation(context)) {
                    permissionStep = PermissionStep.BACKGROUND
                } else {
                    saveFlow(PermissionStep.USAGE)
                }
            }
            PermissionStep.USAGE -> {
                if (draft.trigger == AutomationTrigger.GAME && !Automation.hasUsageAccess(context)) {
                    permissionStep = PermissionStep.USAGE
                } else {
                    finishSave()
                }
            }
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionStep = null
        saveFlow(PermissionStep.EXACT)
    }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionStep = null
        if (locationForPlace) {
            locationForPlace = false
            val here = currentLocation(context)
            if (here != null) {
                draft = draft.copy(latitude = here.first, longitude = here.second)
                locationNote = resources.getString(R.string.automation_location_set)
            } else {
                locationNote = resources.getString(R.string.automation_location_failed)
            }
        } else {
            saveFlow(PermissionStep.BACKGROUND)
        }
    }
    val backgroundLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionStep = null
        saveFlow(PermissionStep.USAGE)
    }
    var pickingGames by remember { mutableStateOf(false) }

    Panel {
        Text(
            stringResource(
                if (Automation.store(context).rule(initial.id) == null) R.string.automation_new
                else R.string.automation_edit,
            ),
            style = Look.type.heading,
        )
        Label(stringResource(R.string.automation_edit_name))
        NameField(draft.name, stringResource(R.string.automation_rule_name_hint)) { draft = draft.copy(name = it) }
        ValueRow(stringResource(R.string.automation_device), draft.deviceName, { pickingDevice = true })
        Segmented(
            options = AutomationTrigger.entries,
            selected = draft.trigger,
            label = {
                stringResource(
                    when (it) {
                        AutomationTrigger.SCHEDULE -> R.string.automation_trigger_time
                        AutomationTrigger.PLACE -> R.string.automation_trigger_place
                        AutomationTrigger.GAME -> R.string.automation_trigger_game
                    },
                )
            },
            // A game rule always enters the Game profile; the choice is what leaving does.
            onSelect = { draft = draft.copy(trigger = it, profile = if (it == AutomationTrigger.GAME) UseProfile.GAME else draft.profile) },
        )
        if (draft.trigger == AutomationTrigger.SCHEDULE) {
            ValueRow(
                stringResource(R.string.automation_hour),
                "%02d:%02d".format(draft.hour, draft.minute),
                {
                    TimePickerDialog(context, { _, hour, minute -> draft = draft.copy(hour = hour, minute = minute) }, draft.hour, draft.minute, true).show()
                },
            )
            Label(stringResource(R.string.automation_repeat))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val dayNames = listOf(
                    R.string.automation_day_mon, R.string.automation_day_tue, R.string.automation_day_wed,
                    R.string.automation_day_thu, R.string.automation_day_fri, R.string.automation_day_sat,
                    R.string.automation_day_sun,
                )
                dayNames.forEachIndexed { index, res ->
                    Chip(stringResource(res), draft.daysMask and (1 shl index) != 0) {
                        draft = draft.copy(daysMask = draft.daysMask xor (1 shl index))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(stringResource(R.string.automation_every_day), draft.daysMask == 0) { draft = draft.copy(daysMask = 0) }
                Chip(stringResource(R.string.automation_weekdays), draft.daysMask == DAYS_MASK_WEEKDAYS) { draft = draft.copy(daysMask = DAYS_MASK_WEEKDAYS) }
                Chip(stringResource(R.string.automation_weekends), draft.daysMask == DAYS_MASK_WEEKENDS) { draft = draft.copy(daysMask = DAYS_MASK_WEEKENDS) }
            }
            Text(stringResource(R.string.automation_exact_note), style = Look.type.small, color = Look.colors.secondaryText)
        } else if (draft.trigger == AutomationTrigger.GAME) {
            GameRuleFields(
                draft = draft,
                onDraft = { draft = it },
                onPickGames = { pickingGames = true },
            )
        } else {
            Label(stringResource(R.string.automation_place_name))
            NameField(draft.placeName, stringResource(R.string.automation_place_name_hint)) { draft = draft.copy(placeName = it) }
            AppButton(
                stringResource(R.string.automation_use_location),
                {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
                    ) {
                        locationForPlace = true
                        permissionStep = PermissionStep.LOCATION
                    }
                    val here = currentLocation(context)
                    if (here != null) {
                        draft = draft.copy(latitude = here.first, longitude = here.second)
                        locationNote = resources.getString(R.string.automation_location_set)
                    } else {
                        locationNote = resources.getString(R.string.automation_location_failed)
                    }
                },
                Modifier.fillMaxWidth(),
            )
            locationNote?.let { Text(it, style = Look.type.small, color = Look.colors.secondaryText) }
            Label(stringResource(R.string.automation_radius))
            Segmented(
                options = listOf(100, 200, 500),
                selected = draft.radiusMeters,
                label = { stringResource(R.string.automation_radius_value, it) },
                onSelect = { draft = draft.copy(radiusMeters = it) },
            )
            Segmented(
                options = PlaceMoment.entries,
                selected = draft.moment,
                label = { stringResource(if (it == PlaceMoment.ARRIVE) R.string.automation_arrive else R.string.automation_leave) },
                onSelect = { draft = draft.copy(moment = it) },
            )
            Text(stringResource(R.string.automation_place_privacy), style = Look.type.small, color = Look.colors.secondaryText)
            if (!draft.hasPlace) {
                Text(stringResource(R.string.automation_place_missing), style = Look.type.small, color = Look.colors.destructive)
            }
        }
        if (draft.trigger != AutomationTrigger.GAME) {
        Label(stringResource(R.string.automation_apply_profile))
        Segmented(
            options = UseProfile.entries,
            selected = draft.profile,
            label = {
                stringResource(
                    when (it) {
                        UseProfile.GAME -> R.string.profile_game
                        UseProfile.MUSIC -> R.string.profile_music
                        UseProfile.STREET -> R.string.profile_street
                    },
                )
            },
            onSelect = { draft = draft.copy(profile = it) },
        )
        }
        Text(stringResource(R.string.automation_restart_warning), style = Look.type.small, color = Look.colors.secondaryText)
        SwitchRow(stringResource(R.string.automation_rule_on), draft.enabled, { draft = draft.copy(enabled = it) })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppButton(stringResource(R.string.cancel), onCancel, Modifier.weight(1f))
            AppButton(
                stringResource(R.string.automation_save),
                { saveFlow(null) },
                Modifier.weight(1f),
                primary = true,
                enabled = draft.address.isNotEmpty() && when (draft.trigger) {
                    AutomationTrigger.SCHEDULE -> true
                    AutomationTrigger.PLACE -> draft.hasPlace
                    AutomationTrigger.GAME -> draft.hasGameApps
                },
            )
        }
        if (Automation.store(context).rule(initial.id) != null) {
            AppButton(
                stringResource(R.string.automation_delete),
                {
                    Automation.store(context).remove(initial.id)
                    Automation.rescheduleAll(context)
                    onDeleted()
                },
                Modifier.fillMaxWidth(),
                destructive = true,
            )
        }
    }

    if (pickingDevice) {
        PickerDialog(
            title = stringResource(R.string.automation_device),
            options = paired,
            selected = paired.firstOrNull { it.address == draft.address },
            label = { it.shownName },
            onPick = { draft = draft.copy(address = it.address, deviceName = it.shownName) },
            onDismiss = { pickingDevice = false },
        )
    }

    if (pickingGames) {
        GamePickerDialog(
            selected = draft.gamePackages,
            onToggle = { pkg ->
                draft = draft.copy(
                    gamePackages = if (pkg in draft.gamePackages) draft.gamePackages - pkg else draft.gamePackages + pkg,
                )
            },
            onDismiss = { pickingGames = false },
        )
    }

    when (permissionStep) {
        PermissionStep.NOTIFICATIONS -> AppDialog(stringResource(R.string.automation_notifications_title), { permissionStep = null; saveFlow(PermissionStep.EXACT) }) {
            Text(stringResource(R.string.automation_notifications_body), color = Look.colors.secondaryText)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppButton(stringResource(R.string.automation_not_now), { permissionStep = null; saveFlow(PermissionStep.EXACT) }, Modifier.weight(1f))
                AppButton(
                    stringResource(R.string.automation_continue),
                    { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                    Modifier.weight(1f),
                    primary = true,
                )
            }
        }
        PermissionStep.EXACT -> AppDialog(stringResource(R.string.automation_exact_title), { permissionStep = null; draft = draft.copy(approximate = true); saveFlow(PermissionStep.LOCATION) }) {
            Text(stringResource(R.string.automation_exact_body), color = Look.colors.secondaryText)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppButton(
                    stringResource(R.string.automation_use_approximate),
                    { permissionStep = null; draft = draft.copy(approximate = true); saveFlow(PermissionStep.LOCATION) },
                    Modifier.weight(1f),
                )
                AppButton(
                    stringResource(R.string.automation_continue),
                    {
                        permissionStep = null
                        draft = draft.copy(approximate = false)
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null)),
                        )
                        saveFlow(PermissionStep.LOCATION)
                    },
                    Modifier.weight(1f),
                    primary = true,
                )
            }
        }
        PermissionStep.LOCATION -> AppDialog(stringResource(R.string.automation_location_title), { permissionStep = null; if (locationForPlace) locationForPlace = false else finishSave() }) {
            Text(stringResource(R.string.automation_location_body), color = Look.colors.secondaryText)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppButton(stringResource(R.string.automation_not_now), { permissionStep = null; if (locationForPlace) locationForPlace = false else finishSave() }, Modifier.weight(1f))
                AppButton(
                    stringResource(R.string.automation_continue),
                    {
                        locationLauncher.launch(
                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                        )
                    },
                    Modifier.weight(1f),
                    primary = true,
                )
            }
        }
        PermissionStep.BACKGROUND -> AppDialog(stringResource(R.string.automation_location_title), { permissionStep = null; finishSave() }) {
            Text(stringResource(R.string.automation_location_body), color = Look.colors.secondaryText)
            Text(stringResource(R.string.automation_location_needed), style = Look.type.small, color = Look.colors.destructive)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppButton(stringResource(R.string.automation_not_now), { permissionStep = null; finishSave() }, Modifier.weight(1f))
                AppButton(
                    stringResource(R.string.automation_continue),
                    { backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) },
                    Modifier.weight(1f),
                    primary = true,
                )
            }
        }
        PermissionStep.USAGE -> AppDialog(stringResource(R.string.automation_usage_title), { permissionStep = null; finishSave() }) {
            Text(stringResource(R.string.automation_usage_body), color = Look.colors.secondaryText)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppButton(stringResource(R.string.automation_not_now), { permissionStep = null; finishSave() }, Modifier.weight(1f))
                AppButton(
                    stringResource(R.string.automation_continue),
                    {
                        permissionStep = null
                        openUsageAccess(context)
                        finishSave()
                    },
                    Modifier.weight(1f),
                    primary = true,
                )
            }
        }
        null -> Unit
    }
}

/** The game fields of the editor: chosen games, the category choice, the exit choice and the A30 warning. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GameRuleFields(draft: AutomationRule, onDraft: (AutomationRule) -> Unit, onPickGames: () -> Unit) {
    Label(stringResource(R.string.automation_game_apps))
    AppButton(stringResource(R.string.automation_game_pick), onPickGames, Modifier.fillMaxWidth())
    Text(
        if (draft.gamePackages.isEmpty()) stringResource(R.string.automation_game_none_picked)
        else stringResource(R.string.automation_game_picked, draft.gamePackages.size),
        style = Look.type.small,
        color = Look.colors.secondaryText,
    )
    SwitchRow(
        stringResource(R.string.automation_game_category),
        draft.gameCategory,
        { onDraft(draft.copy(gameCategory = it)) },
    )
    Text(stringResource(R.string.automation_game_category_note), style = Look.type.small, color = Look.colors.secondaryText)
    if (!draft.hasGameApps) {
        Text(stringResource(R.string.automation_game_missing), style = Look.type.small, color = Look.colors.destructive)
    }
    Label(stringResource(R.string.automation_game_exit))
    // Five choices wrap instead of squeezing into one row, in every language.
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (choice in GameExitChoice.entries) {
            Chip(exitLabel(choice), draft.gameExit == choice) { onDraft(draft.copy(gameExit = choice)) }
        }
    }
    Text(stringResource(R.string.automation_game_exit_note), style = Look.type.small, color = Look.colors.secondaryText)
    Text(stringResource(R.string.automation_game_a30_warning), style = Look.type.small, color = Look.colors.secondaryText)
}

/** Picks the games by hand from every launchable app, emulators included, with search. */
@Composable
private fun GamePickerDialog(selected: Set<String>, onToggle: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val apps = remember { launchableApps(context) }
    var query by remember { mutableStateOf("") }
    val shown = apps.filter {
        query.isBlank() || it.label.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true)
    }
    AppDialog(stringResource(R.string.automation_game_pick), onDismiss) {
        NameField(query, stringResource(R.string.automation_game_search)) { query = it }
        Column(
            Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for (app in shown) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { onToggle(app.packageName) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(app.label)
                        if (app.androidClassesItGame) {
                            Text(
                                stringResource(R.string.automation_game_is_game),
                                style = Look.type.small,
                                color = Look.colors.secondaryText,
                            )
                        }
                    }
                    SwitchMark(app.packageName in selected)
                }
            }
        }
        AppButton(stringResource(R.string.close), onDismiss, Modifier.fillMaxWidth(), primary = true)
    }
}

/** Android's usage access screen, where the user allows Sonin after the explanation. */
private fun openUsageAccess(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    } catch (_: RuntimeException) {
        openAppSettings(context)
    }
}

@Composable
private fun NameField(value: String, hint: String, onChange: (String) -> Unit) {
    val c = Look.colors
    BasicTextField(
        value = value,
        onValueChange = { onChange(it.take(60)) },
        modifier = Modifier
            .fillMaxWidth()
            .border(Look.shape.hairline, c.accent, Look.shape.control)
            .padding(12.dp),
        textStyle = Look.type.body.copy(color = c.text),
        cursorBrush = SolidColor(c.accent),
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        decorationBox = { field ->
            if (value.isEmpty()) Text(hint, color = c.label)
            field()
        },
    )
}

/** The phone's last known place, where a provider has one and location is allowed. */
@Suppress("MissingPermission")
private fun currentLocation(context: Context): Pair<Double, Double>? {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
    ) {
        return null
    }
    val locations = context.getSystemService(LocationManager::class.java) ?: return null
    val best = listOf(
        LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER,
        LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER,
    ).mapNotNull { provider ->
        try {
            locations.getLastKnownLocation(provider)
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }.maxByOrNull { it.time }
    return best?.let { it.latitude to it.longitude }
}

private fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
    )
}
