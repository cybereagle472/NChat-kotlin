package com.nchat.app.data.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** Message payload types, mirroring the icons used in the reference previews. */
@Serializable
enum class MessageKind { Text, Photo, Video, Voice, Document, Location, Poll }

/** Supported disappearing-messages timers synced with `GET/PUT /messages/disappearing/:otherId`. */
enum class DisappearingTimer(val seconds: Int, val label: String, val shortLabel: String) {
    Off(0, "Off", "Off"),
    Hours24(86_400, "24 hours", "24h"),
    Days7(604_800, "7 days", "7d"),
    Days30(2_592_000, "30 days", "30d"),
    Days90(7_776_000, "90 days", "90d");

    companion object {
        fun fromSeconds(seconds: Int): DisappearingTimer =
            entries.firstOrNull { it.seconds == seconds } ?: Off
    }
}

/** Inline metadata embedded inside a `type = "poll"` message's content JSON. */
@Immutable
@Serializable
data class PollSummary(
    val pollId: String,
    val question: String,
    val options: List<String>,
    val allowMultiple: Boolean = false
)

/** Live poll option with server-authoritative vote count and caller's vote flag. */
@Immutable
@Serializable
data class PollOption(
    val index: Int,
    val text: String,
    val count: Int = 0,
    val votedByMe: Boolean = false,
    val voters: List<String> = emptyList()
)

/** Live poll state returned by `/polls/:id`, `/polls/:id/vote`, and `/polls/:id/close`. */
@Immutable
@Serializable
data class Poll(
    val id: String,
    val creatorId: String? = null,
    val chatType: String = "dm",
    val chatId: String = "",
    val question: String,
    val options: List<PollOption>,
    val totalVotes: Int = 0,
    val allowMultiple: Boolean = false,
    val closedAt: String? = null,
    val createdAt: String = "",
    val e2eeEnabled: Boolean = false,
    val e2eeKeyId: String? = null
) {
    val isClosed: Boolean get() = !closedAt.isNullOrBlank()
}

/** Parses the JSON body embedded in a `MessageKind.Poll` message without throwing. */
fun parsePollSummary(raw: String): PollSummary? = runCatching {
    val obj = kotlinx.serialization.json.Json.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject
        ?: return null
    val pollId = (obj["poll_id"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
        ?: return null
    val question = (obj["question"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
        ?: return null
    val opts = (obj["options"] as? kotlinx.serialization.json.JsonArray)
        ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
        .orEmpty()
    if (opts.size < 2) return null
    val allowMultiple = (obj["allow_multiple"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull()
        ?: false
    PollSummary(pollId = pollId, question = question, options = opts, allowMultiple = allowMultiple)
}.getOrNull()

/** Delivery state: clock sending, 1 grey tick sent, 2 grey ticks delivered, 2 sky ticks read. */
@Serializable
enum class DeliveryState { Sending, Sent, Delivered, Read }

/**
 * Derives the delivery tick state for a message from the server flags.
 * Incoming messages carry [DeliveryState.Read] (ticks are only rendered on outgoing bubbles).
 */
fun deliveryStateOf(isMine: Boolean, isRead: Boolean, deliveredAt: String?): DeliveryState = when {
    !isMine -> DeliveryState.Read
    isRead -> DeliveryState.Read
    !deliveredAt.isNullOrBlank() -> DeliveryState.Delivered
    else -> DeliveryState.Sent
}

/**
 * Applies a realtime delivery acknowledgement to an outgoing message without ever downgrading
 * [DeliveryState.Read] or prematurely promoting [DeliveryState.Sending].
 */
fun DeliveryState.afterDelivered(): DeliveryState = when (this) {
    DeliveryState.Sent -> DeliveryState.Delivered
    DeliveryState.Sending, DeliveryState.Delivered, DeliveryState.Read -> this
}

@Immutable
@Serializable
data class Reaction(
    val emoji: String,
    val count: Int,
    val reactedByMe: Boolean = false
)

/**
 * One bubble.
 *
 * `@Serializable` because conversations are cached on disk now (`MessageStore`): the whole
 * history of a chat has to survive a restart and paint before the network answers, which is
 * the difference between a messenger and a web page.
 */
@Immutable
@Serializable
data class Message(
    val id: String,
    val chatId: String,
    val authorId: String,
    val authorName: String,
    val text: String,
    val timestamp: Long,
    val isMine: Boolean,
    val kind: MessageKind = MessageKind.Text,
    val state: DeliveryState = DeliveryState.Read,
    val durationLabel: String? = null,
    val fileName: String? = null,
    /** `media_url` from the backend — the uploaded file this bubble points at. */
    val mediaUrl: String? = null,
    val thumbnailUrl: String? = null,
    val reactions: List<Reaction> = emptyList(),
    /**
     * The message this one replies to (`reply_to` on the wire).
     *
     * Replies used to be a *display* thing only: the composer kept the quoted author and text
     * and `reply_to` was never sent, so a reply arrived on the other phone as an ordinary
     * message with no idea what it was answering. The id is stored now, sent with the message,
     * and resolved back into [replyAuthor]/[replyText] from the conversation itself.
     */
    val replyToId: String? = null,
    val replyAuthor: String? = null,
    val replyText: String? = null,
    /**
     * A quoted status (`status_ref` on the wire): the id of the status update this
     * message answers, and [statusType] its kind for the quote card. Only the
     * reference travels — see [StatusQuote].
     */
    val statusRef: String? = null,
    /** `text`, `image` or `video` — what the quote card says. */
    val statusType: String? = null,
    val isEdited: Boolean = false,
    val forwarded: Boolean = false,
    val systemEvent: Boolean = false,
    /**
     * The id this client generated for the send (`client_message_id` on the wire).
     *
     * It is what reconciles the optimistic bubble with the row the server stored: the HTTP
     * answer, the realtime echo of our own message and a later history fetch all carry it, so
     * the same message can never be shown twice or dropped by a refresh.
     */
    val clientMessageId: String? = null,
    /** The send failed for good (after retries); tapping the bubble's warning resends it. */
    val failed: Boolean = false,
    /** Deleted for everyone: the bubble keeps its slot with a tombstone label. */
    val deleted: Boolean = false,
    /**
     * End-to-end encrypted: the message arrived as a sealed envelope and was opened on this
     * phone with the conversation's keys, so nobody in between could read or write it. False
     * for everything the server could read — group messages, attachments, and messages from or
     * to an app without encryption keys.
     */
    val encrypted: Boolean = false,
    /**
     * A sealed message this phone has no key for — it was sent to, or from, another
     * installation. [text] is then a notice in its place, not something anybody wrote.
     */
    val unreadable: Boolean = false,
    /** ISO-8601 expiry timestamp when sent inside a disappearing-messages chat. */
    val expiresAt: String? = null,
    /** True for view-once photos/videos that disappear after the recipient opens them once. */
    val viewOnce: Boolean = false,
    /** ISO-8601 timestamp when a view-once photo/video was opened; non-null means wiped. */
    val viewedAt: String? = null,
    /**
     * How much of this message's file has reached the server, 0f…1f — null when nothing is
     * uploading.
     *
     * `@Transient`: it is a fact about *this* send, not about the message. A cached `0.6` would
     * paint a ring over a message that finished uploading last week.
     */
    @Transient val uploadProgress: Float? = null
) {

    /**
     * These are somebody's words, and the server could read them: the message was not sealed,
     * and it is not a deleted message, a system line, or one of this phone's own that is still
     * on its way or failed (the server has not seen those at all).
     *
     * Whether that deserves a mark depends on the conversation — in one that is end-to-end
     * encrypted it says "Not encrypted", in the bubble, on the chat's row and in a notification.
     */
    val reachedServerReadable: Boolean
        get() = when {
            encrypted || unreadable -> false
            deleted || systemEvent -> false
            isMine && (failed || state == DeliveryState.Sending) -> false
            else -> true
        }

    /**
     * This message as one line of text — a chat-list row, or the quote inside a reply.
     *
     * The list already draws a type icon, so the words carry what the icon cannot: a voice
     * note's length, a photo's caption, a document's name. Everything that needs to describe a
     * message goes through here, which is why the list, the reply quote and the message
     * preview can no longer drift apart.
     */
    fun snippet(): String = render().withoutKindMarkers()

    private fun render(): String = when {
        deleted -> "This message was deleted"
        viewOnce && !viewedAt.isNullOrBlank() -> "Opened"
        viewOnce && kind == MessageKind.Video -> "View-once video"
        viewOnce -> "View-once photo"
        kind == MessageKind.Poll -> parsePollSummary(text)?.let { "Poll · ${it.question}" } ?: "Poll"
        kind == MessageKind.Voice ->
            durationLabel?.takeIf { it.isNotBlank() }?.let { "Voice message ($it)" } ?: "Voice message"
        kind == MessageKind.Photo -> labelled("Photo")
        kind == MessageKind.Video -> labelled("Video")
        kind == MessageKind.Document ->
            fileName?.takeIf { it.isNotBlank() }?.let { "Document · $it" } ?: "Document"
        kind == MessageKind.Location -> "Location"
        else -> oneLine(text)
    }

    private fun labelled(label: String): String {
        val caption = oneLine(text)
        return if (caption.isBlank()) label else "$label · $caption"
    }

    private fun oneLine(raw: String): String = raw.replace(SNIPPET_WHITESPACE, " ").trim()
}

/** Where a call on screen currently is. */
enum class CallState {
    /** The other side's phone is ringing (or ours is). */
    Ringing,

    /** Answered and negotiated, waiting for ICE/DTLS to finish — "Connecting…". */
    Connecting,

    /** Media is actually flowing: this is the only state where audio exists. */
    Live,

    /** Over, for one of the reasons in [ActiveCall.note]. */
    Ended
}

/**
 * One call, as the call screen shows it.
 *
 * Every field is decided by the server or by the media engine — the id comes from
 * `POST /calls`, [state] moves on `call:answered` / `call:ended` / ICE, and [startedAt] is the
 * moment media connected, so the timer counts from the truth rather than from a local
 * animation. [localVideo] / [remoteVideo] are the engine's, not the intent: a video call whose
 * camera failed says so instead of showing a black rectangle.
 */
@Immutable
data class ActiveCall(
    val id: String,
    val peerId: String,
    val peerName: String,
    val peerAvatarUrl: String? = null,
    val isVideo: Boolean = false,
    /** True when the other person called us — the screen offers Answer/Decline. */
    val incoming: Boolean = false,
    val state: CallState = CallState.Ringing,
    /** `System.currentTimeMillis()` of the media connect; 0 until [CallState.Live]. */
    val startedAt: Long = 0L,
    /** How it finished ("Declined", "Missed", "Couldn't connect"), shown before closing. */
    val note: String? = null,
    val micMuted: Boolean = false,
    val speakerOn: Boolean = false,
    /** The engine is publishing our camera. */
    val localVideo: Boolean = false,
    /** The far end's camera is arriving. */
    val remoteVideo: Boolean = false,
    val frontCamera: Boolean = true,
    /** Why media is missing, when it is — the call still runs as signalling-only. */
    val mediaError: String? = null,
    /**
     * ICE dropped after the call was live and we are waiting for it to come back.
     *
     * Distinct from [CallState.Connecting] on purpose: the call is *not* over, the timer keeps
     * running, and the screen says "Reconnecting…" instead of pretending everything is fine.
     * Only after the grace period does it become "Connection lost".
     */
    val reconnecting: Boolean = false,

    /**
     * Outgoing call parked on the silent "Calling…" screen because the other person is
     * offline. The server flips the call to ringing the moment they come online
     * (`call:ringing`), which clears this and starts the ringback + ring clock. While
     * true, no ring timeout runs — the screen stays until the user hangs up.
     */
    val awaitingCallee: Boolean = false,
    /** The [note] is bad news (the busy line), so the overlay colours it as an alert. */
    val alertNote: Boolean = false,

    /**
     * The phone's own bandwidth reading says the line is thin (fair or poor), so the camera has
     * been given a smaller budget and the screen says so — quietly, under the name.
     */
    val weakNetwork: Boolean = false
) {
    val answered: Boolean get() = state == CallState.Connecting || state == CallState.Live
}

/** A row in the Chats tab. *//** A row in the Chats tab. */
@Immutable
@Serializable
data class Chat(
    val id: String,
    val title: String,
    val avatarEmoji: String? = null,
    /** Server-hosted profile photo, when the account has one. */
    val avatarUrl: String? = null,
    val isOnline: Boolean = false,
    val isGroup: Boolean = false,
    val lastMessage: String = "",
    /**
     * Who wrote the newest message in a **group**, for the chat list.
     *
     * The prefix used to be baked into [lastMessage] as plain text, so "Zaid: ok" and "ok" were
     * the same grey string. Split out, the row can set the name apart from what was actually
     * said — which is the difference between a list you scan and one you read line by line.
     * Null for 1:1 chats, where the name is the title, and for system rows ("Zaid joined").
     */
    val lastMessageSender: String? = null,
    val lastMessageAt: Long = 0L,
    val lastMessageKind: MessageKind = MessageKind.Text,
    val lastMessageMine: Boolean = false,
    val lastMessageState: DeliveryState? = null,
    /**
     * The newest message never reached the server.
     *
     * The list used to keep showing a sending tick for a message that had already given up, so
     * the row said "sent" while the bubble inside said "not sent". A failed send now reads as
     * failed in both places.
     */
    val lastMessageFailed: Boolean = false,
    /**
     * The newest message is somebody's words that the server could read: it was not sealed, and
     * it is not a system line, a deleted message or one of this phone's own still on its way.
     *
     * The row keeps the fact and nothing else. Whether it deserves "Not encrypted" in front of
     * the preview depends on whether the chat is encrypted on this phone, which the list knows
     * and this row does not (see `chatListMark`).
     */
    val lastMessageUnsealed: Boolean = false,
    val unreadCount: Int = 0,
    val isTyping: Boolean = false,
    val isRecording: Boolean = false,
    /**
     * Who is typing, for group chats.
     *
     * The worker sends it (`groups.ts:575` → `{ type:'group-typing', group_id, sender_id,
     * is_typing }`) but only the boolean was kept, so the UI had to *guess* the name — it
     * credited whoever spoke last. Null for 1:1 chats, where the other side is implicit.
     */
    val typingUserId: String? = null,
    val pinned: Boolean = false,
    val muted: Boolean = false
)

/**
 * A status quoted into a chat: what the composer shows above the input and what the
 * message keeps so the other side can tap back into that exact update.
 *
 * Only the reference travels with the message (`status_ref`) — the status itself
 * (picture, text, key) is fetched from the status store, so nothing private is
 * copied into the message row.
 */
@Immutable
data class StatusQuote(
    /** The status update being answered — its `id`. */
    val statusId: String,
    /** `text`, `image` or `video`: the label on the quote card. */
    val type: String = "text",
    /** Who posted it, for the strip above the composer. */
    val authorName: String = ""
)

/** Status (24h story) entry — cached for offline. */
@Serializable
@Immutable
data class StatusUpdate(
    val id: String,
    val authorName: String,
    val avatarEmoji: String? = null,
    /** Server-hosted profile photo of the author, when they have one. */
    val avatarUrl: String? = null,
    /** Author's user id — needed to mute them (`POST /status/mute`). */
    val authorId: String = "",
    val caption: String,
    val timestamp: Long,
    val viewed: Boolean,
    val isMine: Boolean = false,
    /** `text`, `image` or `video`, straight from the server row. */
    val contentType: String = "text",
    /** The picture itself, when this is a photo status (`content_url`). */
    val contentUrl: String? = null,
    /**
     * Small preview of a photo/video status (`thumbnail_url`), shown while the full media
     * arrives. Null for older posts made before thumbnails were sent.
     */
    val thumbnailUrl: String? = null,
    /** How many other people have seen it — only ever non-zero for my own. */
    val viewCount: Int = 0,
    /**
     * When this update stops being visible (`expires_at` on the server row).
     *
     * The field has always come down with every status and was thrown away, which is why even
     * your own status could not say "6 hours left" — the one piece of information a status author
     * actually wants.
     */
    val expiresAt: Long = 0L,
    /** Text status background, as the hex string the composer chose (`background_color`). */
    val backgroundColor: String? = null,
    /** Text status font: `sans`, `serif` or `mono` (`font_style`). */
    val fontStyle: String? = null,
    /** Length of a video status in milliseconds, when the author's device sent one. */
    val durationMs: Long = 0L,
    /**
     * True when the row carries an `e2ee_payload` — its bytes and text are
     * ciphertext that needs the per-status key. A viewer uses this to wait for
     * a key that is still being handed over (the hand-off lands just after the
     * row does) instead of treating a sealed status as an old plaintext one.
     */
    val e2ee: Boolean = false,
    /**
     * True when the row carried an `e2ee_payload` that this device could not
     * decrypt yet (missing key or unreadable payload). Prevents viewers from
     * treating an undecrypted text status as seen or blank.
     */
    val keyMissing: Boolean = false
)

/** One person who watched a status (`GET /status/:id/views`). */
data class StatusViewer(
    val id: String,
    val name: String,
    val avatarUrl: String? = null,
    val viewedAt: Long = 0L
)

/**
 * Somebody this account has blocked.
 *
 * Blocking is deliberately **non-destructive** here: the friendship row and both sides of the
 * message history stay exactly where they are, and unblocking puts everything back the way it
 * was — the WhatsApp/Telegram/Messenger model, where a block pauses a relationship instead of
 * deleting it. (The reference worker's `POST /friends/block` also runs
 * `DELETE FROM friendships`, which is why this app keeps the block on the device and never
 * calls that route.)
 */
@Immutable
@Serializable
data class BlockedContact(
    val id: String,
    val name: String,
    val avatarUrl: String? = null,
    /** When the block was applied; used only to keep the list stable in the UI. */
    val blockedAt: Long = 0L
)

/**
 * A message that still has to reach the server.
 *
 * The reference keeps exactly this queue in IndexedDB (`queuePendingMessage` /
 * `processPendingQueue`): a send is written down *before* it goes out, retried a few times with
 * backoff, and flushed again when the socket reconnects. Without it a send that lands in a dead
 * spot — the app is backgrounded, the token is being refreshed, the network blips — is simply
 * lost, which is what "my messages aren't going" means in practice.
 *
 * `client_message_id` makes every retry idempotent: the worker returns the existing row instead
 * of creating a second one, so resending the same entry is always safe.
 */
@Immutable
@Serializable
data class OutboxEntry(
    /** The id this device generated; becomes `client_message_id`. */
    val clientId: String,
    /** DM peer id, or group id when [isGroup]. */
    val chatId: String,
    val isGroup: Boolean = false,
    /** The account this message belongs to; never delivered from another sign-in. */
    val ownerId: String = "",
    val text: String,
    val type: String = "text",
    val mediaUrl: String? = null,
    val thumbnailUrl: String? = null,
    val duration: String? = null,
    val fileName: String? = null,
    val fileSize: String? = null,
    val replyTo: String? = null,
    /** A quoted status travelling with this message (see [Message.statusRef]). */
    val statusRef: String? = null,
    val statusType: String? = null,
    /**
     * A recorded voice clip that still has to be uploaded, as an absolute path inside
     * `filesDir/voice-out` (see `VoiceClipStore`).
     *
     * `mediaUrl` is empty until that upload succeeds, so delivery knows to do it first: a voice
     * note recorded with no network is queued with its audio, not thrown away. Entries written
     * by older builds simply have no path and are delivered the old way.
     */
    val localFile: String? = null,
    /** MIME type of [localFile] (`audio/mp4` from the recorder). */
    val mimeType: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** How many delivery attempts have failed so far. */
    val attempts: Int = 0
)

/** One row of a group's member list, straight from `GET /groups`'s `members[]`. */
@Immutable
@Serializable
data class GroupMember(
    val userId: String,
    val name: String,
    val avatarUrl: String? = null,
    /** `admin` or `member`. */
    val role: String = "member",
    val isMuted: Boolean = false
) {
    val isAdmin: Boolean get() = role == "admin"
}

/**
 * Group entry for the Groups tab.
 *
 * Serializable for the same reason [Friend] and [Message] are: the Groups tab is cached on
 * disk (`GroupListCache`), so it does not go blank the moment the app is opened without a
 * network.
 */
@Immutable
@Serializable
data class Group(
    val id: String,
    val name: String,
    val description: String,
    val memberCount: Int,
    val unreadCount: Int = 0,
    val avatarEmoji: String? = null,
    val lastActivity: String,
    val lastActivityAt: Long,
    /** The real member list the server sends — not a guess derived from the friend list. */
    val members: List<GroupMember> = emptyList(),
    /** Who created the group; only they may delete it. */
    val createdBy: String? = null,
    /** This account's role in the group, so the UI knows whether to offer admin actions. */
    val myRole: String? = null,
    /**
     * The newest message, which [lastActivity] quotes, is somebody's words that the server could
     * read (see [Message.reachedServerReadable]). The Groups tab says "Not encrypted" for it when
     * the group is encrypted on this phone.
     */
    val lastActivityUnsealed: Boolean = false
) {
    val iAmAdmin: Boolean get() = myRole == "admin"
}

/** Where a person sits in the friend graph, driving the Discover action buttons. */
@Serializable
enum class FriendRelation { Friend, Incoming, Outgoing, None }

/**
 * One row of the friend graph, as the Friends / Requests / Find tabs render it.
 *
 * Serializable because the graph is now cached on disk (`FriendGraphCache`): the Friends tab
 * has to survive a cold start with no network the same way the chat list does.
 */
@Immutable
@Serializable
data class Friend(
    val id: String,
    val name: String,
    val handle: String,
    val isOnline: Boolean,
    /** Server-hosted profile photo, when the account has one. */
    val avatarUrl: String? = null,
    val mutualFriends: Int = 0,
    val relation: FriendRelation = FriendRelation.None,
    val lastSeenAt: Long? = null,
    val requestedAt: Long? = null,
    val deleted: Boolean = false
) {
    /** Convenience used by the groups picker, which only cares about pending invites. */
    val requestIncoming: Boolean get() = relation == FriendRelation.Incoming
}

/** Call log row for the History tab. */
@Immutable
data class CallRecord(
    val id: String,
    val name: String,
    val personId: String = name.lowercase().replace(" ", "-"),
    val isVideo: Boolean,
    val isOutgoing: Boolean,
    val missed: Boolean,
    val timestamp: Long,
    val durationLabel: String? = null,
    val isGroup: Boolean = false
)

@Immutable
data class UserProfile(
    val fullName: String,
    val handle: String,
    val about: String,
    val phoneNumber: String,
    /**
     * The account's own photo, exactly as `GET /users/me` returns it.
     *
     * The picked-in-this-session bitmap ([com.nchat.app.data.repository.ProfileRepository.avatar])
     * only exists until the process dies, so without this the app fell back to initials on every
     * launch even though the server had the picture all along.
     */
    val avatarUrl: String? = null,
    /**
     * When this account may change its @handle again (ISO, from the server) and when it last did.
     * A username is unique and changeable once a week — see `UsernamePolicy`.
     */
    val usernameChangeAllowedAt: String? = null,
    val usernameLastChanged: String? = null
)

/** Newlines and runs of spaces have no place in a one-line snippet. */
private val SNIPPET_WHITESPACE = Regex("\\s+")

/**
 * The type emoji builds before 1.0.46 prefixed to a chat-list preview.
 *
 * `"🎤 Voice message (0:07)"`, `"📷 Photo"`, `"🎥 Video"`, `"📎 Document"`, `"📍 Location"` —
 * every one of those is drawn next to a type *icon* by the list itself, so the row showed two
 * glyphs for one message (two microphones for a single voice note, one of them an emoji). The
 * wording is gone from the code; these markers also have to be stripped from the previews an
 * older build wrote to the on-disk cache, or the double glyph survives the upgrade.
 */
private val KIND_MARKERS = listOf(
    "🎤", "🎙️", "🎙", "🎥", "📹", "📷", "📸", "📎", "📄", "📍", "🗺️", "🗺", "🖼️", "🖼"
)

/** This text without a leading type emoji, whatever whitespace sits around it. */
fun String.withoutKindMarkers(): String {
    var text = this
    var stripped = true
    while (stripped) {
        stripped = false
        val head = text.trimStart()
        for (marker in KIND_MARKERS) {
            if (head.startsWith(marker)) {
                text = head.removePrefix(marker)
                stripped = true
                break
            }
        }
    }
    return text.trimStart()
}
