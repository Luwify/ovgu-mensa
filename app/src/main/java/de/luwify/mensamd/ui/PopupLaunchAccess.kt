package de.luwify.mensamd.ui

import android.content.Context
import android.content.Intent
import android.nfc.NfcAdapter
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/**
 * Whether the system may start the card popup when a card is held to the phone with the app closed.
 *
 * Android 16+ has a per-app switch for that ("Starten über NFC" / "Launch via NFC", `NfcAdapter.isTagIntentAllowed`):
 * while it is off, NfcDispatcher drops the tag and only posts a notification "Apps erlauben, NFC-Tags zu lesen".
 * Reader mode inside the app is not affected.
 */
enum class PopupLaunch {
    /** No NFC, Android before 16, or the device has no such switch: nothing to ask for. */
    UNSUPPORTED,
    ALLOWED,
    BLOCKED,
}

fun popupLaunch(context: Context): PopupLaunch {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return PopupLaunch.UNSUPPORTED
    val adapter = NfcAdapter.getDefaultAdapter(context) ?: return PopupLaunch.UNSUPPORTED
    return try {
        when {
            !adapter.isTagIntentAppPreferenceSupported -> PopupLaunch.UNSUPPORTED
            adapter.isTagIntentAllowed -> PopupLaunch.ALLOWED
            else -> PopupLaunch.BLOCKED
        }
    } catch (e: RuntimeException) { // NFC service gone or the call unsupported on this build: don't nag
        PopupLaunch.UNSUPPORTED
    }
}

/** The current [PopupLaunch], read again whenever the app comes back (the user may have changed it in the settings). */
@Composable
fun rememberPopupLaunch(): PopupLaunch {
    val context = LocalContext.current
    var state by remember { mutableStateOf(popupLaunch(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { state = popupLaunch(context) }
    return state
}

/** Opens the system page with the per-app switch, else the NFC settings. */
fun openPopupLaunchSettings(context: Context) {
    val intents = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) add(Intent(NfcAdapter.ACTION_CHANGE_TAG_INTENT_PREFERENCE))
        add(Intent(Settings.ACTION_NFC_SETTINGS))
    }
    for (intent in intents) {
        if (runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}
