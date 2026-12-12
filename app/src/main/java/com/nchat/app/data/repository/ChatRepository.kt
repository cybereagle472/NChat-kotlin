package com.nchat.app.data.repository

import com.nchat.app.data.model.Chat
import com.nchat.app.data.model.DisappearingTimer
import com.nchat.app.data.model.Group
import com.nchat.app.data.model.Message
import com.nchat.app.data.model.MessageKind
import com.nchat.app.data.model.Poll
import com.nchat.app.network.PeerSecurity
import kotlinx.coroutines.flow.StateFlow

/**
 * What every screen uses to reach chats, groups and messages. The only implementation is
 * [RemoteChatRepository] (the app has no demo data); the UI never touches HTTP itself.
 */
interface ChatRepository {
    val chats: StateFlow<List<Chat>>
    val groups: StateFlow<List<Group>>

    /**
     * Why the last refresh failed, or null when it worked.
     *
     * A failed request and an empty account both produce an empty list; this is what lets the
     * chat list say "couldn't load chats" instead of quietly showing nothing.
     */
    val syncError: StateFlow<String?>

    /**
     * What this phone knows about the end-to-end encryption of each one-to-one conversation, by
     * chat id: whose keys the other person uses, whether the user has verified them, and
     * whether they changed. A chat that is not in here was never encrypted on this phone.
     */
    val security: StateFlow<Map<String, PeerSecurity>>

    /**
     * Per group: since when it is end-to-end encrypted on this phone (its clock). A group that
     * is not in the map has never had a sealed message written or read here.
     */
    val groupEncryptedSince: StateFlow<Map<String, Long>>

    /** Reads [security] for [chatId] again; a conversation asks for it when it opens. */
    fun refreshSecurity(chatId: String)

    /**
     * The security code of [chatId] — the sixty digits both people compare — for the key that
     * [security] reported as [key]. Null when that is no longer the other person's key, or
     * this phone has no keys of its own yet.
     */
    suspend fun securityCode(chatId: String, key: String): String?

    /** The user has seen the notice that the security code of [chatId] changed. */
    fun acceptSecurityChange(chatId: String, key: String)

    /** The user compared the code shown for [key] with the other person's, or takes that back. */
    fun setVerified(chatId: String, key: String, verified: Boolean)

    /** Reloads chats + groups now (used by the retry button). */
    fun refresh()

    /**
     * A backup of the encrypted history was restored: messages this phone could not show may be
     * readable now. Everything that was kept as "can't be shown" is fetched and opened again.
     */
    fun historyRestored()
    fun conversation(chatId: String, chatTitle: String): StateFlow<List<Message>>

    /**
     * Re-reads one conversation from the server.
     *
     * Real-time normally means the socket pushes the change; this is the safety net for the
     * moments it cannot (the connection is down, or a frame was lost). An open chat calls it
     * while realtime is offline, so the screen falls back to "a couple of seconds" instead of
     * "whenever something else happens to refresh".
     */
    fun refreshConversation(chatId: String)
    /** Loads the preceding page when the user scrolls to the top of a conversation. */
    fun loadOlder(chatId: String)
    fun sendMessage(
        chatId: String,
        text: String,
        replyAuthor: String? = null,
        replyText: String? = null,
        /** The id of the message being quoted — sent as `reply_to`, so the other side sees it. */
        replyToId: String? = null,
        /** A quoted status: its id (`status_ref`) and kind (`status_type`), for the quote card. */
        statusRef: String? = null,
        statusType: String? = null
    )

    /**
     * Uploads [bytes] to `POST /media/upload` and sends the resulting message — the real
     * attachment path the reference uses for photos, clips and documents.
     */
    fun sendMedia(
        chatId: String,
        kind: MessageKind,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        caption: String? = null,
        thumbnail: ByteArray? = null,
        viewOnce: Boolean = false
    )

    /**
     * [sendMedia] for a file that still has to be made ready — a video, which is re-encoded
     * before it is uploaded. The bubble appears at once with its ring; [prepare] then runs for
     * as long as it takes, and keeps running when the conversation is left. It answers the file
     * to send, or throws with a reason short enough to show.
     */
    fun sendPreparedMedia(
        chatId: String,
        kind: MessageKind,
        caption: String? = null,
        viewOnce: Boolean = false,
        prepare: suspend () -> com.nchat.app.core.util.PickedFile
    )

    /**
     * Shares a position as a `location` message.
     *
     * The worker has no column for coordinates: a location is `type = "location"` with the
     * position in `content`, which is exactly how the reference web app writes it and reads it
     * back. Six decimals is ~11 cm — more than a phone's GPS can justify, and it keeps the
     * message readable as `lat,lng` on every client.
     */
    fun sendLocation(chatId: String, latitude: Double, longitude: Double)

    /**
     * Sends a recorded voice message: the clip is uploaded and the message carries its
     * `media_url`, which is what makes the other side actually hear something.
     *
     * The clip is kept on disk until the server has the message, so a recording made without a
     * network is queued (see `VoiceClipStore`) instead of being lost.
     *
     * @param waveform the recorded amplitude as a JSON array (see `VoiceWaveform`), stored in
     *   `thumbnail_url` — the same column the reference puts its waveform in, so both clients
     *   draw the real shape of the clip.
     */
    fun sendVoice(
        chatId: String,
        bytes: ByteArray,
        mimeType: String,
        fileName: String,
        durationLabel: String,
        replyAuthor: String? = null,
        replyText: String? = null,
        waveform: String? = null,
        replyToId: String? = null
    )
    /**
     * Resend a bubble whose send failed for good (the warning icon on the message).
     *
     * Voice/photo/document messages that already uploaded reuse their `media_url`, so pressing
     * the warning is the same request again — no second upload, no duplicate file.
     */
    fun retrySend(chatId: String, messageId: String)

    /** Rewrites the body of my own text message and flags it as edited. */
    fun editMessage(chatId: String, messageId: String, text: String)
    fun toggleReaction(chatId: String, messageId: String, emoji: String)
    fun deleteMessage(
        chatId: String, messageId: String, forEveryone: Boolean = false, reportSuccess: Boolean = true
    )
    fun createGroup(name: String, description: String, memberIds: List<String>): Group
    fun addMembers(groupId: String, memberIds: List<String>)
    fun renameGroup(groupId: String, name: String)
    fun leaveGroup(groupId: String)

    /** Admin actions — `DELETE /groups/:id/members/:userId`, `PATCH .../members/:userId`, `DELETE /groups/:id`. */
    fun removeMember(groupId: String, userId: String)
    fun setMemberRole(groupId: String, userId: String, role: String)
    fun deleteGroup(groupId: String)
    fun setPinned(chatId: String, pinned: Boolean)
    fun setMuted(chatId: String, muted: Boolean)
    fun deleteChat(chatId: String)
    fun forwardMessage(targetChatId: String, source: Message)
    fun markRead(chatId: String)

    /** Existing chat for this person, or a fresh one seeded with a greeting. */
    fun openChat(personId: String, title: String, isOnline: Boolean): Chat

    /**
     * Streams the typing indicator to the other side over the socket.
     */
    fun setTyping(chatId: String, typing: Boolean) = Unit
    fun setRecording(chatId: String, recording: Boolean) = Unit

    /** Active disappearing-messages timer per 1:1 chat id. */
    val disappearingTimers: StateFlow<Map<String, DisappearingTimer>>
    fun loadDisappearingTimer(chatId: String)
    suspend fun setDisappearingTimer(chatId: String, timer: DisappearingTimer): Result<DisappearingTimer>

    /** Marks a view-once photo/video opened on the server and wipes it from local state. */
    suspend fun openViewOnce(chatId: String, messageId: String): Result<String>

    /** Live poll snapshots keyed by poll id. */
    val polls: StateFlow<Map<String, Poll>>
    fun loadPoll(pollId: String)
    suspend fun createPoll(
        chatId: String,
        question: String,
        options: List<String>,
        allowMultiple: Boolean = false
    ): Result<Poll>
    suspend fun votePoll(pollId: String, optionIndices: List<Int>): Result<Poll>
    suspend fun closePoll(pollId: String): Result<Poll>

    /**
     * Reads the conversation again, so a message this phone could not open gets another attempt.
     *
     * A waiting message ("Waiting for this message") is not final: the key can arrive a moment
     * later, and WhatsApp shows the real message the moment it can. The screen calls this a few
     * times with a growing pause, quietly, and stops.
     */
    suspend fun retryLocked(chatId: String) = Unit
}
