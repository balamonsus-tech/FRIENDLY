package com.friendly.app.data

import com.friendly.app.model.AppNotification
import com.friendly.app.model.CurrencyOption
import com.friendly.app.model.FriendlyContact
import com.friendly.app.model.FriendlyGroup
import com.friendly.app.model.FriendlyState
import com.friendly.app.model.LendOffer
import com.friendly.app.model.LoanTransaction
import com.friendly.app.model.MoneyRequest
import com.friendly.app.model.NotificationKind
import com.friendly.app.model.RequestType
import com.friendly.app.model.TransactionStatus
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

/**
 * Pure domain logic + JSON serialization for FRIENDLY.
 * Enforces confidentiality invariants:
 * - New request notifications NEVER contain requestor names.
 * - LoanTransaction records NEVER contain requestor identity.
 * - LendOffer records DO expose the responding lender's name.
 */
object FriendlyRepository {

    const val ANONYMOUS_REQUESTOR_LABEL = "Anonymous Member"

    fun generateId(prefix: String): String =
        "${prefix}_${UUID.randomUUID().toString().take(8)}"

    fun generateInviteCode(): String {
        val letters = "ABCDEFGHJKLMNPQRSTUVWXYZ"
        val p1 = (1..3).map { letters[Random.nextInt(letters.length)] }.joinToString("")
        val p2 = Random.nextInt(1000, 9999)
        return "$p1-$p2"
    }

    fun formatMoney(amount: Double, currencyCode: String): String {
        val option = CurrencyOption.fromCode(currencyCode)
        val nf = NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = if (amount % 1.0 == 0.0) 0 else 2
            maximumFractionDigits = 2
        }
        return "${option.symbol}${nf.format(amount)} ${option.code}"
    }

    fun normalizePhone(raw: String): String =
        raw.filter { it.isDigit() || it == '+' }

    data class MutationResult(
        val state: FriendlyState,
        val dispatchedNotifications: List<AppNotification> = emptyList(),
        val message: String? = null,
        val error: String? = null
    )

    fun addOrUpdateContacts(
        state: FriendlyState,
        newContacts: List<FriendlyContact>
    ): MutationResult {
        if (newContacts.isEmpty()) {
            return MutationResult(state = state, error = "Select at least one phone contact.")
        }
        val merged = state.contacts.toMutableList()
        var addedCount = 0
        newContacts.forEach { candidate ->
            val normPhone = normalizePhone(candidate.phoneNumber)
            val existingIdx = merged.indexOfFirst {
                it.id == candidate.id ||
                    (normPhone.isNotBlank() && normalizePhone(it.phoneNumber) == normPhone)
            }
            if (existingIdx >= 0) {
                val existing = merged[existingIdx]
                merged[existingIdx] = existing.copy(
                    displayName = candidate.displayName.ifBlank { existing.displayName },
                    email = candidate.email.ifBlank { existing.email }
                )
            } else {
                merged.add(candidate.copy(isCurrentUser = false))
                addedCount++
            }
        }
        val msg = when {
            addedCount == 0 -> "Selected contacts are already in FRIENDLY."
            addedCount == 1 -> "Added 1 contact from phone contacts."
            else -> "Added $addedCount contacts from phone contacts."
        }
        return MutationResult(state = state.copy(contacts = merged), message = msg)
    }

    fun removeContact(state: FriendlyState, contactId: String): MutationResult {
        if (contactId == FriendlyState.DEFAULT_SELF_ID || contactId == state.currentUserId) {
            return MutationResult(state = state, error = "You cannot remove your own profile.")
        }
        val updatedContacts = state.contacts.filterNot { it.id == contactId }
        val updatedGroups = state.groups.map { group ->
            group.copy(memberIds = group.memberIds.filterNot { it == contactId })
        }
        return MutationResult(
            state = state.copy(contacts = updatedContacts, groups = updatedGroups),
            message = "Contact removed."
        )
    }

    fun createGroup(
        state: FriendlyState,
        name: String,
        description: String,
        selectedMemberIds: List<String>,
        nowMillis: Long = System.currentTimeMillis()
    ): MutationResult {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            return MutationResult(state = state, error = "Please enter a group name.")
        }
        val allMembers = (selectedMemberIds + state.currentUserId).distinct()
        val group = FriendlyGroup(
            id = generateId("grp"),
            name = trimmed,
            description = description.trim(),
            inviteCode = generateInviteCode(),
            memberIds = allMembers,
            createdByUserId = state.currentUserId,
            createdAtMillis = nowMillis
        )
        return MutationResult(
            state = state.copy(groups = listOf(group) + state.groups),
            message = "Group \"$trimmed\" created. Invite code: ${group.inviteCode}"
        )
    }

    fun addMembersToGroup(
        state: FriendlyState,
        groupId: String,
        contactIds: List<String>
    ): MutationResult {
        val idx = state.groups.indexOfFirst { it.id == groupId }
        if (idx < 0) return MutationResult(state, error = "Group not found.")
        val group = state.groups[idx]
        val newIds = contactIds.filterNot { it in group.memberIds }
        if (newIds.isEmpty()) {
            return MutationResult(state, error = "Selected contacts are already in this group.")
        }
        val updatedGroup = group.copy(memberIds = (group.memberIds + newIds).distinct())
        val updatedGroups = state.groups.toMutableList().apply { set(idx, updatedGroup) }
        return MutationResult(
            state = state.copy(groups = updatedGroups),
            message = "Added ${newIds.size} member${if (newIds.size == 1) "" else "s"} to ${group.name}."
        )
    }

    fun joinGroupByCode(
        state: FriendlyState,
        rawCode: String,
        nowMillis: Long = System.currentTimeMillis()
    ): MutationResult {
        val code = rawCode.trim().uppercase(Locale.US)
        if (code.isEmpty()) {
            return MutationResult(state, error = "Please enter a group invite code.")
        }
        val existingIdx = state.groups.indexOfFirst { it.inviteCode.equals(code, ignoreCase = true) }
        if (existingIdx >= 0) {
            val group = state.groups[existingIdx]
            if (state.currentUserId in group.memberIds) {
                return MutationResult(state, error = "You are already a member of \"${group.name}\".")
            }
            val updatedGroup = group.copy(memberIds = group.memberIds + state.currentUserId)
            val updatedGroups = state.groups.toMutableList().apply { set(existingIdx, updatedGroup) }
            val notif = AppNotification(
                id = generateId("ntf"),
                recipientId = state.currentUserId,
                groupId = group.id,
                kind = NotificationKind.GROUP_JOINED,
                title = "Joined ${group.name}",
                body = "You joined \"${group.name}\" using code $code.",
                createdAtMillis = nowMillis
            )
            return MutationResult(
                state = state.copy(
                    groups = updatedGroups,
                    notifications = listOf(notif) + state.notifications
                ),
                dispatchedNotifications = listOf(notif),
                message = "Joined \"${group.name}\"!"
            )
        }

        // Check discoverable/invite directory groups (e.g., sample shared group not yet joined)
        val dirIdx = state.directoryGroups.indexOfFirst { it.inviteCode.equals(code, ignoreCase = true) }
        if (dirIdx >= 0) {
            val dirGroup = state.directoryGroups[dirIdx]
            val joinedGroup = dirGroup.copy(memberIds = (dirGroup.memberIds + state.currentUserId).distinct())
            val remainingDir = state.directoryGroups.filterNot { it.id == dirGroup.id }
            val notif = AppNotification(
                id = generateId("ntf"),
                recipientId = state.currentUserId,
                groupId = joinedGroup.id,
                kind = NotificationKind.GROUP_JOINED,
                title = "Joined ${joinedGroup.name}",
                body = "You joined \"${joinedGroup.name}\" with invite code $code.",
                createdAtMillis = nowMillis
            )
            return MutationResult(
                state = state.copy(
                    groups = listOf(joinedGroup) + state.groups,
                    directoryGroups = remainingDir,
                    notifications = listOf(notif) + state.notifications
                ),
                dispatchedNotifications = listOf(notif),
                message = "Joined \"${joinedGroup.name}\"!"
            )
        }

        return MutationResult(
            state = state,
            error = "No group found with code \"$code\". Check the code or ask a group member."
        )
    }

    /**
     * Raises a confidential money request inside a group.
     * Notifications are generated for ALL OTHER group members WITHOUT the requestor's name.
     */
    fun createRequest(
        state: FriendlyState,
        groupId: String,
        amount: Double,
        currency: String,
        dateNeededMillis: Long,
        dateReturnMillis: Long,
        type: RequestType,
        note: String,
        nowMillis: Long = System.currentTimeMillis()
    ): MutationResult {
        val group = state.groups.firstOrNull { it.id == groupId }
            ?: return MutationResult(state, error = "Group not found.")
        if (state.currentUserId !in group.memberIds) {
            return MutationResult(state, error = "Join this group before raising a request.")
        }
        if (amount <= 0.0) {
            return MutationResult(state, error = "Amount needed must be greater than zero.")
        }
        if (dateReturnMillis < dateNeededMillis) {
            return MutationResult(state, error = "Return date cannot be earlier than the date needed.")
        }

        val request = MoneyRequest(
            id = generateId("req"),
            groupId = groupId,
            requestorId = state.currentUserId,
            amount = amount,
            currency = currency.uppercase(Locale.US),
            dateNeededMillis = dateNeededMillis,
            dateReturnMillis = dateReturnMillis,
            type = type,
            note = note.trim(),
            createdAtMillis = nowMillis
        )

        val formattedAmount = formatMoney(request.amount, request.currency)
        val otherMemberIds = group.memberIds.filter { it != state.currentUserId }
        val newNotifications = otherMemberIds.map { memberId ->
            AppNotification(
                id = generateId("ntf"),
                recipientId = memberId,
                groupId = groupId,
                requestId = request.id,
                kind = NotificationKind.NEW_REQUEST,
                title = "${type.label} request in ${group.name}",
                body = "$ANONYMOUS_REQUESTOR_LABEL asked for $formattedAmount. Your response will show your name.",
                createdAtMillis = nowMillis
            )
        }

        return MutationResult(
            state = state.copy(
                requests = listOf(request) + state.requests,
                notifications = newNotifications + state.notifications
            ),
            dispatchedNotifications = newNotifications,
            message = if (otherMemberIds.isEmpty()) {
                "Confidential request posted. Add members to notify them."
            } else {
                "Request sent anonymously to ${otherMemberIds.size} group member${if (otherMemberIds.size == 1) "" else "s"}."
            }
        )
    }

    /**
     * Submits a lender response/offer to a request.
     * Per requirement 6d, the responding lender's name IS included and shown to the requestor.
     */
    fun createOffer(
        state: FriendlyState,
        requestId: String,
        amount: Double,
        currency: String,
        dateCanLendMillis: Long,
        datePaybackNeededMillis: Long,
        note: String,
        nowMillis: Long = System.currentTimeMillis()
    ): MutationResult {
        val request = state.requests.firstOrNull { it.id == requestId }
            ?: return MutationResult(state, error = "Request not found.")
        if (request.requestorId == state.currentUserId) {
            return MutationResult(state, error = "You cannot respond to your own request.")
        }
        val group = state.groups.firstOrNull { it.id == request.groupId }
            ?: return MutationResult(state, error = "Group not found.")
        if (amount <= 0.0) {
            return MutationResult(state, error = "Lend amount must be greater than zero.")
        }
        if (datePaybackNeededMillis < dateCanLendMillis) {
            return MutationResult(state, error = "Payback date cannot be earlier than the lending date.")
        }

        val lender = state.currentUser
        val offer = LendOffer(
            id = generateId("off"),
            requestId = requestId,
            groupId = request.groupId,
            lenderId = lender.id,
            lenderName = lender.displayName,
            lenderPhone = lender.phoneNumber,
            lenderEmail = lender.email,
            amount = amount,
            currency = currency.uppercase(Locale.US),
            dateCanLendMillis = dateCanLendMillis,
            datePaybackNeededMillis = datePaybackNeededMillis,
            note = note.trim(),
            createdAtMillis = nowMillis
        )

        val formattedAmount = formatMoney(offer.amount, offer.currency)
        val notif = AppNotification(
            id = generateId("ntf"),
            recipientId = request.requestorId,
            groupId = request.groupId,
            requestId = request.id,
            kind = NotificationKind.OFFER_RECEIVED,
            title = "${lender.displayName} offered to help",
            body = "${lender.displayName} can lend $formattedAmount in ${group.name}. Reach out to arrange the transfer.",
            createdAtMillis = nowMillis
        )

        return MutationResult(
            state = state.copy(
                offers = listOf(offer) + state.offers,
                notifications = listOf(notif) + state.notifications
            ),
            dispatchedNotifications = listOf(notif),
            message = "Response sent! Your name (${lender.displayName}) is shared with the requestor."
        )
    }

    /**
     * Records a completed lending transfer WITHOUT storing the requestor's name (requirement 8).
     */
    fun recordTransaction(
        state: FriendlyState,
        offerId: String,
        amount: Double,
        currency: String,
        dateGivenMillis: Long,
        expectedReturnDateMillis: Long,
        note: String,
        nowMillis: Long = System.currentTimeMillis()
    ): MutationResult {
        val offer = state.offers.firstOrNull { it.id == offerId }
            ?: return MutationResult(state, error = "Offer not found.")
        if (offer.lenderId != state.currentUserId) {
            return MutationResult(state, error = "Only the responding lender can record this transaction.")
        }
        if (state.transactions.any { it.offerId == offerId }) {
            return MutationResult(state, error = "A transaction is already recorded for this offer.")
        }
        val request = state.requests.firstOrNull { it.id == offer.requestId }
            ?: return MutationResult(state, error = "Request not found.")
        val group = state.groups.firstOrNull { it.id == offer.groupId }
            ?: return MutationResult(state, error = "Group not found.")
        if (amount <= 0.0) {
            return MutationResult(state, error = "Transaction amount must be greater than zero.")
        }

        val tx = LoanTransaction(
            id = generateId("txn"),
            requestId = request.id,
            offerId = offer.id,
            groupId = request.groupId,
            lenderId = offer.lenderId,
            lenderName = offer.lenderName,
            amount = amount,
            currency = currency.uppercase(Locale.US),
            dateGivenMillis = dateGivenMillis,
            expectedReturnDateMillis = expectedReturnDateMillis,
            note = note.trim(),
            status = TransactionStatus.ACTIVE_LOAN,
            createdAtMillis = nowMillis
        )

        val formattedAmount = formatMoney(tx.amount, tx.currency)
        val notif = AppNotification(
            id = generateId("ntf"),
            recipientId = request.requestorId,
            groupId = request.groupId,
            requestId = request.id,
            transactionId = tx.id,
            kind = NotificationKind.TRANSACTION_RECORDED,
            title = "Transaction recorded by ${offer.lenderName}",
            body = "${offer.lenderName} recorded $formattedAmount given in ${group.name}. Your name was not stored.",
            createdAtMillis = nowMillis
        )

        return MutationResult(
            state = state.copy(
                transactions = listOf(tx) + state.transactions,
                notifications = listOf(notif) + state.notifications
            ),
            dispatchedNotifications = listOf(notif),
            message = "Transaction recorded confidentially (no requestor name stored)."
        )
    }

    /**
     * Requestor registers that the borrowed amount has been paid back (requirement 9).
     */
    fun registerPaidBack(
        state: FriendlyState,
        transactionId: String,
        repaidDateMillis: Long,
        repaidNote: String,
        nowMillis: Long = System.currentTimeMillis()
    ): MutationResult {
        val idx = state.transactions.indexOfFirst { it.id == transactionId }
        if (idx < 0) return MutationResult(state, error = "Transaction not found.")
        val tx = state.transactions[idx]
        val request = state.requests.firstOrNull { it.id == tx.requestId }
            ?: return MutationResult(state, error = "Request not found.")
        if (request.requestorId != state.currentUserId) {
            return MutationResult(state, error = "Only the requestor can register repayment.")
        }
        if (tx.status != TransactionStatus.ACTIVE_LOAN) {
            return MutationResult(state, error = "This transaction is not awaiting repayment.")
        }

        val updatedTx = tx.copy(
            status = TransactionStatus.REPAID_PENDING_CLOSURE,
            repaidDateMillis = repaidDateMillis,
            repaidNote = repaidNote.trim()
        )
        val updatedList = state.transactions.toMutableList().apply { set(idx, updatedTx) }
        val groupName = state.groups.firstOrNull { it.id == tx.groupId }?.name ?: "Group"
        val formattedAmount = formatMoney(tx.amount, tx.currency)

        // PRIVACY: Keep requestor anonymous in the repayment notification to lender
        val notif = AppNotification(
            id = generateId("ntf"),
            recipientId = tx.lenderId,
            groupId = tx.groupId,
            requestId = tx.requestId,
            transactionId = tx.id,
            kind = NotificationKind.REPAYMENT_REGISTERED,
            title = "Repayment registered in $groupName",
            body = "$ANONYMOUS_REQUESTOR_LABEL registered $formattedAmount as paid back. Please confirm and close.",
            createdAtMillis = nowMillis
        )

        return MutationResult(
            state = state.copy(
                transactions = updatedList,
                notifications = listOf(notif) + state.notifications
            ),
            dispatchedNotifications = listOf(notif),
            message = "Repayment registered! Waiting for ${tx.lenderName} to confirm and close."
        )
    }

    /**
     * Lender confirms receipt and closes the transaction (requirement 9).
     */
    fun closeTransaction(
        state: FriendlyState,
        transactionId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): MutationResult {
        val idx = state.transactions.indexOfFirst { it.id == transactionId }
        if (idx < 0) return MutationResult(state, error = "Transaction not found.")
        val tx = state.transactions[idx]
        if (tx.lenderId != state.currentUserId) {
            return MutationResult(state, error = "Only the lender (${tx.lenderName}) can close this transaction.")
        }
        if (tx.status != TransactionStatus.REPAID_PENDING_CLOSURE) {
            return MutationResult(state, error = "Repayment has not been registered yet.")
        }
        val request = state.requests.firstOrNull { it.id == tx.requestId }
            ?: return MutationResult(state, error = "Request not found.")

        val updatedTx = tx.copy(
            status = TransactionStatus.CLOSED,
            closedAtMillis = nowMillis
        )
        val updatedList = state.transactions.toMutableList().apply { set(idx, updatedTx) }
        val groupName = state.groups.firstOrNull { it.id == tx.groupId }?.name ?: "Group"
        val formattedAmount = formatMoney(tx.amount, tx.currency)

        val notif = AppNotification(
            id = generateId("ntf"),
            recipientId = request.requestorId,
            groupId = tx.groupId,
            requestId = tx.requestId,
            transactionId = tx.id,
            kind = NotificationKind.TRANSACTION_CLOSED,
            title = "Loan closed by ${tx.lenderName}",
            body = "${tx.lenderName} confirmed receipt of $formattedAmount and closed the record in $groupName.",
            createdAtMillis = nowMillis
        )

        return MutationResult(
            state = state.copy(
                transactions = updatedList,
                notifications = listOf(notif) + state.notifications
            ),
            dispatchedNotifications = listOf(notif),
            message = "Transaction confirmed and closed!"
        )
    }

    /**
     * Allows lender to reopen if repayment was not yet received.
     */
    fun reopenTransaction(
        state: FriendlyState,
        transactionId: String
    ): MutationResult {
        val idx = state.transactions.indexOfFirst { it.id == transactionId }
        if (idx < 0) return MutationResult(state, error = "Transaction not found.")
        val tx = state.transactions[idx]
        if (tx.lenderId != state.currentUserId) {
            return MutationResult(state, error = "Only the lender can reopen this transaction.")
        }
        if (tx.status != TransactionStatus.REPAID_PENDING_CLOSURE) {
            return MutationResult(state, error = "Transaction is not pending closure.")
        }
        val updatedTx = tx.copy(
            status = TransactionStatus.ACTIVE_LOAN,
            repaidDateMillis = null,
            repaidNote = ""
        )
        val updatedList = state.transactions.toMutableList().apply { set(idx, updatedTx) }
        return MutationResult(
            state = state.copy(transactions = updatedList),
            message = "Marked back as Active Loan."
        )
    }

    fun markNotificationRead(state: FriendlyState, notificationId: String): FriendlyState =
        state.copy(
            notifications = state.notifications.map {
                if (it.id == notificationId) it.copy(isRead = true) else it
            }
        )

    fun markAllNotificationsReadForCurrentUser(state: FriendlyState): FriendlyState =
        state.copy(
            notifications = state.notifications.map {
                if (it.recipientId == state.currentUserId) it.copy(isRead = true) else it
            }
        )

    fun updateCurrentUserProfile(state: FriendlyState, name: String, phone: String): MutationResult {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            return MutationResult(state, error = "Display name cannot be empty.")
        }
        val updatedContacts = state.contacts.map {
            if (it.id == state.currentUserId) it.copy(displayName = trimmed, phoneNumber = phone.trim()) else it
        }
        val updatedOffers = state.offers.map {
            if (it.lenderId == state.currentUserId) it.copy(lenderName = trimmed, lenderPhone = phone.trim()) else it
        }
        val updatedTxs = state.transactions.map {
            if (it.lenderId == state.currentUserId) it.copy(lenderName = trimmed) else it
        }
        return MutationResult(
            state = state.copy(
                contacts = updatedContacts,
                offers = updatedOffers,
                transactions = updatedTxs
            ),
            message = "Profile updated to $trimmed."
        )
    }

    /**
     * Loads a realistic sample circle so users can explore the full confidential flow
     * (including switching member perspectives and joining via invite code `TRIP-2026`).
     */
    fun createSampleState(nowMillis: Long = System.currentTimeMillis()): FriendlyState {
        val day = 86_400_000L
        val self = FriendlyState.defaultSelfContact(name = "You", phone = "+1 555-0100")
        val maya = FriendlyContact("demo_maya", "Maya Patel", "+1 555-0142", "maya.patel@example.com")
        val david = FriendlyContact("demo_david", "David Kim", "+1 555-0188", "david.kim@example.com")
        val elena = FriendlyContact("demo_elena", "Elena Rostova", "+1 555-0195", "elena@example.com")

        val familyGroup = FriendlyGroup(
            id = "grp_family",
            name = "Neighborhood Circle",
            description = "Close friends helping each other with short-term needs.",
            inviteCode = "NBR-2048",
            memberIds = listOf(self.id, maya.id, david.id),
            createdByUserId = self.id,
            createdAtMillis = nowMillis - 12 * day
        )
        val collegeGroup = FriendlyGroup(
            id = "grp_college",
            name = "Alumni Support Fund",
            description = "Private alumni mutual-aid group.",
            inviteCode = "ALM-7731",
            memberIds = listOf(self.id, elena.id, maya.id),
            createdByUserId = maya.id,
            createdAtMillis = nowMillis - 6 * day
        )
        val joinableTripGroup = FriendlyGroup(
            id = "grp_trip",
            name = "Weekend Cabin Crew",
            description = "Join using invite code TRIP-2026.",
            inviteCode = "TRIP-2026",
            memberIds = listOf(maya.id, david.id, elena.id),
            createdByUserId = david.id,
            createdAtMillis = nowMillis - 3 * day
        )

        val emergencyReq = MoneyRequest(
            id = "req_sample_1",
            groupId = familyGroup.id,
            requestorId = maya.id, // Anonymous to You and David!
            amount = 450.0,
            currency = "USD",
            dateNeededMillis = nowMillis + 1 * day,
            dateReturnMillis = nowMillis + 21 * day,
            type = RequestType.EMERGENCY,
            note = "Unexpected clinic bill before insurance reimbursement.",
            createdAtMillis = nowMillis - 2 * 3_600_000L
        )

        val ordinaryReq = MoneyRequest(
            id = "req_sample_2",
            groupId = collegeGroup.id,
            requestorId = self.id, // Your own request — anonymous to Elena and Maya!
            amount = 300.0,
            currency = "USD",
            dateNeededMillis = nowMillis + 3 * day,
            dateReturnMillis = nowMillis + 30 * day,
            type = RequestType.ORDINARY,
            note = "Bridging laptop repair invoice until payday.",
            createdAtMillis = nowMillis - 20 * 3_600_000L
        )

        val elenaOffer = LendOffer(
            id = "off_sample_1",
            requestId = ordinaryReq.id,
            groupId = collegeGroup.id,
            lenderId = elena.id,
            lenderName = elena.displayName,
            lenderPhone = elena.phoneNumber,
            lenderEmail = elena.email,
            amount = 300.0,
            currency = "USD",
            dateCanLendMillis = nowMillis + 2 * day,
            datePaybackNeededMillis = nowMillis + 30 * day,
            note = "Happy to send via Zelle or bank transfer — text me!",
            createdAtMillis = nowMillis - 10 * 3_600_000L
        )

        val notifForSelf1 = AppNotification(
            id = "ntf_sample_1",
            recipientId = self.id,
            groupId = familyGroup.id,
            requestId = emergencyReq.id,
            kind = NotificationKind.NEW_REQUEST,
            title = "EMERGENCY request in ${familyGroup.name}",
            body = "$ANONYMOUS_REQUESTOR_LABEL asked for \$450 USD. Your response will show your name.",
            isRead = false,
            createdAtMillis = nowMillis - 2 * 3_600_000L
        )

        val notifForSelf2 = AppNotification(
            id = "ntf_sample_2",
            recipientId = self.id,
            groupId = collegeGroup.id,
            requestId = ordinaryReq.id,
            kind = NotificationKind.OFFER_RECEIVED,
            title = "${elena.displayName} offered to help",
            body = "${elena.displayName} can lend \$300 USD in ${collegeGroup.name}. Reach out to arrange the transfer.",
            isRead = false,
            createdAtMillis = nowMillis - 10 * 3_600_000L
        )

        return FriendlyState(
            currentUserId = self.id,
            contacts = listOf(self, maya, david, elena),
            groups = listOf(familyGroup, collegeGroup),
            directoryGroups = listOf(joinableTripGroup),
            requests = listOf(emergencyReq, ordinaryReq),
            offers = listOf(elenaOffer),
            transactions = emptyList(),
            notifications = listOf(notifForSelf1, notifForSelf2)
        )
    }

    fun startOfTodayMillis(): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    // ---- JSON Persistence ----

    fun serialize(state: FriendlyState): String {
        val root = JSONObject()
        root.put("currentUserId", state.currentUserId)

        root.put("contacts", JSONArray().apply {
            state.contacts.forEach { c ->
                put(JSONObject().apply {
                    put("id", c.id)
                    put("displayName", c.displayName)
                    put("phoneNumber", c.phoneNumber)
                    put("email", c.email)
                    put("isCurrentUser", c.isCurrentUser)
                })
            }
        })

        fun groupToJson(g: FriendlyGroup) = JSONObject().apply {
            put("id", g.id)
            put("name", g.name)
            put("description", g.description)
            put("inviteCode", g.inviteCode)
            put("memberIds", JSONArray(g.memberIds))
            put("createdByUserId", g.createdByUserId)
            put("createdAtMillis", g.createdAtMillis)
        }

        root.put("groups", JSONArray().apply { state.groups.forEach { put(groupToJson(it)) } })
        root.put("directoryGroups", JSONArray().apply { state.directoryGroups.forEach { put(groupToJson(it)) } })

        root.put("requests", JSONArray().apply {
            state.requests.forEach { r ->
                put(JSONObject().apply {
                    put("id", r.id)
                    put("groupId", r.groupId)
                    put("requestorId", r.requestorId)
                    put("amount", r.amount)
                    put("currency", r.currency)
                    put("dateNeededMillis", r.dateNeededMillis)
                    put("dateReturnMillis", r.dateReturnMillis)
                    put("type", r.type.name)
                    put("note", r.note)
                    put("createdAtMillis", r.createdAtMillis)
                    put("hasRecordedTransaction", r.hasRecordedTransaction)
                })
            }
        })

        root.put("offers", JSONArray().apply {
            state.offers.forEach { o ->
                put(JSONObject().apply {
                    put("id", o.id)
                    put("requestId", o.requestId)
                    put("groupId", o.groupId)
                    put("lenderId", o.lenderId)
                    put("lenderName", o.lenderName)
                    put("lenderPhone", o.lenderPhone)
                    put("lenderEmail", o.lenderEmail)
                    put("amount", o.amount)
                    put("currency", o.currency)
                    put("dateCanLendMillis", o.dateCanLendMillis)
                    put("datePaybackNeededMillis", o.datePaybackNeededMillis)
                    put("note", o.note)
                    put("createdAtMillis", o.createdAtMillis)
                })
            }
        })

        root.put("transactions", JSONArray().apply {
            state.transactions.forEach { t ->
                put(JSONObject().apply {
                    put("id", t.id)
                    put("requestId", t.requestId)
                    put("offerId", t.offerId)
                    put("groupId", t.groupId)
                    put("lenderId", t.lenderId)
                    put("lenderName", t.lenderName)
                    put("amount", t.amount)
                    put("currency", t.currency)
                    put("dateGivenMillis", t.dateGivenMillis)
                    put("expectedReturnDateMillis", t.expectedReturnDateMillis)
                    put("note", t.note)
                    put("status", t.status.name)
                    if (t.repaidDateMillis != null) put("repaidDateMillis", t.repaidDateMillis)
                    put("repaidNote", t.repaidNote)
                    put("createdAtMillis", t.createdAtMillis)
                    if (t.closedAtMillis != null) put("closedAtMillis", t.closedAtMillis)
                })
            }
        })

        root.put("notifications", JSONArray().apply {
            state.notifications.forEach { n ->
                put(JSONObject().apply {
                    put("id", n.id)
                    put("recipientId", n.recipientId)
                    put("groupId", n.groupId)
                    if (n.requestId != null) put("requestId", n.requestId)
                    if (n.transactionId != null) put("transactionId", n.transactionId)
                    put("kind", n.kind.name)
                    put("title", n.title)
                    put("body", n.body)
                    put("isRead", n.isRead)
                    put("createdAtMillis", n.createdAtMillis)
                })
            }
        })

        return root.toString()
    }

    fun deserialize(raw: String): FriendlyState {
        return runCatching {
            val root = JSONObject(raw)
            val currentUserId = root.optString("currentUserId", FriendlyState.DEFAULT_SELF_ID)

            val contactsArr = root.optJSONArray("contacts") ?: JSONArray()
            val contacts = buildList {
                for (i in 0 until contactsArr.length()) {
                    val o = contactsArr.getJSONObject(i)
                    add(
                        FriendlyContact(
                            id = o.getString("id"),
                            displayName = o.getString("displayName"),
                            phoneNumber = o.optString("phoneNumber", ""),
                            email = o.optString("email", ""),
                            isCurrentUser = o.optBoolean("isCurrentUser", false)
                        )
                    )
                }
            }.ifEmpty { listOf(FriendlyState.defaultSelfContact()) }

            fun parseGroups(arr: JSONArray?): List<FriendlyGroup> = buildList {
                if (arr == null) return@buildList
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val mArr = o.optJSONArray("memberIds") ?: JSONArray()
                    val members = (0 until mArr.length()).map { mArr.getString(it) }
                    add(
                        FriendlyGroup(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            description = o.optString("description", ""),
                            inviteCode = o.getString("inviteCode"),
                            memberIds = members,
                            createdByUserId = o.optString("createdByUserId", currentUserId),
                            createdAtMillis = o.optLong("createdAtMillis", 0L)
                        )
                    )
                }
            }

            val reqArr = root.optJSONArray("requests") ?: JSONArray()
            val requests = buildList {
                for (i in 0 until reqArr.length()) {
                    val o = reqArr.getJSONObject(i)
                    add(
                        MoneyRequest(
                            id = o.getString("id"),
                            groupId = o.getString("groupId"),
                            requestorId = o.getString("requestorId"),
                            amount = o.getDouble("amount"),
                            currency = o.optString("currency", "USD"),
                            dateNeededMillis = o.getLong("dateNeededMillis"),
                            dateReturnMillis = o.getLong("dateReturnMillis"),
                            type = runCatching { RequestType.valueOf(o.getString("type")) }
                                .getOrDefault(RequestType.ORDINARY),
                            note = o.optString("note", ""),
                            createdAtMillis = o.optLong("createdAtMillis", 0L),
                            hasRecordedTransaction = o.optBoolean("hasRecordedTransaction")
                        )
                    )
                }
            }

            val offArr = root.optJSONArray("offers") ?: JSONArray()
            val offers = buildList {
                for (i in 0 until offArr.length()) {
                    val o = offArr.getJSONObject(i)
                    add(
                        LendOffer(
                            id = o.getString("id"),
                            requestId = o.getString("requestId"),
                            groupId = o.getString("groupId"),
                            lenderId = o.getString("lenderId"),
                            lenderName = o.getString("lenderName"),
                            lenderPhone = o.optString("lenderPhone", ""),
                            lenderEmail = o.optString("lenderEmail", ""),
                            amount = o.getDouble("amount"),
                            currency = o.optString("currency", "USD"),
                            dateCanLendMillis = o.getLong("dateCanLendMillis"),
                            datePaybackNeededMillis = o.getLong("datePaybackNeededMillis"),
                            note = o.optString("note", ""),
                            createdAtMillis = o.optLong("createdAtMillis", 0L)
                        )
                    )
                }
            }

            val txArr = root.optJSONArray("transactions") ?: JSONArray()
            val transactions = buildList {
                for (i in 0 until txArr.length()) {
                    val o = txArr.getJSONObject(i)
                    add(
                        LoanTransaction(
                            id = o.getString("id"),
                            requestId = o.getString("requestId"),
                            offerId = o.getString("offerId"),
                            groupId = o.getString("groupId"),
                            lenderId = o.getString("lenderId"),
                            lenderName = o.getString("lenderName"),
                            amount = o.getDouble("amount"),
                            currency = o.optString("currency", "USD"),
                            dateGivenMillis = o.getLong("dateGivenMillis"),
                            expectedReturnDateMillis = o.getLong("expectedReturnDateMillis"),
                            note = o.optString("note", ""),
                            status = runCatching { TransactionStatus.valueOf(o.getString("status")) }
                                .getOrDefault(TransactionStatus.ACTIVE_LOAN),
                            repaidDateMillis = if (o.has("repaidDateMillis")) o.getLong("repaidDateMillis") else null,
                            repaidNote = o.optString("repaidNote", ""),
                            createdAtMillis = o.optLong("createdAtMillis", 0L),
                            closedAtMillis = if (o.has("closedAtMillis")) o.getLong("closedAtMillis") else null
                        )
                    )
                }
            }

            val ntfArr = root.optJSONArray("notifications") ?: JSONArray()
            val notifications = buildList {
                for (i in 0 until ntfArr.length()) {
                    val o = ntfArr.getJSONObject(i)
                    add(
                        AppNotification(
                            id = o.getString("id"),
                            recipientId = o.getString("recipientId"),
                            groupId = o.getString("groupId"),
                            requestId = if (o.has("requestId")) o.getString("requestId") else null,
                            transactionId = if (o.has("transactionId")) o.getString("transactionId") else null,
                            kind = runCatching { NotificationKind.valueOf(o.getString("kind")) }
                                .getOrDefault(NotificationKind.NEW_REQUEST),
                            title = o.getString("title"),
                            body = o.getString("body"),
                            isRead = o.optBoolean("isRead", false),
                            createdAtMillis = o.optLong("createdAtMillis", 0L)
                        )
                    )
                }
            }

            FriendlyState(
                currentUserId = currentUserId,
                contacts = contacts,
                groups = parseGroups(root.optJSONArray("groups")),
                directoryGroups = parseGroups(root.optJSONArray("directoryGroups")),
                requests = requests,
                offers = offers,
                transactions = transactions,
                notifications = notifications
            )
        }.getOrElse {
            FriendlyState()
        }
    }
}
