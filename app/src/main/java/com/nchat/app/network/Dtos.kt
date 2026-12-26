package com.nchat.app.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire types for the Rust backend (`server/`), which is a port of the reference worker.
 *
 * The JSON is snake_case with a couple of deliberate legacy camelCase keys
 * (`fileName`, `fileSize`, `lastMessage`, `unreadCount`, `receiverIds`) — those are copied
 * from the reference front end and must stay character-for-character, so they appear here
 * exactly as the server sends them.
 *
 * Every field is nullable-or-defaulted on purpose: the client must survive a server that
 * grows a field or omits an empty one (the backend omits nulls entirely).
 */

// ---------------------------------------------------------------- auth & users

@Serializable
data class AuthResponse(
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
    val user: UserDto? = null,
)

@Serializable
data class ChangePasswordResponse(
    val success: Boolean = false,
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
)

@Serializable
data class ActiveSessionDto(
    val id: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("expires_at") val expiresAt: String = "",
    @SerialName("user_agent") val userAgent: String? = null,
    @SerialName("is_current") val isCurrent: Boolean = false,
)

@Serializable
data class SessionsEnvelope(val sessions: List<ActiveSessionDto> = emptyList())

@Serializable
data class RevokeOthersResponse(val success: Boolean = false, val revoked: Int = 0)

@Serializable
data class UserDto(
    val id: String = "",
    val email: String? = null,
    @SerialName("full_name") val fullName: String? = null,
    val username: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    val bio: String? = null,
    @SerialName("is_admin") val isAdmin: Boolean = false,
    @SerialName("is_online") val isOnline: Boolean = false,
    @SerialName("last_seen") val lastSeen: String? = null,
    @SerialName("username_last_changed") val usernameLastChanged: String? = null,
    @SerialName("username_change_allowed_at") val usernameChangeAllowedAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    /**
     * This account was deleted.
     *
     * The server keeps a scrubbed row so other people's conversations still resolve; this flag is
     * how the app knows to say "Deleted account" instead of showing a name that quietly lost its
     * picture — and to close the composer, because there is nobody to write to.
     */
    val deleted: Boolean = false,
)

@Serializable
data class UserEnvelope(val user: UserDto? = null)

@Serializable
data class ProfileEnvelope(val profile: UserDto? = null)

@Serializable
data class ProfilesEnvelope(val profiles: List<UserDto> = emptyList())

@Serializable
data class BlockedEnvelope(val blocked: List<UserDto> = emptyList())

@Serializable
data class AvailabilityEnvelope(val available: Boolean = false)

// ---------------------------------------------------------------- friends

@Serializable
data class FriendDto(val id: String = "", val profile: UserDto? = null)

@Serializable
data class FriendsEnvelope(val friends: List<FriendDto> = emptyList())

@Serializable
data class FriendRequestDto(
    val id: String = "",
    @SerialName("sender_id") val senderId: String = "",
    @SerialName("receiver_id") val receiverId: String = "",
    val status: String = "pending",
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("sender_profile") val senderProfile: UserDto? = null,
)

@Serializable
data class RequestsEnvelope(val requests: List<FriendRequestDto> = emptyList())

@Serializable
data class SentEnvelope(
    @SerialName("receiverIds") val receiverIds: List<String> = emptyList(),
    val requests: List<FriendRequestDto> = emptyList(),
)

// ---------------------------------------------------------------- messages

@Serializable
data class MessageDto(
    val id: String = "",
    @SerialName("sender_id") val senderId: String = "",
    @SerialName("receiver_id") val receiverId: String? = null,
    @SerialName("group_id") val groupId: String? = null,
    val content: String = "",
    val type: String = "text",
    @SerialName("media_url") val mediaUrl: String? = null,
    @SerialName("thumbnail_url") @Serializable(with = LenientString::class) val thumbnailUrl: String? = null,
    @SerialName("fileName") val fileName: String? = null,
    @SerialName("fileSize") val fileSize: String? = null,
    @Serializable(with = LenientString::class) val duration: String? = null,
    @SerialName("client_message_id") val clientMessageId: String? = null,
    @SerialName("reply_to") val replyTo: String? = null,
    @SerialName("status_ref") val statusRef: String? = null,
    @SerialName("status_type") val statusType: String? = null,
    @SerialName("delivered_at") val deliveredAt: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("view_once") val viewOnce: Boolean = false,
    @SerialName("viewed_at") val viewedAt: String? = null,
    @SerialName("is_read") val isRead: Boolean = false,
    @SerialName("is_edited") val isEdited: Boolean = false,
    @SerialName("edited_at") val editedAt: String? = null,
    @SerialName("is_deleted") val isDeleted: Boolean = false,
    @SerialName("deleted_for") val deletedFor: List<String> = emptyList(),
    val reactions: Map<String, List<String>> = emptyMap(),
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class MessagesEnvelope(val messages: List<MessageDto> = emptyList())

@Serializable
data class MessageEnvelope(val message: MessageDto? = null)

@Serializable
data class ChatDto(
    @SerialName("user_id") val userId: String = "",
    val status: String = "accepted",
    val profile: UserDto? = null,
    @SerialName("lastMessage") val lastMessage: MessageDto? = null,
    @SerialName("unreadCount") val unreadCount: Int = 0,
)

@Serializable
data class ChatsEnvelope(val chats: List<ChatDto> = emptyList())

@Serializable
data class ReactionsEnvelope(val reactions: Map<String, List<String>> = emptyMap())

@Serializable
data class DisappearingDto(
    @SerialName("ttl_seconds") val ttlSeconds: Int = 0,
    @SerialName("updated_by") val updatedBy: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class ViewOnceOpenedDto(
    val ok: Boolean = false,
    val id: String = "",
    @SerialName("viewed_at") val viewedAt: String? = null,
)

@Serializable
data class PollOptionDto(
    val index: Int = 0,
    val text: String = "",
    val count: Int = 0,
    @SerialName("voted_by_me") val votedByMe: Boolean = false,
    val voters: List<String> = emptyList(),
)

@Serializable
data class PollDto(
    val id: String = "",
    @SerialName("creator_id") val creatorId: String? = null,
    @SerialName("chat_type") val chatType: String = "dm",
    @SerialName("chat_id") val chatId: String = "",
    val question: String = "",
    val options: List<PollOptionDto> = emptyList(),
    @SerialName("total_votes") val totalVotes: Int = 0,
    @SerialName("allow_multiple") val allowMultiple: Boolean = false,
    @SerialName("closed_at") val closedAt: String? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("e2ee_enabled") val e2eeEnabled: Boolean = false,
    @SerialName("e2ee_key_id") val e2eeKeyId: String? = null,
)

@Serializable
data class PollEnvelope(
    val poll: PollDto? = null,
    @SerialName("message_id") val messageId: String? = null,
)

// ---------------------------------------------------------------- groups

@Serializable
data class GroupDto(
    val id: String = "",
    val name: String = "",
    val description: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("created_by") val createdBy: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    val members: List<GroupMemberDto> = emptyList(),
    @SerialName("lastMessage") val lastMessage: MessageDto? = null,
    @SerialName("unreadCount") val unreadCount: Int = 0,
)

@Serializable
data class GroupMemberDto(
    @SerialName("group_id") val groupId: String = "",
    @SerialName("user_id") val userId: String = "",
    val role: String = "member",
    @SerialName("is_muted") val isMuted: Boolean = false,
    @SerialName("joined_at") val joinedAt: String? = null,
    @SerialName("last_read_at") val lastReadAt: String? = null,
    val profile: UserDto? = null,
)

@Serializable
data class GroupsEnvelope(val groups: List<GroupDto> = emptyList())

@Serializable
data class GroupEnvelope(val group: GroupDto? = null)

@Serializable
data class MembersEnvelope(val members: List<GroupMemberDto> = emptyList())

// ---------------------------------------------------------------- statuses

@Serializable
data class StatusDto(
    val id: String = "",
    @SerialName("user_id") val userId: String = "",
    @SerialName("content_type") val contentType: String = "text",
    @SerialName("content_url") val contentUrl: String? = null,
    @SerialName("text_content") val textContent: String? = null,
    @SerialName("background_color") val backgroundColor: String? = null,
    @SerialName("font_style") val fontStyle: String? = null,
    @SerialName("thumbnail_url") val thumbnailUrl: String? = null,
    val duration: Long? = null,
    val caption: String? = null,
    val privacy: String = "contacts",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("expires_at") val expiresAt: String = "",
    @SerialName("view_count") val viewCount: Int = 0,
    @SerialName("viewed_by_me") val viewedByMe: Boolean = false,
    @SerialName("e2ee_payload") val e2eePayload: String? = null,
    // `GET /status/feed` flattens the author onto the row instead of nesting a profile.
    @SerialName("full_name") val fullName: String? = null,
    val username: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
)

@Serializable
data class StatusesEnvelope(
    val statuses: List<StatusDto> = emptyList(),
    /** Phase C: null on the last page (and from a server that predates cursors). */
    val nextCursor: String? = null
)

@Serializable
data class StatusEnvelope(val status: StatusDto? = null)

/** `DELETE /status/:id` — the row is gone even when its R2 media still needs cleanup. */
@Serializable
data class StatusDeleteResponse(
    val success: Boolean = false,
    @SerialName("media_cleanup_pending") val mediaCleanupPending: Boolean = false,
)

@Serializable
data class StatusViewDto(
    val id: String = "",
    @SerialName("status_id") val statusId: String = "",
    @SerialName("viewer_id") val viewerId: String = "",
    @SerialName("viewed_at") val viewedAt: String? = null,
    @SerialName("full_name") val fullName: String? = null,
    val username: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
)

@Serializable
data class ViewsEnvelope(val views: List<StatusViewDto> = emptyList())

/** `GET /status/muted` answers with bare user ids, not profiles. */
@Serializable
data class MutedEnvelope(val muted: List<String> = emptyList())

// ---------------------------------------------------------------- calls

@Serializable
data class CallDto(
    val id: String = "",
    @SerialName("caller_id") val callerId: String = "",
    @SerialName("receiver_id") val receiverId: String = "",
    @SerialName("call_type") val callType: String = "audio",
    val status: String = "ringing",
    val duration: Long? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("ended_at") val endedAt: String? = null,
    /**
     * The SDP that belongs to this call, as either an object (`call:incoming` carries what the
     * caller posted) or a JSON string (`GET /calls/history` reads it back out of the database).
     * Both shapes land here so the media layer never has to care which one it got.
     */
    @SerialName("offer_sdp") val offerSdp: kotlinx.serialization.json.JsonElement? = null,
    @SerialName("answer_sdp") val answerSdp: kotlinx.serialization.json.JsonElement? = null,
    @SerialName("e2ee_offer") val e2eeOffer: String? = null,
    @SerialName("e2ee_answer") val e2eeAnswer: String? = null,
    @SerialName("caller_profile") val callerProfile: UserDto? = null,
    @SerialName("receiver_profile") val receiverProfile: UserDto? = null,
    @SerialName("other_profile") val otherProfile: UserDto? = null,
)

@Serializable
data class CallEnvelope(
    val call: CallDto? = null,
    /**
     * Why the call is ringing — or not. `ringing`, `busy` (already on a call), `offline` (their
     * phone holds no socket, so nothing can reach it). Decided by the server; the app only chooses
     * the tone that goes with it.
     */
    val reason: String? = null
)

@Serializable
data class HistoryEnvelope(val history: List<CallDto> = emptyList())

/**
 * The answer to "how should this group call travel?" — see `POST /group-calls/:id/sfu`.
 *
 * `provider` is `mesh` while no SFU is configured, and `cloudflare` once one is. Everything is
 * optional so an older or partially configured server cannot break a call that is already running.
 */
/** One media section of the SFU's answer, and which publication it belongs to. */
@kotlinx.serialization.Serializable
data class SfuTrackDto(
    val mid: String? = null,
    val trackName: String? = null,
    val location: String? = null,
    val sessionId: String? = null,
    val status: String? = null,
    val errorCode: String? = null,
    val errorDescription: String? = null
)

/**
 * The SFU's reply to `tracks/new` or `renegotiate`.
 *
 * `requiresImmediateRenegotiation` is the part that bites: when it is true the answer has to be
 * turned around immediately, because the SFU is waiting for the other side's description before it
 * will carry media on the new section.
 */
@kotlinx.serialization.Serializable
data class SfuTracksEnvelope(
    val sessionDescription: SfuSessionDescriptionDto? = null,
    val tracks: List<SfuTrackDto> = emptyList(),
    val requiresImmediateRenegotiation: Boolean = false
)

@kotlinx.serialization.Serializable
data class SfuSessionDescriptionDto(val type: String = "", val sdp: String = "")

/** Where to find somebody's stream: the publisher's session id and the names it announced. */
@kotlinx.serialization.Serializable
data class SfuPublicationDto(
    val userId: String = "",
    val sessionId: String = "",
    val tracks: List<String> = emptyList()
)

@kotlinx.serialization.Serializable
data class SfuPublicationsEnvelope(
    val provider: String = "mesh",
    val publications: List<SfuPublicationDto> = emptyList()
)

@kotlinx.serialization.Serializable
data class GroupSfuEnvelope(
    val provider: String = "mesh",
    val appId: String? = null,
    val sessionId: String? = null,
    val reason: String? = null
)

@Serializable
data class IceServersEnvelope(
    @SerialName("iceServers") val iceServers: kotlinx.serialization.json.JsonElement? = null,
)

@Serializable
data class GroupCallInfoDto(
    val id: String = "",
    @SerialName("group_id") val groupId: String = "",
    @SerialName("caller_id") val callerId: String? = null,
    @SerialName("call_type") val callType: String = "audio",
    val status: String = "active",
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("ended_at") val endedAt: String? = null,
    @SerialName("group_name") val groupName: String? = null,
    @SerialName("group_avatar_url") val groupAvatarUrl: String? = null,
)

@Serializable
data class GroupCallParticipantDto(
    @SerialName("user_id") val userId: String = "",
    val state: String = "joined",
    /** Nested profile (1:1 call history shape). */
    val profile: UserDto? = null,
    /**
     * The worker's group-call routes flatten the name onto the participant (`SELECT user_id,
     * full_name, avatar_url …`) instead of nesting a profile — read both, because the client
     * should not care which of the two the server picked.
     */
    @SerialName("full_name") val fullName: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
)

@Serializable
data class GroupCallEnvelope(
    val call: GroupCallInfoDto? = null,
    val participants: List<GroupCallParticipantDto> = emptyList(),
)

// ---------------------------------------------------------------- media & privacy

@Serializable
data class MediaDto(
    val id: String = "",
    val url: String = "",
    val key: String = "",
    @SerialName("media_type") val mediaType: String = "document",
    @SerialName("file_name") val fileName: String? = null,
    @SerialName("file_size") val fileSize: Long? = null,
)

/** The server sends `read_receipts` / `online_status_enabled` as 0/1, like D1 did. */
@Serializable
data class PrivacySettingsDto(
    @SerialName("user_id") val userId: String = "",
    @SerialName("last_seen_visibility") val lastSeenVisibility: String = "everyone",
    @SerialName("profile_photo_visibility") val profilePhotoVisibility: String = "everyone",
    @SerialName("about_visibility") val aboutVisibility: String = "everyone",
    @SerialName("status_visibility") val statusVisibility: String = "contacts",
    @SerialName("read_receipts") val readReceipts: Int = 1,
    @SerialName("online_status_enabled") val onlineStatusEnabled: Int = 1,
) {
    val showsReadReceipts: Boolean get() = readReceipts != 0
    val showsOnlineStatus: Boolean get() = onlineStatusEnabled != 0
}

@Serializable
data class SettingsEnvelope(val settings: PrivacySettingsDto? = null)

@Serializable
data class SuccessEnvelope(val success: Boolean = false)

// ---------------------------------------------------------------- e2ee keys
// Public key material only, as base64 SubjectPublicKeyInfo.

@Serializable
data class OneTimePrekeyDto(@SerialName("public_key") val publicKey: String = "")

/** `GET /keys/bundle/:userId` — what it takes to start a sealed conversation with that user. */
@Serializable
data class BundleDto(
    @SerialName("identity_public_key") val identityPublicKey: String = "",
    @SerialName("signed_prekey_public") val signedPrekeyPublic: String = "",
    @SerialName("signed_prekey_signature") val signedPrekeySignature: String = "",
    @SerialName("one_time_prekey") val oneTimePrekey: OneTimePrekeyDto? = null,
)

/** `GET /groups/:id/roster` — the other members, their keys, and who holds the chain that was asked about. */
@Serializable
data class GroupRosterDto(
    val members: List<GroupRosterMemberDto> = emptyList(),
    val stale: Boolean = false,
)

@Serializable
data class GroupRosterMemberDto(
    @SerialName("user_id") val userId: String = "",
    @SerialName("identity_key") val identityKey: String? = null,
    @SerialName("has_key") val hasKey: Boolean = false,
    /** They were handed the chain and said that envelope does not open on their phone. */
    val again: Boolean = false,
)

/** `POST /groups/:id/keys/fetch` — the sealed envelopes that hand this phone the chains it asked for. */
@Serializable
data class GroupKeysDto(val keys: List<GroupKeyDto> = emptyList())

@Serializable
data class GroupKeyDto(
    @SerialName("sender_id") val senderId: String = "",
    @SerialName("chain_id") val chainId: String = "",
    val envelope: String = "",
)

/** `GET /keys/prekeys` — the identity key this account has registered and the one-time prekeys it has left. */
@Serializable
data class KeyStatusDto(
    val remaining: Int = 0,
    @SerialName("identity_public_key") val identityPublicKey: String? = null,
)

// ── Remaining E2EE surfaces (profile, status, poll, calls SFrame) ──────────────

@Serializable
data class EnvelopeDto(
    val envelope: String = "",
    @SerialName("recipient_identity_key") val recipientIdentityKey: String? = null,
    @SerialName("owner_id") val ownerId: String? = null,
    @SerialName("status_id") val statusId: String? = null,
    @SerialName("poll_id") val pollId: String? = null,
)

@Serializable
data class StatusKeysEnvelope(val keys: List<StatusKeyDto> = emptyList())
@Serializable
data class StatusKeyDto(@SerialName("status_id") val statusId: String = "", val envelope: String = "")
@Serializable
data class StatusKeyDistributeResponse(
    val success: Boolean = true,
    val skipped: Int = 0,
    @SerialName("identity_changed") val identityChanged: List<String> = emptyList(),
)
@Serializable
data class CallKeysEnvelope(val keys: List<CallKeyDto> = emptyList())
@Serializable
data class CallKeyDto(@SerialName("sender_id") val senderId: String = "", val envelope: String = "")
@Serializable
data class E2eeStatusPayloadDto(@SerialName("e2ee_payload") val e2eePayload: String? = null)
