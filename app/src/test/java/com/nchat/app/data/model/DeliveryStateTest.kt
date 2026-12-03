package com.nchat.app.data.model

import com.nchat.app.network.MessageDto
import com.nchat.app.network.NcJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeliveryStateTest {

    @Test
    fun derivesSentDeliveredAndReadForOutgoingMessages() {
        assertEquals(DeliveryState.Sent, deliveryStateOf(isMine = true, isRead = false, deliveredAt = null))
        assertEquals(DeliveryState.Sent, deliveryStateOf(isMine = true, isRead = false, deliveredAt = "   "))
        assertEquals(
            DeliveryState.Delivered,
            deliveryStateOf(isMine = true, isRead = false, deliveredAt = "2026-11-29T09:00:00.000Z")
        )
        assertEquals(
            DeliveryState.Read,
            deliveryStateOf(isMine = true, isRead = true, deliveredAt = "2026-11-29T09:00:00.000Z")
        )
        assertEquals(DeliveryState.Read, deliveryStateOf(isMine = true, isRead = true, deliveredAt = null))
    }

    @Test
    fun incomingMessagesAlwaysResolveToRead() {
        assertEquals(DeliveryState.Read, deliveryStateOf(isMine = false, isRead = false, deliveredAt = null))
        assertEquals(
            DeliveryState.Read,
            deliveryStateOf(isMine = false, isRead = false, deliveredAt = "2026-11-29T09:00:00.000Z")
        )
    }

    @Test
    fun afterDeliveredPromotesOnlySentAndNeverDowngradesRead() {
        assertEquals(DeliveryState.Sending, DeliveryState.Sending.afterDelivered())
        assertEquals(DeliveryState.Delivered, DeliveryState.Sent.afterDelivered())
        assertEquals(DeliveryState.Delivered, DeliveryState.Delivered.afterDelivered())
        assertEquals(DeliveryState.Read, DeliveryState.Read.afterDelivered())
    }

    @Test
    fun messageDtoDecodesWithAndWithoutDeliveredAt() {
        val undelivered = NcJson.format.decodeFromString(
            MessageDto.serializer(),
            """{"id":"m1","sender_id":"a","receiver_id":"b","content":"hi","is_read":false,"created_at":"2026-11-29T09:00:00Z"}"""
        )
        assertNull(undelivered.deliveredAt)

        val delivered = NcJson.format.decodeFromString(
            MessageDto.serializer(),
            """{"id":"m2","sender_id":"a","receiver_id":"b","content":"hi","delivered_at":"2026-11-29T09:00:05Z","is_read":false,"created_at":"2026-11-29T09:00:00Z"}"""
        )
        assertEquals("2026-11-29T09:00:05Z", delivered.deliveredAt)
    }
}
