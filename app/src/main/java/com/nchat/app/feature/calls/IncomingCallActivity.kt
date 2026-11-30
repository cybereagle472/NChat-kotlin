package com.nchat.app.feature.calls

import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nchat.app.MainActivity
import com.nchat.app.core.designsystem.NChatTheme
import com.nchat.app.core.designsystem.NcAvatar
import com.nchat.app.data.ServiceLocator
import com.nchat.app.data.model.CallState
import com.nchat.app.core.media.CallRingtone
import com.nchat.app.data.notifications.NcNotifications

/**
 * Full-screen incoming call screen shown over the lock screen via Android's
 * `USE_FULL_SCREEN_INTENT` notification pathway (just like WhatsApp / Telegram).
 *
 * Wakes the screen safely on API 24..34, displays an Obsidian Aurora glassmorphic
 * ringing UI with pulsing aurora ripples, and hands off Answer to [MainActivity]
 * (with keyguard dismiss) or runs [ServiceLocator.callRepository.decline] immediately.
 */
class IncomingCallActivity : ComponentActivity() {

    private var callId: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        configureLockScreenPresentation()
        super.onCreate(savedInstanceState)

        ServiceLocator.init(applicationContext)
        callId = intent?.getStringExtra(NcNotifications.EXTRA_CALL_ID).orEmpty()
        val callerName = intent?.getStringExtra(NcNotifications.EXTRA_CALLER_NAME).orEmpty().ifBlank { "Incoming Call" }
        val isVideo = intent?.getBooleanExtra(NcNotifications.EXTRA_CALL_VIDEO, false) == true
        val avatarUrl = intent?.getStringExtra(NcNotifications.EXTRA_CALL_AVATAR)

        if (callId.isBlank()) {
            finish()
            return
        }

        setContent {
            NChatTheme(darkTheme = true, amoled = false) {
                val activeCall by ServiceLocator.callRepository.active.collectAsStateWithLifecycle()
                LaunchedEffect(activeCall) {
                    val current = activeCall
                    if (current != null && current.id == callId && current.state != CallState.Ringing) {
                        finish()
                    }
                }

                IncomingCallScreen(
                    callerName = callerName,
                    avatarUrl = avatarUrl,
                    isVideo = isVideo,
                    onAnswer = { acceptCall() },
                    onDecline = { rejectCall() }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // The phone's own ringtone is some other app's sound: this is NChat's (Settings ▸ Chats ▸
        // Sounds), looping for as long as this screen is up — exactly like WhatsApp rings.
        CallRingtone.start(this, ServiceLocator.sounds.ringtone.value)
    }

    override fun onStop() {
        CallRingtone.stop()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(NcNotifications.EXTRA_CALL_ID)?.takeIf { it.isNotBlank() }?.let {
            callId = it
        }
    }

    @Suppress("DEPRECATION")
    private fun configureLockScreenPresentation() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun acceptCall() {
        // Silent before the hand-off: the ringtone must not bleed over the first second of the call.
        CallRingtone.stop()
        ServiceLocator.notifications.cancelIncomingCall(callId)
        val openMain = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(NcNotifications.EXTRA_CALL_ID, callId)
            putExtra(NcNotifications.EXTRA_AUTO_ANSWER, true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val km = getSystemService(KeyguardManager::class.java)
            if (km != null && km.isKeyguardLocked) {
                km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        startActivity(openMain)
                        finish()
                    }
                    override fun onDismissCancelled() {
                        startActivity(openMain)
                        finish()
                    }
                    override fun onDismissError() {
                        startActivity(openMain)
                        finish()
                    }
                })
                return
            }
        }
        startActivity(openMain)
        finish()
    }

    private fun rejectCall() {
        CallRingtone.stop()
        ServiceLocator.markCallHandled(callId)
        runCatching { ServiceLocator.callRepository.decline() }
        ServiceLocator.notifications.cancelIncomingCall(callId)
        finish()
    }
}

@Composable
private fun IncomingCallScreen(
    callerName: String,
    avatarUrl: String?,
    isVideo: Boolean,
    onAnswer: () -> Unit,
    onDecline: () -> Unit
) {
    val pulse = rememberInfiniteTransition(label = "incomingRing")
    val ring1 by pulse.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.55f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "ring1"
    )
    val ring2 by pulse.animateFloat(
        initialValue = 1.15f,
        targetValue = 1.75f,
        animationSpec = infiniteRepeatable(tween(1800, delayMillis = 500, easing = LinearEasing), RepeatMode.Restart),
        label = "ring2"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF070514), Color(0xFF150B2E), Color(0xFF1E0F3D), Color(0xFF090617))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top frosted pill
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0x2BFFFFFF))
                    .border(1.dp, Color(0x4DD8B4FE), RoundedCornerShape(999.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (isVideo) Icons.Rounded.Videocam else Icons.Rounded.Call,
                    contentDescription = null,
                    tint = Color(0xFFD8B4FE),
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (isVideo) "NChat Video Call" else "NChat Voice Call",
                    color = Color(0xFFF5F3FF),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.3.sp
                )
            }

            // Center pulsing avatar + caller identity
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(210.dp)) {
                    Box(
                        modifier = Modifier
                            .size(126.dp)
                            .scale(ring2)
                            .clip(CircleShape)
                            .background(Color(0x1AC084FC))
                            .border(1.dp, Color(0x33C084FC), CircleShape)
                    )
                    Box(
                        modifier = Modifier
                            .size(122.dp)
                            .scale(ring1)
                            .clip(CircleShape)
                            .background(Color(0x29A855F7))
                            .border(1.dp, Color(0x4DD8B4FE), CircleShape)
                    )
                    Box(
                        modifier = Modifier
                            .size(124.dp)
                            .clip(CircleShape)
                            .border(2.5.dp, Color(0xCCDDD6FE), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        NcAvatar(name = callerName, imageUrl = avatarUrl, size = 118.dp)
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text(
                    text = callerName,
                    color = Color(0xFFF8F7FF),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (isVideo) "Incoming video call…" else "Incoming voice call…",
                    color = Color(0xFFC4B5FD),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            // Bottom glowing Answer / Decline buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 20.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Color(0xFFEF4444), Color(0xFFDC2626))))
                            .border(1.5.dp, Color(0x80FCA5A5), CircleShape)
                            .clickable(onClick = onDecline),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CallEnd,
                            contentDescription = "Decline call",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Decline", color = Color(0xFFFCA5A5), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Color(0xFF22C55E), Color(0xFF16A34A))))
                            .border(1.5.dp, Color(0x8086EFAC), CircleShape)
                            .clickable(onClick = onAnswer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isVideo) Icons.Rounded.Videocam else Icons.Rounded.Call,
                            contentDescription = "Answer call",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Answer", color = Color(0xFF86EFAC), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
