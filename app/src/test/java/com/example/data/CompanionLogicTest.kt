package com.example.data

import com.example.data.api.CompanionJsonParser
import com.example.data.api.OutboundSmsPayload
import com.example.data.local.CachedServerLogEntity
import com.example.data.local.PendingSmsEntity
import com.example.data.local.SenderFilterEngine
import com.example.sms.OrderNotificationHelper
import com.example.ui.CompanionViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CompanionLogicTest {

    @Test
    fun parsesBothStructuredChannelsAndFlatSendersFormats() {
        val structuredJson = """
            {
              "status": "true",
              "channels": [
                { "key": "ch_1", "name": "Channel One", "senders": ["sender_1", "sender_2"] },
                { "key": "ch_2", "name": "Channel Two", "senders": ["sender_3"] }
              ]
            }
        """.trimIndent()

        val structured = CompanionJsonParser.parseSenders(structuredJson)
        assertTrue(structured.success)
        assertEquals(2, structured.channels.size)
        assertEquals("Channel One", structured.channels[0].name)
        assertEquals(listOf("sender_1", "sender_2"), structured.channels[0].senders)

        val flatJson = """
            { "status": "true", "senders": ["alpha_alert", "beta_code"] }
        """.trimIndent()

        val flat = CompanionJsonParser.parseSenders(flatJson)
        assertTrue(flat.success)
        assertEquals(2, flat.channels.size)
        assertEquals("alpha_alert", flat.channels[0].name)
        assertEquals(listOf("alpha_alert"), flat.channels[0].senders)
    }

    @Test
    fun parsesLoginAccountInfoAndBulkResponsesWithStringStatus() {
        val login = CompanionJsonParser.parseLogin("""{"status":"true","token":"tok_abc123"}""")
        assertTrue(login.success)
        assertEquals("tok_abc123", login.token)

        val bulk = CompanionJsonParser.parseBulkTransmit(
            """{"status":"true","title":"SMS Data Created","message":"Processed.","created":2,"duplicates":1,"errors":0}""",
        )
        assertTrue(bulk.success)
        assertEquals(2, bulk.created)
        assertEquals(1, bulk.duplicates)
        assertEquals(0, bulk.errors)

        val account = CompanionJsonParser.parseAccountInfo(
            """
            {
              "status": "true",
              "fullname": "Org Name",
              "email": "owner@example.com",
              "stored_count": 10,
              "used_count": 25,
              "error_count": 1,
              "stored": [
                {
                  "id": "101",
                  "sender": "SenderOne",
                  "message": "Verification alert 1234",
                  "reason": "--",
                  "simslot": "1",
                  "timestamp": "Dec 03, 2026 11:30 AM",
                  "status": "stored"
                }
              ],
              "used": [],
              "error": []
            }
            """.trimIndent(),
        )
        assertTrue(account.success)
        assertEquals("Org Name", account.fullName)
        assertEquals(10, account.storedCount)
        assertEquals(1, account.stored.size)
        assertEquals("1", account.stored.first().simSlot)
    }

    @Test
    fun strictLocalSenderFilterAllowsOnlyEnabledSenders() {
        val enabled = setOf("sender_1", "sender_2")

        assertTrue(SenderFilterEngine.isSenderAllowed("  SENDER_1 ", enabled))
        assertTrue(SenderFilterEngine.isSenderAllowed("sender_2", enabled))
        assertFalse(SenderFilterEngine.isSenderAllowed("sender_1_extra", enabled))
        assertFalse(SenderFilterEngine.isSenderAllowed("unlisted_sender", enabled))
        assertFalse(SenderFilterEngine.isSenderAllowed("sender_1", emptySet()))
    }

    @Test
    fun extractsPairingCodesFromRawUrlAndJsonQrPayloads() {
        assertEquals("987654", SenderFilterEngine.extractPairingCodeFromQr("987654"))
        assertEquals(
            "PAIR42",
            SenderFilterEngine.extractPairingCodeFromQr("https://example.com/pair?onetimepassword=PAIR42"),
        )
        assertEquals(
            "XYZ789",
            SenderFilterEngine.extractPairingCodeFromQr("""{"onetimepassword":"XYZ789"}"""),
        )
    }

    @Test
    fun serializesBulkPayloadAndComputesDedupeHashAndAnalytics() {
        val serialized = CompanionJsonParser.serializeOutboundSmsList(
            listOf(OutboundSmsPayload(sender = "SenderA", message = "Alert text", simSlot = "1")),
        )
        assertTrue(serialized.contains("\"sender\":\"SenderA\""))
        assertTrue(serialized.contains("\"simSlot\":\"1\""))

        val h1 = SenderFilterEngine.buildDedupeHash("SenderA", "Alert   text", 1_700_000_010_000L)
        val h2 = SenderFilterEngine.buildDedupeHash(" sendera ", "Alert text", 1_700_000_020_000L)
        val h3 = SenderFilterEngine.buildDedupeHash("SenderA", "Different alert", 1_700_000_020_000L)
        assertEquals(h1, h2)
        assertNotEquals(h1, h3)

        val analytics = CompanionViewModel.computeAnalytics(
            pending = listOf(
                PendingSmsEntity(
                    id = 1,
                    dedupeHash = h1,
                    sender = "SenderA",
                    message = "Alert",
                    simSlot = "1",
                    receivedAt = 1_700_000_010_000L,
                ),
            ),
            storedLogs = listOf(
                CachedServerLogEntity(
                    compositeId = "stored_1",
                    serverId = "1",
                    category = CachedServerLogEntity.CATEGORY_STORED,
                    sender = "SenderA",
                    message = "Alert",
                    reason = "--",
                    simSlot = "1",
                    timestamp = "Dec 03, 2026",
                    status = "stored",
                ),
            ),
            usedLogs = emptyList(),
            errorLogs = emptyList(),
            storedCount = 1,
            usedCount = 2,
            errorCount = 0,
        )
        assertEquals(4, analytics.totalCount)
        assertEquals(1, analytics.pendingCount)
        assertEquals("SenderA", analytics.topSenders.first().sender)
        assertEquals(2, analytics.topSenders.first().count)
    }

    @Test
    fun parsesTicketListReviewUpdatesAndFormatsOrderNotifications() {
        val listJson = """
            {
              "status": "true",
              "pending_count": 3,
              "approved_count": 42,
              "failed_count": 2,
              "tickets": [
                {
                  "id": 123,
                  "event_id": 89,
                  "event_name": "Annual Summit",
                  "ticket_type": "VIP Pass",
                  "name": "Attendee One",
                  "email": "attendee@example.com",
                  "phone": "+8801700000000",
                  "method": "Channel One",
                  "sender_number": "01700000000",
                  "trx_id": "ABC123XYZ",
                  "amount": "350.00",
                  "status": "Pending",
                  "created_at": "2026-12-03 12:00:00"
                }
              ]
            }
        """.trimIndent()
        val parsedList = CompanionJsonParser.parseTicketList(listJson)
        assertTrue(parsedList.success)
        assertEquals(3, parsedList.pendingCount)
        assertEquals(42, parsedList.approvedCount)
        assertEquals(2, parsedList.failedCount)
        assertEquals(1, parsedList.tickets.size)
        assertEquals(123L, parsedList.tickets.first().id)
        assertEquals("ABC123XYZ", parsedList.tickets.first().trxId)

        val review = CompanionJsonParser.parseTicketReview(
            """{"status":"true","title":"Approved","message":"Order confirmed.","new_status":"Success"}""",
        )
        assertTrue(review.success)
        assertEquals("Success", review.newStatus)

        val updates = CompanionJsonParser.parseTicketUpdates(
            """
            {
              "status": "true",
              "latest_id": 125,
              "new_tickets": [
                {
                  "id": 125,
                  "event_id": 89,
                  "event_name": "Annual Summit",
                  "ticket_type": "VIP Pass",
                  "name": "Attendee Two",
                  "amount": "350.00",
                  "status": "Pending",
                  "trx_id": "XYZ789",
                  "created_at": "2026-12-03 12:05:00"
                }
              ]
            }
            """.trimIndent(),
        )
        assertTrue(updates.success)
        assertEquals(125L, updates.latestId)
        assertEquals(1, updates.newTickets.size)
        val item = updates.newTickets.first()
        assertEquals("New Order — Annual Summit", OrderNotificationHelper.formatTitle(item))
        assertEquals("Attendee Two · VIP Pass · BDT 350.00 (Pending)", OrderNotificationHelper.formatBody(item))
    }
}
