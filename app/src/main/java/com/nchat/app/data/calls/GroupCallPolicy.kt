package com.nchat.app.data.calls

/**
 * Who may send video in a group call, and how many people fit in one.
 *
 * A mesh costs every phone one upload per participant: eight people means eight encoders and eight
 * streams leaving a handset on mobile data. Audio survives that; video does not — the third person
 * to switch a camera on turns everyone's call into a slideshow.
 *
 * So video is rationed, and rationed **deterministically**: the same sorted participant list is
 * visible to everybody, so every phone independently agrees who the video senders are. No
 * negotiation, no extra signalling, no disagreement to debug later — and if a video sender leaves,
 * the next id in the order simply becomes one on the following roster update.
 *
 * This is a bridge, not a destination: eight people with three cameras is what a mesh can honestly
 * do. Beyond that the call needs an SFU, where each phone sends one stream and the server forwards
 * it — see the `/group-calls/:id/sfu` endpoint.
 */
object GroupCallPolicy {

    /**
     * The ceiling once an SFU carries the media: every phone then uploads one stream instead of one
     * per participant, so the limit is no longer the phone's uplink. Fifteen is the owner's number —
     * WhatsApp's thirty, halved for what a handset can decode and a small app will ever use.
     */
    const val SFU_PARTICIPANTS = 15

    /** Eight handsets, eight uploads, one mesh: the most direct connections stay a conversation. */
    const val MESH_PARTICIPANTS = 8


    /** Cameras are the scarce thing, not microphones. */
    const val MAX_VIDEO_SENDERS = 3

    /** Everyone sees the same order, so everyone agrees — no negotiation needed. */
    fun videoSenders(participantIds: List<String>): List<String> =
        participantIds.filter { it.isNotBlank() }.distinct().sorted().take(MAX_VIDEO_SENDERS)

    fun mayPublishVideo(participantIds: List<String>, selfId: String): Boolean =
        selfId.isNotBlank() && videoSenders(participantIds).contains(selfId)

    /**
     * How many people fit, given the transport this call actually got.
     *
     * `viaSfu` is not a hope: it is the server having handed this phone a real SFU session. Without
     * one the mesh ceiling is the honest answer, whatever the roster hopes for.
     */
    fun canJoin(currentParticipants: Int, viaSfu: Boolean = false): Boolean =
        currentParticipants < if (viaSfu) SFU_PARTICIPANTS else MESH_PARTICIPANTS

    /** One quiet sentence for the screen, or null when nothing needs saying. */
    fun videoNote(participantIds: List<String>, selfId: String, askedForVideo: Boolean): String? =
        if (askedForVideo && !mayPublishVideo(participantIds, selfId)) {
            "Your camera stays off in this call — it already has ${videoSenders(participantIds).size} " +
                "people on video"
        } else {
            null
        }
}
