package com.nchat.app.feature.chats

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalContext
import com.nchat.app.core.designsystem.NcToaster
import com.nchat.app.core.permission.PermissionSettingsDialog
import com.nchat.app.core.permission.isPermanentlyDenied
import com.nchat.app.core.permission.markPermissionAsked

/**
 * "Ask for the microphone (and camera) first, then start or answer the call."
 *
 * Media cannot start without these, and asking *after* the offer is built is too late: the
 * caller's peer connection opens the mic while it creates the offer, and the callee's opens it
 * while it applies one. So both the call button and the Answer button go through this gate.
 *
 * The ask is the native system dialog the first time; a refusal gets a short toast; a refusal
 * *for good* gets the Settings dialog instead of a prompt that will never appear again —
 * the same recovery WhatsApp uses.
 *
 * Returns `(video, onGranted)`; [onGranted] runs immediately when the permissions are already
 * held, otherwise after the system dialog comes back granted.
 */
@Composable
fun rememberCallPermissionGate(): (Boolean, () -> Unit) -> Unit {
    val context = LocalContext.current
    val pending = remember { mutableStateOf<(() -> Unit)?>(null) }
    var needingSettings by remember { mutableStateOf<Pair<String, String>?>(null) }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val action = pending.value
        pending.value = null
        // Bluetooth is best-effort (see the launch below), so it is not part of this verdict.
        val blocking = grants.filterKeys { it != Manifest.permission.BLUETOOTH_CONNECT }
        val deniedForever = blocking.filterValues { !it }.keys.firstOrNull {
            isPermanentlyDenied(context, it)
        }
        when {
            blocking.isNotEmpty() && blocking.values.all { it } -> action?.invoke()
            deniedForever != null -> needingSettings = labelFor(deniedForever) to CALL_REASON
            else -> NcToaster.show("Calls need the microphone — and the camera for video")
        }
    }

    needingSettings?.let { (label, reason) ->
        PermissionSettingsDialog(label = label, reason = reason) { needingSettings = null }
    }

    return remember(context, launcher) {
        val gate: (Boolean, () -> Unit) -> Unit = { video, onGranted ->
            val missing = buildList {
                if (!granted(context, Manifest.permission.RECORD_AUDIO)) {
                    add(Manifest.permission.RECORD_AUDIO)
                }
                if (video && !granted(context, Manifest.permission.CAMERA)) {
                    add(Manifest.permission.CAMERA)
                }
            }
            if (missing.isEmpty()) {
                onGranted()
            } else if (pending.value != null) {
                // A system dialog is already up (double-tap): the first ask wins, and the
                // rationale flag reads "false" while it is showing.
            } else {
                val blocked = missing.firstOrNull { isPermanentlyDenied(context, it) }
                if (blocked != null) {
                    // The system dialog would silently do nothing — send them to Settings.
                    needingSettings = labelFor(blocked) to CALL_REASON
                } else {
                    pending.value = onGranted
                    missing.forEach { markPermissionAsked(context, it) }
                    // Bluetooth is asked for alongside, but never *required*: a headset is a
                    // nicety, and denying it must not block the call.
                    val ask = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        !granted(context, Manifest.permission.BLUETOOTH_CONNECT)
                    ) {
                        markPermissionAsked(context, Manifest.permission.BLUETOOTH_CONNECT)
                        missing + Manifest.permission.BLUETOOTH_CONNECT
                    } else {
                        missing
                    }
                    launcher.launch(ask.toTypedArray())
                }
            }
        }
        gate
    }
}

/** How the Settings dialog names a call permission. */
private fun labelFor(permission: String): String = when (permission) {
    Manifest.permission.CAMERA -> "Camera"
    Manifest.permission.RECORD_AUDIO -> "Microphone"
    else -> "Permission"
}

private const val CALL_REASON = "start or answer calls"

private fun granted(context: android.content.Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
