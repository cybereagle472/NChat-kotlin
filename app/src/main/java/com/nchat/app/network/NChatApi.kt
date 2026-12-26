package com.nchat.app.network

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Every endpoint of the Rust backend, one function each, returning the server's own types.
 *
 * Paths and bodies are copied from `server/src/routes/mod.rs`; nothing here renames a field,
 * because the app is supposed to speak the reference protocol byte-for-byte.
 */
class NChatApi(private val client: ApiClient) {

    val isConfigured: Boolean get() = client.isConfigured

    val socketRoot: String get() = client.socketRoot

    // ------------------------------------------------------------------ auth

    suspend fun signUp(email: String, password: String, fullName: String): AuthResponse =
        decode(
            client.post(
                "/auth/signup",
                body {
                    put("email", email)
                    put("password", password)
                    put("full_name", fullName)
                }
            )
        )

    suspend fun signIn(email: String, password: String): AuthResponse =
        decode(
            client.post(
                "/auth/login",
                body {
                    put("email", email)
                    put("password", password)
                }
            )
        )

    /**
     * Ends the session on the server. [identityPublicKey] names the end-to-end encryption
     * identity this phone is erasing with it, so the server stops handing those keys out.
     */
    suspend fun logout(refreshToken: String?, identityPublicKey: String? = null) {
        client.post(
            "/auth/logout",
            body {
                if (refreshToken != null) put("refresh_token", refreshToken)
                if (identityPublicKey != null) put("identity_public_key", identityPublicKey)
            }
        )
    }

    suspend fun me(): UserEnvelope = decode(client.get("/auth/me"))

    suspend fun changePassword(currentPassword: String, newPassword: String): ChangePasswordResponse =
        decode(
            client.post(
                "/auth/change-password",
                body {
                    put("current_password", currentPassword)
                    put("new_password", newPassword)
                }
            )
        )

    suspend fun sessions(refreshToken: String?): SessionsEnvelope =
        if (refreshToken.isNullOrBlank()) {
            decode(client.get("/auth/sessions"))
        } else {
            decode(client.post("/auth/sessions", body { put("refresh_token", refreshToken) }))
        }

    suspend fun revokeOtherSessions(refreshToken: String): RevokeOthersResponse =
        decode(
            client.post(
                "/auth/sessions/revoke-others",
                body { put("refresh_token", refreshToken) }
            )
        )

    suspend fun revokeSession(sessionId: String) {
        client.delete("/auth/sessions/$sessionId")
    }

    suspend fun deleteAccount(password: String) {
        client.post("/auth/delete-account", body { put("password", password) })
    }

    // ------------------------------------------------------------ e2ee keys
    // Public material only — the private halves never leave the device.

    suspend fun registerKeys(
        identityPublicKey: String,
        signedPrekeyPublic: String,
        signedPrekeySignature: String,
    ) {
        client.post(
            "/keys/register",
            body {
                put("identity_public_key", identityPublicKey)
                put("signed_prekey_public", signedPrekeyPublic)
                put("signed_prekey_signature", signedPrekeySignature)
            }
        )
    }

    /**
     * Has the server hand out a new signed prekey for [identityPublicKey],
     * which it does only while that is the account's registered identity key
     * — unlike [registerKeys], this never makes a phone the account's.
     * [KeyDirectory.Replacement.Refused] when another identity key, or none,
     * is registered (409); [KeyDirectory.Replacement.Unavailable] from a
     * server that does not have the route yet (404). Nothing changed in
     * either case. Any other failure propagates.
     */
    suspend fun replaceSignedPrekey(
        identityPublicKey: String,
        signedPrekeyPublic: String,
        signedPrekeySignature: String,
    ): KeyDirectory.Replacement = try {
        client.post(
            "/keys/signed-prekey",
            body {
                put("identity_public_key", identityPublicKey)
                put("signed_prekey_public", signedPrekeyPublic)
                put("signed_prekey_signature", signedPrekeySignature)
            }
        )
        KeyDirectory.Replacement.Done
    } catch (error: ApiException) {
        KeyDirectory.Replacement.ofRefusal(error.status) ?: throw error
    }

    /**
     * What it takes to start a sealed conversation with [userId]. A 404 means
     * that account has no keys (an older app), a 501 that the server has no
     * key directory at all; both read as null. Any other failure propagates:
     * a timeout must never look like "no keys".
     */
    suspend fun keyBundle(userId: String): BundleDto? = try {
        decode(client.get("/keys/bundle/$userId"))
    } catch (error: ApiException) {
        if (error.status == 404 || error.status == KEYS_NOT_SET_UP) null else throw error
    }

    suspend fun keyStatus(): KeyStatusDto = decode(client.get("/keys/prekeys"))

    /**
     * Adds one-time prekeys under [identityPublicKey]. False when the server
     * holds a different identity key for the account (409): another
     * installation has registered since.
     */
    suspend fun uploadPrekeys(identityPublicKey: String, publicKeys: List<String>): Boolean = try {
        client.post(
            "/keys/prekeys",
            body {
                put("identity_public_key", identityPublicKey)
                putJsonArray("public_keys") { publicKeys.forEach { add(it) } }
            },
        )
        true
    } catch (error: ApiException) {
        if (error.status == 409) false else throw error
    }


    // ----------------------------------------------------------------- users

    suspend fun myProfile(): ProfileEnvelope = decode(client.get("/users/me"))

    suspend fun updateMe(
        fullName: String? = null,
        username: String? = null,
        bio: String? = null,
        avatarUrl: String? = null,
    ): ProfileEnvelope = decode(
        client.patch(
            "/users/me",
            body {
                if (fullName != null) put("full_name", fullName)
                if (username != null) put("username", username)
                if (bio != null) put("bio", bio)
                if (avatarUrl != null) put("avatar_url", avatarUrl)
            }
        )
    )

    suspend fun usernameAvailable(username: String): AvailabilityEnvelope =
        decode(client.get("/users/username-available", mapOf("username" to username)))

    suspend fun searchUsers(query: String, limit: Int = 20): ProfilesEnvelope =
        decode(client.get("/users/search", mapOf("q" to query, "limit" to limit.toString())))

    suspend fun user(id: String): ProfileEnvelope = decode(client.get("/users/$id"))

    suspend fun allUsers(): ProfilesEnvelope = decode(client.get("/users"))

    suspend fun heartbeat() {
        client.post("/users/presence", body { })
    }

    // --------------------------------------------------------------- friends

    suspend fun friends(): FriendsEnvelope = decode(client.get("/friends"))

    suspend fun friendRequests(): RequestsEnvelope = decode(client.get("/friends/requests"))

    suspend fun sentRequests(): SentEnvelope = decode(client.get("/friends/sent"))

    suspend fun sendFriendRequest(receiverId: String) {
        client.post("/friends/request", body { put("receiver_id", receiverId) })
    }

    suspend fun respondToRequest(requestId: String, accept: Boolean) {
        client.post("/friends/$requestId/respond", body { put("accept", accept) })
    }

    suspend fun cancelRequest(requestId: String) {
        client.delete("/friends/request/$requestId")
    }

    suspend fun removeFriend(friendId: String) {
        client.delete("/friends/$friendId")
    }

    suspend fun blockUser(userId: String) {
        client.post("/friends/block", body { put("user_id", userId) })
    }

    suspend fun unblockUser(userId: String) {
        client.post("/friends/unblock", body { put("user_id", userId) })
    }

    suspend fun blockedUsers(): BlockedEnvelope = decode(client.get("/friends/blocked"))

    // -------------------------------------------------------------- messages

    suspend fun conversation(
        otherId: String,
        before: String? = null,
        limit: Int = 100,
    ): MessagesEnvelope = decode(
        client.get(
            "/messages/with/$otherId",
            buildMap {
                put("limit", limit.toString())
                if (before != null) put("before", before)
            }
        )
    )

    suspend fun chats(): ChatsEnvelope = decode(client.get("/messages/chats"))

    /** Hide every message in a direct thread for the current account only. */
    suspend fun clearConversation(otherId: String) {
        client.post("/messages/with/$otherId/delete-for-me")
    }

    suspend fun sendMessage(
        receiverId: String,
        content: String,
        type: String = "text",
        clientMessageId: String? = null,
        replyTo: String? = null,
        mediaUrl: String? = null,
        thumbnailUrl: String? = null,
        duration: String? = null,
        fileName: String? = null,
        fileSize: String? = null,
        viewOnce: Boolean = false,
        /** For a sealed message (`type = "e2ee"`): the identity key its envelope was sealed for. */
        recipientIdentityKey: String? = null,
        /** A quoted status: its id (`status_ref`) and kind (`status_type`) — see Message.statusRef. */
        statusRef: String? = null,
        statusType: String? = null,
    ): MessageEnvelope = decode(
        client.post(
            "/messages",
            body {
                keepsNoFileKey(content, mediaUrl, thumbnailUrl)
                put("receiver_id", receiverId)
                put("content", content)
                put("type", type)
                if (recipientIdentityKey != null) put("recipient_identity_key", recipientIdentityKey)
                if (clientMessageId != null) put("client_message_id", clientMessageId)
                if (replyTo != null) put("reply_to", replyTo)
                if (statusRef != null) put("status_ref", statusRef)
                if (statusType != null) put("status_type", statusType)
                if (mediaUrl != null) put("media_url", mediaUrl)
                if (thumbnailUrl != null) put("thumbnail_url", thumbnailUrl)
                if (duration != null) put("duration", duration)
                if (fileName != null) put("fileName", fileName)
                if (fileSize != null) put("fileSize", fileSize)
                if (viewOnce) put("view_once", true)
            }
        )
    )

    suspend fun getDisappearingTimer(otherId: String): DisappearingDto =
        decode(client.get("/messages/disappearing/$otherId"))

    suspend fun setDisappearingTimer(otherId: String, ttlSeconds: Int): DisappearingDto =
        decode(client.put("/messages/disappearing/$otherId", body { put("ttl_seconds", ttlSeconds) }))

    suspend fun openViewOnceMessage(messageId: String): ViewOnceOpenedDto =
        decode(client.post("/messages/$messageId/view-once", body { put("downloaded", true) }))

    suspend fun createPoll(
        chatType: String,
        chatId: String,
        question: String,
        options: List<String>,
        allowMultiple: Boolean = false,
    ): PollEnvelope = decode(
        client.post(
            "/polls",
            body {
                put("chat_type", chatType)
                put("chat_id", chatId)
                put("question", question)
                put("options", kotlinx.serialization.json.JsonArray(options.map { kotlinx.serialization.json.JsonPrimitive(it) }))
                put("allow_multiple", allowMultiple)
            }
        )
    )

    suspend fun getPoll(pollId: String): PollEnvelope =
        decode(client.get("/polls/$pollId"))

    suspend fun votePoll(pollId: String, optionIndices: List<Int>): PollEnvelope = decode(
        client.post(
            "/polls/$pollId/vote",
            body {
                put(
                    "option_indices",
                    kotlinx.serialization.json.JsonArray(optionIndices.map { kotlinx.serialization.json.JsonPrimitive(it) })
                )
            }
        )
    )

    suspend fun closePoll(pollId: String): PollEnvelope =
        decode(client.post("/polls/$pollId/close"))

    /** [recipientIdentityKey] accompanies the new envelope of a sealed message, and only that. */
    suspend fun editMessage(id: String, content: String, recipientIdentityKey: String? = null): MessageEnvelope =
        decode(
            client.patch(
                "/messages/$id",
                body {
                    put("content", content)
                    if (recipientIdentityKey != null) put("recipient_identity_key", recipientIdentityKey)
                },
            )
        )

    suspend fun deleteMessage(id: String) {
        client.delete("/messages/$id")
    }

    suspend fun deleteMessageForMe(id: String) {
        client.post("/messages/$id/delete-for-me")
    }

    suspend fun reactToMessage(id: String, emoji: String, on: Boolean): ReactionsEnvelope =
        decode(client.post("/messages/$id/reaction", body { put("emoji", emoji); put("on", on) }))

    suspend fun markConversationDelivered(senderId: String) {
        client.post("/messages/delivered", body { put("sender_id", senderId) })
    }

    suspend fun markConversationRead(senderId: String) {
        client.post("/messages/mark-read", body { put("sender_id", senderId) })
    }

    suspend fun sendTyping(receiverId: String, isTyping: Boolean) {
        client.post(
            "/messages/typing",
            body {
                put("receiver_id", receiverId)
                put("is_typing", isTyping)
            }
        )
    }

    suspend fun sendRecording(receiverId: String, isRecording: Boolean) {
        client.post(
            "/messages/recording",
            body {
                put("receiver_id", receiverId)
                put("is_recording", isRecording)
            }
        )
    }

    // ---------------------------------------------------------------- groups

    suspend fun groups(): GroupsEnvelope = decode(client.get("/groups"))

    suspend fun group(id: String): GroupEnvelope = decode(client.get("/groups/$id"))

    suspend fun createGroup(
        name: String,
        description: String? = null,
        memberIds: List<String> = emptyList(),
    ): GroupEnvelope = decode(
        client.post(
            "/groups",
            body {
                put("name", name)
                if (description != null) put("description", description)
                if (memberIds.isNotEmpty()) {
                    putJsonArray("memberIds") { memberIds.forEach { add(it) } }
                }
            }
        )
    )

    suspend fun updateGroup(
        id: String,
        name: String? = null,
        description: String? = null,
        avatarUrl: String? = null,
    ): GroupEnvelope = decode(
        client.patch(
            "/groups/$id",
            body {
                if (name != null) put("name", name)
                if (description != null) put("description", description)
                if (avatarUrl != null) put("avatar_url", avatarUrl)
            }
        )
    )

    suspend fun deleteGroup(id: String) {
        client.delete("/groups/$id")
    }

    suspend fun addGroupMembers(id: String, memberIds: List<String>): GroupEnvelope =
        decode(
            client.post(
                "/groups/$id/members",
                body { putJsonArray("memberIds") { memberIds.forEach { add(it) } } }
            )
        )

    suspend fun removeGroupMember(id: String, userId: String) {
        client.delete("/groups/$id/members/$userId")
    }

    suspend fun leaveGroup(id: String) {
        client.post("/groups/$id/leave")
    }

    suspend fun setMemberRole(id: String, userId: String, role: String) {
        client.patch("/groups/$id/members/$userId", body { put("role", role) })
    }

    suspend fun muteGroup(id: String, muted: Boolean) {
        client.patch("/groups/$id/mute", body { put("muted", muted) })
    }

    suspend fun groupMessages(
        id: String,
        before: String? = null,
        limit: Int = 100,
    ): MessagesEnvelope = decode(
        client.get(
            "/groups/$id/messages",
            buildMap {
                put("limit", limit.toString())
                if (before != null) put("before", before)
            }
        )
    )

    suspend fun sendGroupMessage(
        groupId: String,
        content: String,
        type: String = "text",
        clientMessageId: String? = null,
        replyTo: String? = null,
        mediaUrl: String? = null,
        thumbnailUrl: String? = null,
        duration: String? = null,
        /** For a sealed message (`type = "e2ee"`): the id of the sender's chain it was sealed with. */
        chainId: String? = null,
    ): MessageEnvelope = decode(
        client.post(
            "/groups/$groupId/messages",
            body {
                keepsNoFileKey(content, mediaUrl, thumbnailUrl)
                put("content", content)
                put("type", type)
                if (chainId != null) put("chain_id", chainId)
                if (clientMessageId != null) put("client_message_id", clientMessageId)
                if (replyTo != null) put("reply_to", replyTo)
                if (mediaUrl != null) put("media_url", mediaUrl)
                if (thumbnailUrl != null) put("thumbnail_url", thumbnailUrl)
                if (duration != null) put("duration", duration)
            }
        )
    )

    // -------------------------------------------------- sealed group messages

    /**
     * The other members of a group and the keys they have registered; with [chainId], also who
     * holds that chain of this phone's, and whether somebody holds it who should not.
     */
    suspend fun groupRoster(groupId: String, chainId: String?): GroupRosterDto =
        decode(client.get("/groups/$groupId/roster", if (chainId != null) mapOf("chain" to chainId) else emptyMap()))

    /** Hands this phone's chain [chainId] to members: one sealed envelope each, kept for that member alone. */
    suspend fun handOverGroupKeys(groupId: String, chainId: String, keys: List<GroupKey>) {
        client.post(
            "/groups/$groupId/keys",
            body {
                put("chain_id", chainId)
                putJsonArray("keys") {
                    keys.forEach { key ->
                        add(
                            buildJsonObject {
                                put("recipient_id", key.recipientId)
                                put("recipient_identity_key", key.recipientIdentity)
                                put("envelope", key.envelope)
                            }
                        )
                    }
                }
            }
        )
    }

    /** The envelopes that hand this phone the chains in [wanted]; a chain the server has none for is simply absent. */
    suspend fun fetchGroupKeys(groupId: String, wanted: List<GroupKeyRef>): List<GroupKeyDto> {
        val answer: GroupKeysDto = decode(
            client.post(
                "/groups/$groupId/keys/fetch",
                body {
                    putJsonArray("wanted") {
                        wanted.forEach { ref ->
                            add(
                                buildJsonObject {
                                    put("sender_id", ref.senderId)
                                    put("chain_id", ref.chainId)
                                }
                            )
                        }
                    }
                }
            )
        )
        return answer.keys
    }

    /**
     * Tells the server that the envelope which was to hand this phone the chain [chainId] of
     * [senderId] does not open here, so that [senderId] hands it over once more.
     */
    suspend fun askGroupKeyAgain(groupId: String, senderId: String, chainId: String) {
        client.post(
            "/groups/$groupId/keys/again",
            body {
                put("sender_id", senderId)
                put("chain_id", chainId)
            }
        )
    }

    suspend fun deleteGroupMessageForMe(messageId: String) {
        client.post("/groups/messages/$messageId/delete-for-me")
    }

    suspend fun deleteGroupMessageForEveryone(messageId: String) {
        client.post("/groups/messages/$messageId/delete-for-everyone")
    }

    suspend fun reactToGroupMessage(messageId: String, emoji: String, on: Boolean): ReactionsEnvelope =
        decode(client.post("/groups/messages/$messageId/reaction", body { put("emoji", emoji); put("on", on) }))

    suspend fun sendGroupTyping(groupId: String, isTyping: Boolean) {
        client.post(
            "/groups/$groupId/typing",
            body { put("is_typing", isTyping) }
        )
    }

    suspend fun sendGroupRecording(groupId: String, isRecording: Boolean) {
        client.post(
            "/groups/$groupId/recording",
            body { put("is_recording", isRecording) }
        )
    }

    suspend fun markGroupRead(groupId: String) {
        client.post("/groups/$groupId/read")
    }

    // -------------------------------------------------------------- statuses

    suspend fun myStatuses(): StatusesEnvelope = decode(client.get("/status/mine"))

    /**
     * The feed, paged (Phase C): pass `""` for the first page and keep passing
     * the returned `nextCursor` until it comes back null. A null cursor keeps
     * the pre-cursor behaviour — the full list in one response.
     */
    suspend fun statusFeed(cursor: String? = null): StatusesEnvelope {
        val path = if (cursor == null) "/status/feed"
        else "/status/feed?cursor=" + java.net.URLEncoder.encode(cursor, "UTF-8")
        return decode(client.get(path))
    }

    /** Muted authors' statuses — the "Muted updates" section (WhatsApp's list). */
    suspend fun mutedStatusFeed(): StatusesEnvelope = decode(client.get("/status/muted-feed"))

    suspend fun createStatus(
        textContent: String,
        contentType: String = "text",
        backgroundColor: String? = null,
        caption: String? = null,
        privacy: String = "contacts",
        contentUrl: String? = null,
        thumbnailUrl: String? = null,
        fontStyle: String? = null,
        durationMs: Long = 0L,
        audienceIds: List<String> = emptyList(),
        /** Idempotency key: a retry with the same id returns the row that already exists. */
        clientId: String? = null,
    ): StatusEnvelope = decode(
        client.post(
            "/status",
            body {
                keepsNoFileKey(textContent, contentUrl, caption)
                put("content_type", contentType)
                put("text_content", textContent)
                put("privacy", privacy)
                if (audienceIds.isNotEmpty()) putJsonArray("audience_ids") { audienceIds.forEach { add(it) } }
                if (backgroundColor != null) put("background_color", backgroundColor)
                if (caption != null) put("caption", caption)
                if (contentUrl != null) put("content_url", contentUrl)
                if (thumbnailUrl != null) put("thumbnail_url", thumbnailUrl)
                // Both columns exist on the row; sending them is what makes a text status keep
                // its colour and font for everybody who opens it, not just its author.
                if (fontStyle != null) put("font_style", fontStyle)
                // A video always states its length — the server refuses one that does not.
                if (durationMs > 0 || contentType == "video") put("duration", durationMs)
                if (clientId != null) put("client_id", clientId)
            }
        )
    )

    suspend fun viewStatus(id: String) {
        client.post("/status/$id/view")
    }

    suspend fun statusViews(id: String): ViewsEnvelope = decode(client.get("/status/$id/views"))

    suspend fun deleteStatus(id: String): StatusDeleteResponse {
        val response = decode<StatusDeleteResponse>(client.delete("/status/$id"))
        if (!response.success) throw IllegalStateException("The server did not confirm status deletion")
        return response
    }

    suspend fun muteStatus(mutedUserId: String) {
        client.post("/status/mute", body { put("muted_user_id", mutedUserId) })
    }

    suspend fun unmuteStatus(mutedUserId: String) {
        client.delete("/status/mute/$mutedUserId")
    }

    suspend fun mutedStatuses(): MutedEnvelope = decode(client.get("/status/muted"))

    // ----------------------------------------------------------------- calls

    suspend fun turnCredentials(): IceServersEnvelope = decode(client.get("/calls/turn-credentials"))

    suspend fun callHistory(limit: Int = 50): HistoryEnvelope =
        decode(client.get("/calls/history", mapOf("limit" to limit.toString())))

    suspend fun startCall(
        receiverId: String,
        callType: String,
        offerSdp: JsonElement? = null,
    ): CallEnvelope = decode(
        client.post(
            "/calls",
            body {
                put("receiver_id", receiverId)
                put("call_type", callType)
                if (offerSdp != null) put("offer_sdp", offerSdp)
            }
        )
    )

    suspend fun signalCall(id: String, payload: JsonObject) {
        client.post(
            "/calls/$id/signal",
            buildJsonObject { payload.forEach { (key, value) -> put(key, value) } }
        )
    }

    suspend fun answerCall(id: String, answerSdp: JsonElement?) {
        client.post("/calls/$id/answer", body { if (answerSdp != null) put("answer_sdp", answerSdp) })
    }

    /**
     * One anonymous line about a finished call: what the network did, never what was said.
     *
     * Deliberately quiet — the caller ignores the response, so a reporting failure can never
     * affect a call.
     */
    /**
     * Which transport this group call should use.
     *
     * `mesh` means direct connections between the phones, which is what the app does today and what
     * it keeps doing when no SFU is configured. `cloudflare` carries a session id the phone joins;
     * the app secret stays on the server.
     */
    suspend fun groupSfu(callId: String): GroupSfuEnvelope =
        decode(client.post("/group-calls/$callId/sfu"))

    // --- the SFU, relayed through the worker because the app secret must never be in an APK ------

    /** Publish or subscribe: `{sessionId, sessionDescription?, tracks:[…]}` (Cloudflare's shape). */
    suspend fun sfuTracks(callId: String, body: kotlinx.serialization.json.JsonObject): SfuTracksEnvelope =
        decode(client.post("/group-calls/$callId/sfu/tracks", body))

    /** Hand the SFU the answer to an offer it made. */
    suspend fun sfuRenegotiate(callId: String, body: kotlinx.serialization.json.JsonObject): SfuTracksEnvelope =
        decode(client.put("/group-calls/$callId/sfu/renegotiate", body))

    /** Tell the SFU to stop carrying these tracks. The answer is not needed, only that it landed. */
    suspend fun sfuClose(callId: String, body: kotlinx.serialization.json.JsonObject): String =
        client.put("/group-calls/$callId/sfu/close", body)

    /** Announce "this is my session, these are my tracks" so the others can subscribe. */
    suspend fun sfuPublish(callId: String, sessionId: String, tracks: List<String>) = run {
        client.post(
            "/group-calls/$callId/sfu/publish",
            kotlinx.serialization.json.buildJsonObject {
                put("sessionId", kotlinx.serialization.json.JsonPrimitive(sessionId))
                put(
                    "tracks",
                    kotlinx.serialization.json.JsonArray(
                        tracks.map { kotlinx.serialization.json.JsonPrimitive(it) }
                    )
                )
            }
        )
        Unit
    }

    /** Everybody else's session ids — the directory a subscriber needs. */
    suspend fun sfuPublications(callId: String): SfuPublicationsEnvelope =
        decode(client.get("/group-calls/$callId/sfu/publications"))

    suspend fun reportCallQuality(
        callId: String?,
        callType: String,
        durationSeconds: Long,
        codec: String,
        relay: Boolean,
        outboundKbps: Int,
        inboundKbps: Int,
        lossPercent: Double,
        rttMs: Int,
        width: Int,
        height: Int,
        fps: Int,
        network: String,
        device: String,
        sdkInt: Int
    ) {
        client.post(
            "/calls/quality",
            body {
                if (callId != null) put("call_id", callId)
                put("call_type", callType)
                put("duration_seconds", durationSeconds)
                put("codec", codec)
                put("relay", relay)
                put("out_kbps", outboundKbps)
                put("in_kbps", inboundKbps)
                put("loss_percent", lossPercent)
                put("rtt_ms", rttMs)
                put("width", width)
                put("height", height)
                put("fps", fps)
                put("network", network)
                put("device", device)
                put("sdk_int", sdkInt)
            }
        )
    }

    suspend fun endCall(id: String, status: String = "ended", duration: Long? = null) {
        client.post(
            "/calls/$id/end",
            body {
                put("status", status)
                if (duration != null) put("duration", duration)
            }
        )
    }

    // ----------------------------------------------------------- group calls

    suspend fun startGroupCall(groupId: String, callType: String): GroupCallEnvelope =
        decode(
            client.post(
                "/group-calls",
                body {
                    put("group_id", groupId)
                    put("call_type", callType)
                }
            )
        )

    suspend fun joinGroupCall(id: String): GroupCallEnvelope =
        decode(client.post("/group-calls/$id/join"))

    suspend fun signalGroupCall(id: String, to: String, payload: JsonObject) {
        client.post(
            "/group-calls/$id/signal",
            buildJsonObject {
                put("to", to)
                payload.forEach { (key, value) -> put(key, value) }
            }
        )
    }

    suspend fun declineGroupCall(id: String) {
        client.post("/group-calls/$id/decline")
    }

    suspend fun leaveGroupCall(id: String) {
        client.post("/group-calls/$id/leave")
    }

    // ----------------------------------------------------------------- media

    suspend fun uploadMedia(
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        purpose: String? = null,
        onProgress: ((Float) -> Unit)? = null
    ): MediaDto {
        val fields = purpose?.let { mapOf("purpose" to it) } ?: emptyMap()
        // The server caps one upload at 49 MiB (one chunked session); a larger file must not
        // even try — the old single-shot path would be refused with 413 anyway.
        require(bytes.size <= MAX_MEDIA_UPLOAD_BYTES) { "The file is too large to send" }
        if (bytes.size > CHUNKED_UPLOAD_THRESHOLD_BYTES) {
            // Large files travel in resumable chunks (see ChunkedUploader); null means the
            // chunked attempt gave up, and the single-shot upload below runs instead.
            val raw = ChunkedUploader(client).upload(bytes, fileName, mimeType, fields, onProgress)
            if (raw != null) return decode(raw)
        }
        return decode(client.upload("/media/upload", fileName, mimeType, bytes, onProgress, fields))
    }

    /**
     * File-backed counterpart of [uploadMedia]: streams each chunk (or the
     * single-shot fallback) directly from [file] without buffering the entire
     * file in JVM heap.
     */
    suspend fun uploadMediaFile(
        fileName: String,
        mimeType: String,
        file: java.io.File,
        purpose: String? = null,
        onProgress: ((Float) -> Unit)? = null
    ): MediaDto {
        val fields = purpose?.let { mapOf("purpose" to it) } ?: emptyMap()
        val size = file.length()
        require(size <= MAX_MEDIA_UPLOAD_BYTES) { "The file is too large to send" }
        if (size > CHUNKED_UPLOAD_THRESHOLD_BYTES) {
            val raw = ChunkedUploader(client).uploadFile(file, fileName, mimeType, fields, onProgress)
            if (raw != null) return decode(raw)
        }
        return decode(client.uploadFile("/media/upload", file, fileName, mimeType, onProgress, fields))
    }

    /**
     * Uploads a file that was sealed on this phone ([E2eeAttachment]) for one person
     * ([forUser]) or one group ([forGroup]) — the only ones the server will hand it to.
     *
     * The name and type sent with it say nothing: the server is given bytes and an audience,
     * and what the file is travels inside the sealed message.
     */
    suspend fun uploadSealed(
        bytes: ByteArray,
        forUser: String? = null,
        forGroup: String? = null,
        onProgress: ((Float) -> Unit)? = null
    ): MediaDto {
        require((forUser == null) != (forGroup == null)) { "a sealed file has one audience" }
        require(bytes.size <= MAX_MEDIA_UPLOAD_BYTES) { "The file is too large to send" }
        val audience = if (forUser != null) mapOf("sealed_for_user" to forUser) else mapOf("sealed_for_group" to forGroup!!)
        if (bytes.size > CHUNKED_UPLOAD_THRESHOLD_BYTES) {
            // Same chunked-with-fallback shape as uploadMedia: the sealed bytes are opaque to
            // both paths, so chunking changes nothing about the sealing.
            val raw = ChunkedUploader(client).upload(bytes, "sealed", "application/octet-stream", audience, onProgress)
            if (raw != null) return decode(raw)
        }
        return decode(client.upload("/media/upload", "sealed", "application/octet-stream", bytes, onProgress, audience))
    }

    /**
     * Removes a file this account uploaded from the server. The server does it for the
     * uploader only; for anybody else's file the answer is "not found".
     */
    suspend fun deleteMedia(url: String) {
        val key = (SealedMedia.strip(url) ?: return).substringAfter("/media/file/", "").substringBefore('?')
        if (key.isBlank()) return
        client.delete("/media/file/$key")
    }

    // --------------------------------------------------------------- privacy

    suspend fun privacySettings(): SettingsEnvelope = decode(client.get("/privacy"))

    suspend fun updatePrivacy(
        lastSeenVisibility: String? = null,
        profilePhotoVisibility: String? = null,
        aboutVisibility: String? = null,
        statusVisibility: String? = null,
        readReceipts: Boolean? = null,
        onlineStatusEnabled: Boolean? = null,
    ): SettingsEnvelope = decode(
        client.patch(
            "/privacy",
            body {
                if (lastSeenVisibility != null) put("last_seen_visibility", lastSeenVisibility)
                if (profilePhotoVisibility != null) {
                    put("profile_photo_visibility", profilePhotoVisibility)
                }
                if (aboutVisibility != null) put("about_visibility", aboutVisibility)
                if (statusVisibility != null) put("status_visibility", statusVisibility)
                if (readReceipts != null) put("read_receipts", readReceipts)
                if (onlineStatusEnabled != null) put("online_status_enabled", onlineStatusEnabled)
            }
        )
    )

    // ------------------------------------------------------------- internals

    companion object {
        /**
         * `/keys/…` on a server that has not been given its key tables yet. Unlike every
         * other 5xx this is not "try again later": until somebody sets the server up, there
         * is no end-to-end encryption to wait for.
         */
        const val KEYS_NOT_SET_UP = 501

        /**
         * The largest file this server accepts — one chunked session (`MAX_UPLOAD_BYTES` in
         * `worker/src/lib/chunked-media.ts`). Checked here so an oversized pick is refused
         * with a sentence, not by a 413 half a minute into sending it.
         */
        const val MAX_MEDIA_UPLOAD_BYTES = 49L * 1024 * 1024
    }

    private fun body(block: JsonObjectBuilder.() -> Unit): JsonObject = buildJsonObject(block)

    /**
     * The last line of defence for the key of a sealed file.
     *
     * Inside the app a sealed file is an address with its key in the fragment (see
     * [SealedMedia]). That string must never be sent to the server as readable data: the key
     * would be stored next to the file it protects. Every place that sends an address as part
     * of a readable message checks here, and a request that would carry one is not made.
     */
    private fun keepsNoFileKey(vararg readable: String?) {
        check(readable.none { SealedMedia.carriesKey(it) }) { "this file can only be sent encrypted" }
    }

    /** JSON → DTO, with a parse failure written to internal [ApiLog] (not user-visible). */
    // ── Remaining E2EE surfaces (profile, status, poll, calls SFrame) ──────────

    suspend fun distributeProfileKeys(keys: List<GroupKey>) {
        client.post("/e2ee/profile-keys", body { putJsonArray("keys") { keys.forEach { add(buildJsonObject { put("recipient_id", it.recipientId); put("recipient_identity_key", it.recipientIdentity); put("envelope", it.envelope) }) } } })
    }
    suspend fun fetchProfileKey(ownerId: String): EnvelopeDto? = try { decode(client.get("/e2ee/profile-keys/$ownerId")) } catch (e: ApiException) { if (e.status == 404) null else throw e }

    suspend fun distributeStatusKeys(statusId: String, keys: List<GroupKey>): StatusKeyDistributeResponse {
        val raw = client.post("/e2ee/status-keys", body { put("status_id", statusId); putJsonArray("keys") { keys.forEach { add(buildJsonObject { put("recipient_id", it.recipientId); put("recipient_identity_key", it.recipientIdentity); put("envelope", it.envelope) }) } } })
        return runCatching { decode<StatusKeyDistributeResponse>(raw) }.getOrDefault(StatusKeyDistributeResponse())
    }
    suspend fun fetchStatusKey(statusId: String): EnvelopeDto? = try { decode(client.get("/e2ee/status-keys/$statusId")) } catch (e: ApiException) { if (e.status == 404) null else throw e }
    /** Fetches a status key without collapsing HTTP 404 to null so diagnostics can surface the server message. */
    suspend fun fetchStatusKeyOrThrow(statusId: String): EnvelopeDto = decode(client.get("/e2ee/status-keys/$statusId"))
    suspend fun fetchStatusKeys(statusIds: List<String>): StatusKeysEnvelope = decode(client.post("/e2ee/status-keys/fetch", body { putJsonArray("status_ids") { statusIds.forEach { add(it) } } }))

    suspend fun distributePollKeys(pollId: String, keys: List<GroupKey>) {
        client.post("/e2ee/poll-keys", body { put("poll_id", pollId); putJsonArray("keys") { keys.forEach { add(buildJsonObject { put("recipient_id", it.recipientId); put("recipient_identity_key", it.recipientIdentity); put("envelope", it.envelope) }) } } })
    }
    suspend fun fetchPollKey(pollId: String): EnvelopeDto? = try { decode(client.get("/e2ee/poll-keys/$pollId")) } catch (e: ApiException) { if (e.status == 404) null else throw e }

    suspend fun distributeCallKeys(callId: String, kind: String, keys: List<GroupKey>) {
        client.post("/e2ee/call-keys", body { put("call_id", callId); put("kind", kind); putJsonArray("keys") { keys.forEach { add(buildJsonObject { put("recipient_id", it.recipientId); put("recipient_identity_key", it.recipientIdentity); put("envelope", it.envelope) }) } } })
    }
    suspend fun fetchCallKeys(callId: String, kind: String): CallKeysEnvelope = decode(client.get("/e2ee/call-keys/$callId/$kind"))
    suspend fun distributeGroupCallKeys(groupCallId: String, kind: String, keys: List<GroupKey>) {
        client.post("/e2ee/group-call-keys", body { put("group_call_id", groupCallId); put("kind", kind); putJsonArray("keys") { keys.forEach { add(buildJsonObject { put("recipient_id", it.recipientId); put("recipient_identity_key", it.recipientIdentity); put("envelope", it.envelope) }) } } })
    }
    suspend fun fetchGroupCallKeys(groupCallId: String, kind: String): CallKeysEnvelope = decode(client.get("/e2ee/group-call-keys/$groupCallId/$kind"))

    suspend fun createE2eeStatus(
        /** Null when the text lives only in [e2eePayload] — the row keeps no plaintext copy. */
        textContent: String? = null,
        contentType: String,
        e2eePayload: String,
        contentUrl: String? = null,
        thumbnailUrl: String? = null,
        privacy: String = "contacts",
        audienceIds: List<String> = emptyList(),
        durationMs: Long = 0L,
        backgroundColor: String? = null,
        fontStyle: String? = null,
        caption: String? = null,
        /** Idempotency key: a retry with the same id returns the row that already exists. */
        clientId: String? = null,
    ): StatusEnvelope = decode(client.post("/status", body {
        put("content_type", contentType); put("privacy", privacy); put("e2ee_payload", e2eePayload)
        if (textContent != null) put("text_content", textContent)
        if (contentUrl != null) put("content_url", contentUrl); if (thumbnailUrl != null) put("thumbnail_url", thumbnailUrl)
        // A video always states its length — the server refuses one that does not.
        if (durationMs > 0 || contentType == "video") put("duration", durationMs)
        if (backgroundColor != null) put("background_color", backgroundColor)
        if (fontStyle != null) put("font_style", fontStyle)
        if (caption != null) put("caption", caption)
        if (clientId != null) put("client_id", clientId)
        if (audienceIds.isNotEmpty()) putJsonArray("audience_ids") { audienceIds.forEach { add(it) } }
    }))

    suspend fun createE2eePoll(chatType: String, chatId: String, question: String, options: List<String>, allowMultiple: Boolean, e2eeKeyId: String): PollEnvelope = decode(client.post("/polls", body {
        put("chat_type", chatType); put("chat_id", chatId); put("question", question); put("options", kotlinx.serialization.json.JsonArray(options.map { kotlinx.serialization.json.JsonPrimitive(it) })); put("allow_multiple", allowMultiple); put("e2ee_enabled", true); put("e2ee_key_id", e2eeKeyId)
    }))
    suspend fun votePollE2ee(pollId: String, ciphertext: String): PollEnvelope = decode(client.post("/polls/$pollId/vote", body { put("ciphertext", ciphertext) }))
    suspend fun startE2eeCall(receiverId: String, callType: String, e2eeOffer: String): CallEnvelope = decode(client.post("/calls", body { put("receiver_id", receiverId); put("call_type", callType); put("e2ee_offer", e2eeOffer) }))
    suspend fun answerE2eeCall(callId: String, e2eeAnswer: String) { client.post("/calls/$callId/answer", body { put("e2ee_answer", e2eeAnswer) }) }

    private inline fun <reified T> decode(raw: String): T = try {
        NcJson.format.decodeFromString<T>(raw)
    } catch (error: Throwable) {
        ApiLog.record(
            method = "PARSE",
            path = T::class.simpleName ?: "payload",
            status = null,
            millis = 0L,
            error = com.nchat.app.core.util.UserMessages.cause(error).take(200)
        )
        throw error
    }
}
