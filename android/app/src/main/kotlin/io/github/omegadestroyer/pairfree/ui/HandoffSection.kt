package io.github.omegadestroyer.pairfree.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.omegadestroyer.pairfree.AppViewModel
import io.github.omegadestroyer.pairfree.R
import io.github.omegadestroyer.pairfree.handoff.HandoffMode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.omegadestroyer.pairfree.ui.theme.Look

/**
 * The computer handoff in Settings: pair with the computer on the home network
 * by the address and code its own Settings shows, and choose what opening
 * Sonin does when that computer holds the QCY control channel. Local network
 * only; the choice and the pairing live on this phone.
 */
@Composable
internal fun HandoffSection(vm: AppViewModel) {
    var mode by remember { mutableStateOf(vm.handoffMode()) }
    var host by remember { mutableStateOf(vm.handoffHost().orEmpty()) }
    var pairedHost by remember { mutableStateOf(vm.handoffHost()) }
    var code by remember { mutableStateOf("") }
    var pairing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AppViewModel.HandoffPairResult?>(null) }
    val c = Look.colors
    Panel {
        Label(stringResource(R.string.handoff_title))
        Text(stringResource(R.string.handoff_note), style = Look.type.small, color = c.secondaryText)
        Segmented(
            HandoffMode.entries,
            mode,
            { chosen ->
                stringResource(
                    when (chosen) {
                        HandoffMode.ASK -> R.string.handoff_mode_ask
                        HandoffMode.AUTO -> R.string.handoff_mode_auto
                        HandoffMode.NEVER -> R.string.handoff_mode_never
                    },
                )
            },
            { chosen ->
                mode = chosen
                vm.setHandoffMode(chosen)
            },
        )
        val paired = pairedHost
        if (paired != null) {
            Text(stringResource(R.string.handoff_paired, paired), style = Look.type.small, color = c.secondaryText)
            AppButton(
                stringResource(R.string.handoff_unpair),
                {
                    vm.unpairHandoff()
                    pairedHost = null
                    result = null
                },
                Modifier.fillMaxWidth(),
            )
        } else {
            HandoffField(
                value = host,
                hint = stringResource(R.string.handoff_host_hint),
                keyboardType = KeyboardType.Number,
                onChange = { host = it.filter { ch -> ch.isDigit() || ch == '.' }.take(15) },
            )
            HandoffField(
                value = code,
                hint = stringResource(R.string.handoff_code_hint),
                keyboardType = KeyboardType.NumberPassword,
                onChange = { code = it.filter(Char::isDigit).take(6) },
            )
            AppButton(
                stringResource(if (pairing) R.string.handoff_pairing else R.string.handoff_pair),
                {
                    if (!pairing) {
                        pairing = true
                        result = null
                        vm.pairHandoff(host, code) { outcome ->
                            pairing = false
                            result = outcome
                            if (outcome == AppViewModel.HandoffPairResult.PAIRED) {
                                pairedHost = vm.handoffHost()
                                code = ""
                            }
                        }
                    }
                },
                Modifier.fillMaxWidth(),
                primary = true,
                enabled = !pairing && host.isNotBlank() && code.length == 6,
            )
        }
        result?.let { outcome ->
            Text(
                stringResource(
                    when (outcome) {
                        AppViewModel.HandoffPairResult.PAIRED -> R.string.handoff_pair_done
                        AppViewModel.HandoffPairResult.BAD_CODE -> R.string.handoff_bad_code
                        AppViewModel.HandoffPairResult.LOCKED -> R.string.handoff_locked
                        AppViewModel.HandoffPairResult.NOT_LAN -> R.string.handoff_bad_host
                        AppViewModel.HandoffPairResult.FAILED -> R.string.handoff_pair_failed
                    },
                ),
                style = Look.type.small,
                color = if (outcome == AppViewModel.HandoffPairResult.PAIRED) c.secondaryText else c.destructive,
            )
        }
    }
}

/** One line of text in the app's look, as the rename field draws it. */
@Composable
private fun HandoffField(value: String, hint: String, keyboardType: KeyboardType, onChange: (String) -> Unit) {
    val c = Look.colors
    BasicTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier
            .fillMaxWidth()
            .border(Look.shape.hairline, c.outline, Look.shape.control)
            .padding(12.dp),
        textStyle = Look.type.body.copy(color = c.text),
        cursorBrush = SolidColor(c.accent),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        decorationBox = { field ->
            Box {
                if (value.isEmpty()) Text(hint, color = c.label)
                field()
            }
        },
    )
}

/**
 * The opening popup: the paired computer holds these earbuds' control, and
 * the user says whether it comes to the phone now. The X and the later button
 * both leave control where it is for this opening.
 */
@Composable
internal fun HandoffPopup(vm: AppViewModel) {
    val device by vm.handoffPrompt.collectAsStateWithLifecycle()
    val shown = device ?: return
    AppDialog(stringResource(R.string.handoff_popup_title), vm::dismissHandoff) {
        Text(
            stringResource(R.string.handoff_popup_body, shown.shownName),
            color = Look.colors.secondaryText,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppButton(stringResource(R.string.handoff_popup_later), vm::dismissHandoff, Modifier.weight(1f))
            AppButton(stringResource(R.string.handoff_popup_take), vm::acceptHandoff, Modifier.weight(1f), primary = true)
        }
    }
}
