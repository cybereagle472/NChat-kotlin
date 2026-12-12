package com.nchat.app.core.permission

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.nchat.app.core.designsystem.NcToaster

/**
 * What a [rememberPermissionRequester] call looks like: the permission to hold, how to name
 * it in a message, why the feature needs it, and what to run once it is granted.
 */
typealias PermissionAsk = (permission: String, label: String, reason: String, onGranted: () -> Unit) -> Unit

/** One ask in flight: which permission, how to talk about it, and what to run on a grant. */
private data class PendingAsk(
    val permission: String,
    val label: String,
    val reason: String,
    val onGranted: () -> Unit
)

private const val PREFS = "nc_permission_state"

private fun askedPrefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

/** Remember that the system dialog has been shown for this permission at least once. */
fun markPermissionAsked(context: Context, permission: String) {
    askedPrefs(context).edit().putBoolean(permission, true).apply()
}

private fun wasAsked(context: Context, permission: String): Boolean =
    askedPrefs(context).getBoolean(permission, false)

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun isGranted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

/**
 * True when the system will not show the native dialog for this permission any more — the
 * user denied it a second time (or chose "Don't ask again"). The only way forward is the
 * app's Settings page, which is exactly where [PermissionSettingsDialog] sends them.
 *
 * Before the first ask the flags look identical to a permanent denial (no rationale, never
 * recorded), so [wasAsked] is what keeps first-time users on the normal system prompt.
 */
fun isPermanentlyDenied(context: Context, permission: String): Boolean {
    if (isGranted(context, permission)) return false
    if (!wasAsked(context, permission)) return false
    val activity = context.findActivity() ?: return false
    return !activity.shouldShowRequestPermissionRationale(permission)
}

/**
 * One native-feeling dialog for a permission the user has switched off for good: it says
 * which access is missing and why, and deep-links straight to this app's Settings page —
 * the same recovery WhatsApp offers instead of a system dialog that would never appear.
 */
@Composable
fun PermissionSettingsDialog(
    label: String,
    reason: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("NChat needs $label access") },
        text = {
            Text(
                "To $reason, allow $label for NChat in Settings. " +
                    "The usual prompt won't appear again after a second refusal."
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            )
                        )
                    }
                }
            ) { Text("Open Settings") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Not now") }
        }
    )
}

/**
 * WhatsApp-style runtime permissions for one permission at a time:
 *
 * - already granted → the action runs immediately;
 * - first try → the native system dialog (the system prompt *is* the explanation);
 * - refused (not permanently) → a short toast saying what will not work;
 * - refused for good → [PermissionSettingsDialog] with a jump to Settings.
 *
 * Every ask is recorded so a later attempt can tell "never asked" apart from "switched off".
 */
@Composable
fun rememberPermissionRequester(): PermissionAsk {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<PendingAsk?>(null) }
    var needingSettings by remember { mutableStateOf<Pair<String, String>?>(null) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val ask = pending
        pending = null
        when {
            granted -> ask?.onGranted?.invoke()
            ask != null && isPermanentlyDenied(context, ask.permission) ->
                needingSettings = ask.label to ask.reason
            ask != null ->
                NcToaster.show("${ask.label} access is needed to ${ask.reason}")
        }
    }

    needingSettings?.let { (label, reason) ->
        PermissionSettingsDialog(label = label, reason = reason) { needingSettings = null }
    }

    return remember(context, launcher) {
        { permission: String, label: String, reason: String, onGranted: () -> Unit ->
            when {
                // A system dialog is already up (double-tap): the first ask wins, and the
                // rationale flag reads "false" while it is showing, so asking again here
                // would mistake a first-time user for a permanent refusal.
                pending != null -> Unit
                isGranted(context, permission) -> onGranted()
                isPermanentlyDenied(context, permission) -> needingSettings = label to reason
                else -> {
                    markPermissionAsked(context, permission)
                    pending = PendingAsk(permission, label, reason, onGranted)
                    runCatching { launcher.launch(permission) }.onFailure {
                        pending = null
                        NcToaster.show("$label access is needed to $reason")
                    }
                }
            }
        }
    }
}
