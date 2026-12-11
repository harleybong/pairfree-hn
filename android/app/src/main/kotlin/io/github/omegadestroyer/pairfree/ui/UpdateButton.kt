package io.github.omegadestroyer.pairfree.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.omegadestroyer.pairfree.R
import io.github.omegadestroyer.pairfree.ui.theme.Look
import io.github.omegadestroyer.pairfree.update.AndroidRelease
import io.github.omegadestroyer.pairfree.update.AppUpdates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private sealed interface UpdateState {
    object Idle : UpdateState
    object Checking : UpdateState
    object UpToDate : UpdateState
    data class Available(val release: AndroidRelease) : UpdateState
    data class NeedsInstallPermission(val release: AndroidRelease) : UpdateState
    data class Downloading(val release: AndroidRelease, val percent: Int?) : UpdateState
    data class Failed(val message: Int) : UpdateState
}

/**
 * Checking for a newer PairFree, on the first screen and on the Device tab. Nothing is asked of
 * the network until the button is tapped; a newer release is downloaded only when the user asks
 * for that too, and Android's own installer does the installing.
 */
@Composable
internal fun UpdateButton(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentVersion = remember(context) { AppUpdates.currentVersion(context) }
    var state by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }
    val busy = state is UpdateState.Checking || state is UpdateState.Downloading

    fun check() {
        if (busy) return
        state = UpdateState.Checking
        scope.launch {
            state = try {
                val release = AppUpdates.fetchLatest()
                if (AppUpdates.isNewer(release.version, currentVersion)) {
                    UpdateState.Available(release)
                } else {
                    UpdateState.UpToDate
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                UpdateState.Failed(R.string.app_update_check_failed)
            }
        }
    }

    fun download(release: AndroidRelease) {
        if (busy) return
        if (release.apkUrl == null) {
            state = UpdateState.Failed(R.string.app_update_no_apk)
            return
        }
        if (!AppUpdates.canInstall(context)) {
            state = UpdateState.NeedsInstallPermission(release)
            return
        }
        state = UpdateState.Downloading(release, null)
        scope.launch {
            state = try {
                val file = AppUpdates.download(context, release) { percent ->
                    scope.launch {
                        val downloading = state as? UpdateState.Downloading
                        if (downloading?.release == release) {
                            state = downloading.copy(percent = percent)
                        }
                    }
                }
                try {
                    context.startActivity(AppUpdates.installerIntent(context, file))
                    UpdateState.Available(release)
                } catch (_: Exception) {
                    UpdateState.Failed(R.string.app_update_install_failed)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                UpdateState.Failed(R.string.app_update_download_failed)
            }
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppButton(
            stringResource(R.string.app_update_check, currentVersion.ifBlank { "?" }),
            ::check,
            Modifier.fillMaxWidth(),
            enabled = !busy,
        )
        when (val shown = state) {
            UpdateState.Idle -> Unit
            UpdateState.Checking -> Text(
                stringResource(R.string.app_update_checking),
                style = Look.type.small,
                color = Look.colors.secondaryText,
            )
            UpdateState.UpToDate -> Text(
                stringResource(R.string.app_update_up_to_date, currentVersion.ifBlank { "?" }),
                style = Look.type.small,
                color = Look.colors.secondaryText,
            )
            is UpdateState.Available -> ReleaseOffer(shown.release) { download(shown.release) }
            is UpdateState.NeedsInstallPermission -> {
                ReleaseOffer(shown.release) { download(shown.release) }
                Text(
                    stringResource(R.string.app_update_install_permission),
                    style = Look.type.small,
                    color = Look.colors.secondaryText,
                )
                AppButton(
                    stringResource(R.string.app_update_allow_installs),
                    {
                        runCatching { context.startActivity(AppUpdates.installPermissionIntent(context)) }
                            .onFailure { state = UpdateState.Failed(R.string.app_update_install_failed) }
                    },
                    Modifier.fillMaxWidth(),
                )
            }
            is UpdateState.Downloading -> Text(
                shown.percent?.let { stringResource(R.string.app_update_downloading_percent, it) }
                    ?: stringResource(R.string.app_update_downloading),
                style = Look.type.small,
                color = Look.colors.secondaryText,
            )
            is UpdateState.Failed -> Text(
                stringResource(shown.message),
                style = Look.type.small,
                color = Look.colors.destructive,
            )
        }
    }
}

/** A newer release: its version, its notes, and the button that downloads and installs it. */
@Composable
private fun ReleaseOffer(release: AndroidRelease, onDownload: () -> Unit) {
    Text(
        stringResource(R.string.app_update_available, release.version),
        style = Look.type.small,
        color = Look.colors.secondaryText,
    )
    release.notes.trim().takeIf { it.isNotEmpty() }?.let { notes ->
        BasicText(
            notes,
            style = Look.type.small.copy(color = Look.colors.secondaryText),
            maxLines = 10,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (release.apkUrl == null) {
        Text(
            stringResource(R.string.app_update_no_apk),
            style = Look.type.small,
            color = Look.colors.destructive,
        )
    } else {
        AppButton(
            stringResource(R.string.app_update_download_install),
            onDownload,
            Modifier.fillMaxWidth(),
            primary = true,
        )
    }
}
