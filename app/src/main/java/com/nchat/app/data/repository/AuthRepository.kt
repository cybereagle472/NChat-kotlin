package com.nchat.app.data.repository

import com.nchat.app.network.LogOut
import kotlinx.coroutines.flow.StateFlow

/** Outcome of a sign-in / sign-up / account security action. */
sealed interface AuthResult {
    data object Success : AuthResult

    data class Failure(val message: String) : AuthResult
}

/** One active sign-in session returned by `/auth/sessions`. */
data class ActiveSession(
    val id: String,
    val createdAt: String,
    val expiresAt: String,
    val deviceLabel: String,
    val isCurrent: Boolean,
)

/** Formats a raw `User-Agent` header into a short human-readable device label. */
fun formatSessionDevice(userAgent: String?): String {
    val raw = userAgent?.trim().orEmpty()
    if (raw.isEmpty()) return "Unknown device"
    if (raw.startsWith("NChat-Android/", ignoreCase = true)) {
        val inside = raw.substringAfter('(', "").substringBefore(')', "").trim()
        if (inside.isNotEmpty()) {
            val parts = inside.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            val model = parts.lastOrNull { !it.startsWith("Android", ignoreCase = true) }
            val android = parts.firstOrNull { it.startsWith("Android", ignoreCase = true) }
            val label = listOfNotNull(model, android).joinToString(" · ")
            if (label.isNotEmpty()) return "NChat ($label)"
        }
        return "NChat Android"
    }
    if (raw.startsWith("okhttp/", ignoreCase = true)) return "NChat Android"
    return if (raw.length > 48) raw.take(47) + "…" else raw
}

/** Pure client-side check before sending a password change request. */
fun validatePasswordChange(current: String, next: String, confirm: String): String? = when {
    current.isEmpty() -> "Enter your current password"
    next.length < 6 -> "New password must be at least 6 characters"
    next != confirm -> "New passwords do not match"
    next == current -> "New password must be different from your current password"
    else -> null
}

/**
 * The reference's `authService`, backed by the NChat API (`/auth` endpoints). The session survives
 * restarts because the token pair is stored on the device; the account itself lives on the
 * server, so the same login works on every install.
 */
interface AuthRepository {
    /** Signed-in email, or null when signed out. */
    val session: StateFlow<String?>

    /** False until the profile-setup step has been completed for this account. */
    val profileComplete: StateFlow<Boolean>

    /** Both authentication operations are HTTP round trips against the backend. */
    suspend fun signIn(email: String, password: String): AuthResult
    suspend fun signUp(email: String, password: String): AuthResult
    fun completeProfile()

    suspend fun changePassword(currentPassword: String, newPassword: String): AuthResult =
        AuthResult.Failure("Not supported")

    suspend fun activeSessions(): Result<List<ActiveSession>> =
        Result.failure(UnsupportedOperationException("Not supported"))

    suspend fun revokeOtherSessions(): AuthResult =
        AuthResult.Failure("Not supported")

    suspend fun revokeSession(sessionId: String): AuthResult =
        AuthResult.Failure("Not supported")

    suspend fun deleteAccount(password: String): AuthResult =
        AuthResult.Failure("Not supported")

    /**
     * Ends the session on this phone, at once and without the network.
     *
     * [LogOut.Keep] leaves what the phone holds of the account where it is, shown to nobody: the
     * same account signing in again finds its messages, with no backup. [LogOut.Erase] removes
     * it for good — for a phone that goes to somebody else.
     */
    fun logOut(how: LogOut)
}
