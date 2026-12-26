package com.friendly.app.model

enum class RequestType(val label: String, val shortDesc: String) {
    EMERGENCY("EMERGENCY", "Immediate critical need"),
    URGENT("URGENT", "Time-sensitive support"),
    ORDINARY("ORDINARY", "Planned everyday need")
}

enum class CurrencyOption(val code: String, val symbol: String, val displayName: String) {
    USD("USD", "$", "US Dollar"),
    EUR("EUR", "€", "Euro"),
    GBP("GBP", "£", "British Pound"),
    INR("INR", "₹", "Indian Rupee"),
    CAD("CAD", "CA$", "Canadian Dollar"),
    AUD("AUD", "A$", "Australian Dollar"),
    JPY("JPY", "¥", "Japanese Yen"),
    SGD("SGD", "S$", "Singapore Dollar");

    companion object {
        fun fromCode(code: String): CurrencyOption =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: USD
    }
}

enum class TransactionStatus(val label: String) {
    ACTIVE_LOAN("Active Loan"),
    REPAID_PENDING_CLOSURE("Repaid · Pending Close"),
    CLOSED("Closed")
}

enum class NotificationKind {
    NEW_REQUEST,
    OFFER_RECEIVED,
    TRANSACTION_RECORDED,
    REPAYMENT_REGISTERED,
    TRANSACTION_CLOSED,
    GROUP_JOINED
}

/**
 * Represents a contact imported from the device's phone contacts (similar to Splitwise).
 */
data class FriendlyContact(
    val id: String,
    val displayName: String,
    val phoneNumber: String,
    val email: String = "",
    val isCurrentUser: Boolean = false
)

/**
 * Lightweight device contact row returned by ContactsContract when browsing phone contacts.
 */
data class DevicePhoneContact(
    val lookupKey: String,
    val displayName: String,
    val phoneNumber: String,
    val email: String = ""
)

data class FriendlyGroup(
    val id: String,
    val name: String,
    val description: String = "",
    val inviteCode: String,
    val memberIds: List<String>,
    val createdByUserId: String,
    val createdAtMillis: Long
)

/**
 * A confidential money request within a group.
 * PRIVACY: Requestor name/phone/email are intentionally NOT stored on this model.
 * Only [requestorId] is stored internally to check ownership and route replies.
 */
data class MoneyRequest(
    val id: String,
    val groupId: String,
    val requestorId: String,
    val amount: Double,
    val currency: String,
    val dateNeededMillis: Long,
    val dateReturnMillis: Long,
    val type: RequestType,
    val note: String = "",
    val createdAtMillis: Long,
    val hasRecordedTransaction: Boolean = false
)

/**
 * A lender's response/offer to a request.
 * Per requirement 6d, the responding user's name IS displayed to the requestor.
 */
data class LendOffer(
    val id: String,
    val requestId: String,
    val groupId: String,
    val lenderId: String,
    val lenderName: String,
    val lenderPhone: String,
    val lenderEmail: String = "",
    val amount: Double,
    val currency: String,
    val dateCanLendMillis: Long,
    val datePaybackNeededMillis: Long,
    val note: String = "",
    val createdAtMillis: Long
)

/**
 * A recorded lending transaction.
 * PRIVACY: Per requirement 8, this record intentionally contains NO requestor name, phone, or email.
 */
data class LoanTransaction(
    val id: String,
    val requestId: String,
    val offerId: String,
    val groupId: String,
    val lenderId: String,
    val lenderName: String,
    val amount: Double,
    val currency: String,
    val dateGivenMillis: Long,
    val expectedReturnDateMillis: Long,
    val note: String = "",
    val status: TransactionStatus = TransactionStatus.ACTIVE_LOAN,
    val repaidDateMillis: Long? = null,
    val repaidNote: String = "",
    val createdAtMillis: Long,
    val closedAtMillis: Long? = null
)

/**
 * An in-app notification routed to a specific recipient member.
 * PRIVACY: For NEW_REQUEST / REPAYMENT_REGISTERED, the message NEVER contains the requestor's name.
 */
data class AppNotification(
    val id: String,
    val recipientId: String,
    val groupId: String,
    val requestId: String? = null,
    val transactionId: String? = null,
    val kind: NotificationKind,
    val title: String,
    val body: String,
    val isRead: Boolean = false,
    val createdAtMillis: Long
)

/**
 * Snapshot of the entire FRIENDLY app state persisted to local storage.
 */
data class FriendlyState(
    val currentUserId: String = DEFAULT_SELF_ID,
    val contacts: List<FriendlyContact> = listOf(defaultSelfContact()),
    val groups: List<FriendlyGroup> = emptyList(),
    val directoryGroups: List<FriendlyGroup> = emptyList(),
    val requests: List<MoneyRequest> = emptyList(),
    val offers: List<LendOffer> = emptyList(),
    val transactions: List<LoanTransaction> = emptyList(),
    val notifications: List<AppNotification> = emptyList()
) {
    val currentUser: FriendlyContact
        get() = contacts.firstOrNull { it.id == currentUserId }
            ?: contacts.firstOrNull { it.isCurrentUser }
            ?: defaultSelfContact()

    fun contactById(id: String): FriendlyContact? = contacts.firstOrNull { it.id == id }

    fun myGroups(): List<FriendlyGroup> = groups.filter { currentUserId in it.memberIds }

    fun notificationsForCurrentUser(): List<AppNotification> =
        notifications.filter { it.recipientId == currentUserId }
            .sortedByDescending { it.createdAtMillis }

    fun unreadNotificationCount(): Int =
        notifications.count { it.recipientId == currentUserId && !it.isRead }

    companion object {
        const val DEFAULT_SELF_ID = "self_user"

        fun defaultSelfContact(name: String = "You", phone: String = ""): FriendlyContact =
            FriendlyContact(
                id = DEFAULT_SELF_ID,
                displayName = name,
                phoneNumber = phone,
                isCurrentUser = true
            )
    }
}
