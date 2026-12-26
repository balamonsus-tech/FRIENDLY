package com.friendly.app

import com.friendly.app.data.FriendlyRepository
import com.friendly.app.data.deleteRequest
import com.friendly.app.model.FriendlyContact
import com.friendly.app.model.FriendlyState
import com.friendly.app.model.NotificationKind
import com.friendly.app.model.RequestType
import com.friendly.app.model.TransactionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendlyPrivacyAndWorkflowTest {

    @Test
    fun fullConfidentialWorkflow_enforcesPrivacyAndRoles() {
        val now = 1_700_000_000_000L
        val day = 86_400_000L

        // Start with You, Alice (Maya), and Bob (David)
        val maya = FriendlyContact("c_maya", "Maya Patel", "+1 555-0101", "maya@example.com")
        val david = FriendlyContact("c_david", "David Kim", "+1 555-0102", "david@example.com")
        var state = FriendlyState(
            currentUserId = FriendlyState.DEFAULT_SELF_ID,
            contacts = listOf(FriendlyState.defaultSelfContact("Jordan Lee", "+1 555-0100"))
        )

        // 1 & 2. Add contacts imported from phone
        val addContacts = FriendlyRepository.addOrUpdateContacts(state, listOf(maya, david))
        assertNull(addContacts.error)
        state = addContacts.state
        assertEquals(3, state.contacts.size)

        // 3. Create group with name and contacts
        val createGrp = FriendlyRepository.createGroup(
            state,
            name = "Neighborhood Circle",
            description = "Mutual aid circle",
            selectedMemberIds = listOf(maya.id, david.id),
            nowMillis = now
        )
        assertNull(createGrp.error)
        state = createGrp.state
        val group = state.groups.first()
        assertEquals(3, group.memberIds.size)

        // 4. Create an EMERGENCY money request as Jordan Lee
        val createReq = FriendlyRepository.createRequest(
            state = state,
            groupId = group.id,
            amount = 500.0,
            currency = "USD",
            dateNeededMillis = now + day,
            dateReturnMillis = now + 20 * day,
            type = RequestType.EMERGENCY,
            note = "Need urgent medical bill coverage",
            nowMillis = now + 1000L
        )
        assertNull(createReq.error)
        state = createReq.state
        val req = state.requests.first()
        assertEquals(RequestType.EMERGENCY, req.type)

        // 5. Notifications sent to ALL OTHER members, and requestor name is CONFIDENTIAL
        assertEquals(2, createReq.dispatchedNotifications.size)
        assertEquals(setOf(maya.id, david.id), createReq.dispatchedNotifications.map { it.recipientId }.toSet())
        createReq.dispatchedNotifications.forEach { n ->
            assertEquals(NotificationKind.NEW_REQUEST, n.kind)
            assertFalse("Notification title leaked requestor name!", n.title.contains("Jordan", ignoreCase = true))
            assertFalse("Notification body leaked requestor name!", n.body.contains("Jordan", ignoreCase = true))
            assertTrue(n.body.contains(FriendlyRepository.ANONYMOUS_REQUESTOR_LABEL))
        }

        // 6. Switch to Maya and respond with an offer (Maya's name IS displayed)
        state = state.copy(currentUserId = maya.id)
        val offerRes = FriendlyRepository.createOffer(
            state = state,
            requestId = req.id,
            amount = 300.0,
            currency = "USD",
            dateCanLendMillis = now + day,
            datePaybackNeededMillis = now + 25 * day,
            note = "Can Zelle tomorrow",
            nowMillis = now + 2000L
        )
        assertNull(offerRes.error)
        state = offerRes.state
        val offer = state.offers.first()
        assertEquals("Maya Patel", offer.lenderName)
        assertEquals(FriendlyState.DEFAULT_SELF_ID, offerRes.dispatchedNotifications.single().recipientId)
        assertTrue(offerRes.dispatchedNotifications.single().title.contains("Maya Patel"))

        // A response does not lock the request; only the requestor can delete it.
        assertNotNull(FriendlyRepository.deleteRequest(state, req.id).error)
        val ownerWithOffer = state.copy(currentUserId = FriendlyState.DEFAULT_SELF_ID)
        val deleted = FriendlyRepository.deleteRequest(ownerWithOffer, req.id)
        assertNull(deleted.error)
        assertTrue(deleted.state.requests.none { it.id == req.id })
        assertTrue(deleted.state.offers.none { it.requestId == req.id })
        assertTrue(deleted.state.notifications.none { it.requestId == req.id })
        val cloudMarkerOnly = ownerWithOffer.copy(
            requests = listOf(req.copy(hasRecordedTransaction = true))
        )
        val restoredMarker = FriendlyRepository.deserialize(FriendlyRepository.serialize(cloudMarkerOnly))
        assertNotNull(FriendlyRepository.deleteRequest(restoredMarker, req.id).error)

        // 8. Maya records the transaction — NO requestor name stored on transaction
        val txRes = FriendlyRepository.recordTransaction(
            state = state,
            offerId = offer.id,
            amount = 300.0,
            currency = "USD",
            dateGivenMillis = now + day,
            expectedReturnDateMillis = now + 25 * day,
            note = "Zelle transfer ref #991",
            nowMillis = now + 3000L
        )
        assertNull(txRes.error)
        state = txRes.state
        val tx = state.transactions.first()
        assertEquals(TransactionStatus.ACTIVE_LOAN, tx.status)
        assertFalse("Transaction object leaked requestor name!", tx.toString().contains("Jordan", ignoreCase = true))

        // Only requestor can register paid back; Maya cannot
        val unauthorizedRepay = FriendlyRepository.registerPaidBack(
            state = state,
            transactionId = tx.id,
            repaidDateMillis = now + 10 * day,
            repaidNote = "Should fail"
        )
        assertNotNull(unauthorizedRepay.error)

        // 9a. Requestor (Jordan) registers paid back -> lender gets ANONYMOUS notification
        state = state.copy(currentUserId = FriendlyState.DEFAULT_SELF_ID)
        assertNotNull(FriendlyRepository.deleteRequest(state, req.id).error)
        val repayRes = FriendlyRepository.registerPaidBack(
            state = state,
            transactionId = tx.id,
            repaidDateMillis = now + 10 * day,
            repaidNote = "Paid via Zelle ref #220",
            nowMillis = now + 4000L
        )
        assertNull(repayRes.error)
        state = repayRes.state
        assertEquals(TransactionStatus.REPAID_PENDING_CLOSURE, state.transactions.first().status)
        val repayNotif = repayRes.dispatchedNotifications.single()
        assertEquals(maya.id, repayNotif.recipientId)
        assertFalse(repayNotif.body.contains("Jordan", ignoreCase = true))

        // Requestor cannot close their own repayment
        val unauthorizedClose = FriendlyRepository.closeTransaction(state, tx.id)
        assertNotNull(unauthorizedClose.error)

        // 9b. Lender (Maya) confirms and closes
        state = state.copy(currentUserId = maya.id)
        val closeRes = FriendlyRepository.closeTransaction(
            state = state,
            transactionId = tx.id,
            nowMillis = now + 5000L
        )
        assertNull(closeRes.error)
        state = closeRes.state
        assertEquals(TransactionStatus.CLOSED, state.transactions.first().status)
        assertNotNull(state.transactions.first().closedAtMillis)
        assertNotNull(
            FriendlyRepository.deleteRequest(state.copy(currentUserId = FriendlyState.DEFAULT_SELF_ID), req.id).error
        )

        // Verify JSON serialization round-trip keeps all fields & privacy intact
        val json = FriendlyRepository.serialize(state)
        val restored = FriendlyRepository.deserialize(json)
        assertEquals(state.contacts.size, restored.contacts.size)
        assertEquals(state.groups.size, restored.groups.size)
        assertEquals(state.requests.size, restored.requests.size)
        assertEquals(state.offers.size, restored.offers.size)
        assertEquals(TransactionStatus.CLOSED, restored.transactions.first().status)
    }

    @Test
    fun joinGroupByInviteCode_addsMemberAndBlocksDuplicates() {
        var state = FriendlyRepository.createSampleState()
        val joinRes = FriendlyRepository.joinGroupByCode(state, "trip-2026")
        assertNull(joinRes.error)
        state = joinRes.state
        assertTrue(state.myGroups().any { it.inviteCode == "TRIP-2026" })

        val dupJoin = FriendlyRepository.joinGroupByCode(state, "TRIP-2026")
        assertNotNull(dupJoin.error)
    }
}
