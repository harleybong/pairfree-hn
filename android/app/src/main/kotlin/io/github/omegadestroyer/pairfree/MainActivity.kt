package io.github.omegadestroyer.pairfree

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import io.github.omegadestroyer.pairfree.ui.PairFreeApp
import io.github.omegadestroyer.pairfree.ui.theme.LookSystemBars
import io.github.omegadestroyer.pairfree.ui.theme.LookTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Languages.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) shared(intent)
        enableEdgeToEdge()
        setContent {
            LookTheme {
                // Light icons on a dark look, dark ones on a light look, whatever the phone's theme
                LookSystemBars()
                PairFreeApp(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shared(intent)
    }

    /**
     * A bug report shared to the app goes to the EQ capture (docs/DESIGN.md). Android shares
     * a bug report together with its screenshot, as several files; the reader skips the image.
     */
    private fun shared(intent: Intent?) {
        intent?.getStringExtra(Hub.EXTRA_OPEN_BATTERY)?.let { hub.askBattery(it) }
        // Only the profile button's own activity action carries a pending profile.
        // The extras alone prove nothing: PendingIntent identity ignores them, so
        // an ordinary open must never be mistaken for that tap. The screen redoes
        // the restart guard from the live state before anything is applied.
        if (intent?.action == Hub.ACTION_PENDING_PROFILE) {
            val profile = intent.getStringExtra(Hub.EXTRA_PENDING_PROFILE)
                ?.let { name -> UseProfile.entries.firstOrNull { it.name == name } }
            val address = intent.getStringExtra(Hub.EXTRA_PROFILE_ADDRESS)
            if (profile != null && address != null) hub.askProfile(address, profile)
        }
        val files = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        if (files.isNotEmpty()) vm.importBugReport(files)
    }
}
