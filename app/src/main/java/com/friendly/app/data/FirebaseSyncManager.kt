package com.friendly.app.data

import android.content.Context
import android.util.Log
import com.friendly.app.model.AppNotification
import com.friendly.app.model.FriendlyContact
import com.friendly.app.model.FriendlyGroup
import com.friendly.app.model.LendOffer
import com.friendly.app.model.LoanTransaction
import com.friendly.app.model.MoneyRequest
import com.friendly.app.model.NotificationKind
import com.friendly.app.model.RequestType
import com.friendly.app.model.TransactionStatus
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.firestore
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await
import java.util.Locale

data class CloudSnapshot(
    val isConnected: Boolean = false,
    val isInitializing: Boolean = true,
    val uid: String? = null,
    val statusText: String = "Connecting to real-time sync…",
    val error: String? = null,
    val groups: List<FriendlyGroup> = emptyList(),
    val memberProfiles: Map<String, FriendlyContact> = emptyMap(),
    val requests: List<MoneyRequest> = emptyList(),
    val offers: List<LendOffer> = emptyList(),
    val transactions: List<LoanTransaction> = emptyList(),
    val notifications: List<AppNotification> = emptyList()
)

/**
 * Manages Firebase Anonymous Auth, real-time Firestore snapshot listeners, and atomic
 * WriteBatch mutations matching firestore.rules.
 *
 * Privacy invariants preserved in Firestore:
 * - MoneyRequest documents NEVER store requestor name, phone, or email.
 * - LoanTransaction documents NEVER store requestor identity.
 * - New request and repayment notifications NEVER include the requestor's name.
 */
class FirebaseSyncManager(
    private val appContext: Context,
    private val onIncomingNotification: (AppNotification) -> Unit
) {
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val db: FirebaseFirestore = Firebase.firestore

    private val _snapshot = MutableStateFlow(CloudSnapshot())
    val snapshot: StateFlow<CloudSnapshot> = _snapshot.asStateFlow()

    private var groupsListener: ListenerRegistration? = null
    private var notificationsListener: ListenerRegistration? = null
    private val groupSubListeners = mutableMapOf<String, MutableList<ListenerRegistration>>()

    private val requestsByGroup = mutableMapOf<String, List<MoneyRequest>>()
    private val offersByGroup = mutableMapOf<String, List<LendOffer>>()
    private val transactionsByGroup = mutableMapOf<String, List<LoanTransaction>>()

    private var notificationsInitialized = false
    private val seenNotificationIds = mutableSetOf<String>()

    suspend fun start(defaultDisplayName: String, defaultPhone: String): Result<String> {
        return try {
            val currentUser = auth.currentUser ?: auth.signInAnonymously().await().user
            val uid = currentUser?.uid
                ?: return Result.failure(IllegalStateException("Firebase sign-in returned no user."))

            // Ensure profile document exists / load saved cloud profile.
            val userDoc = runCatching {
                db.collection(COL_USERS).document(uid).get().await()
            }.getOrNull()
            val savedProfile = if (userDoc == null || !userDoc.exists()) {
                val cleanName = defaultDisplayName.trim().ifBlank { "Member" }.take(100)
                val cleanPhone = defaultPhone.trim().take(40)
                db.collection(COL_USERS).document(uid).set(
                    mapOf(
                        "uid" to uid,
                        "displayName" to cleanName,
                        "phoneNumber" to cleanPhone,
                        "email" to "",
                        "updatedAtMillis" to System.currentTimeMillis()
                    )
                ).await()
                FriendlyContact(
                    id = uid,
                    displayName = cleanName,
                    phoneNumber = cleanPhone,
                    email = "",
                    isCurrentUser = true
                )
            } else {
                FriendlyContact(
                    id = uid,
                    displayName = userDoc.getString("displayName")?.takeIf { it.isNotBlank() } ?: defaultDisplayName.ifBlank { "Member" },
                    phoneNumber = userDoc.getString("phoneNumber").orEmpty(),
                    email = userDoc.getString("email").orEmpty(),
                    isCurrentUser = true
                )
            }

            // Register this device's FCM token for background push notifications.
            runCatching { FriendlyMessagingService.syncCurrentToken(appContext, uid) }

            attachRootListeners(uid)
            _snapshot.update {
                it.copy(
                    isConnected = true,
                    isInitializing = false,
                    uid = uid,
                    statusText = "Real-time sync active",
                    error = null,
                    memberProfiles = it.memberProfiles + (uid to savedProfile)
                )
            }
            Result.success(uid)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to initialize Firebase sync", e)
            _snapshot.update {
                it.copy(
                    isConnected = false,
                    isInitializing = false,
                    statusText = "Offline — using local mode",
                    error = e.localizedMessage
                )
            }
            Result.failure(e)
        }
    }

    private fun attachRootListeners(uid: String) {
        detachAllListeners()
        notificationsInitialized = false
        seenNotificationIds.clear()

        notificationsListener = db.collection(COL_USERS)
            .document(uid)
            .collection(COL_NOTIFICATIONS)
            .orderBy("createdAtMillis", Query.Direction.DESCENDING)
            .limit(200)
            .addSnapshotListener { querySnapshot, error ->
                if (error != null) {
                    Log.w(TAG, "Notifications listener error", error)
                    return@addSnapshotListener
                }
                val docs = querySnapshot?.documents ?: return@addSnapshotListener
                val items = docs.mapNotNull { it.toAppNotification() }
                if (!notificationsInitialized) {
                    seenNotificationIds.addAll(items.map { it.id })
                    notificationsInitialized = true
                } else {
                    items.forEach { n ->
                        if (seenNotificationIds.add(n.id) && !n.isRead) {
                            onIncomingNotification(n)
                        }
                    }
                }
                _snapshot.update { it.copy(notifications = items, isConnected = true) }
            }

        groupsListener = db.collection(COL_GROUPS)
            .whereArrayContains("memberIds", uid)
            .addSnapshotListener(MetadataChanges.INCLUDE) { querySnapshot, error ->
                if (error != null) {
                    Log.w(TAG, "Groups listener error", error)
                    _snapshot.update { it.copy(error = error.localizedMessage) }
                    return@addSnapshotListener
                }
                val docs = querySnapshot?.documents ?: return@addSnapshotListener
                val groups = docs.mapNotNull { it.toFriendlyGroup() }
                    .sortedByDescending { it.createdAtMillis }
                val profiles = mutableMapOf<String, FriendlyContact>()
                docs.forEach { doc ->
                    profiles.putAll(doc.extractMemberProfiles(uid))
                }
                // Wait until the server confirms group creation/membership before attaching
                // subcollection listeners; otherwise latency-compensated local writes trigger
                // PERMISSION_DENIED because exists(/groups/{id}) is still false on the server.
                val confirmedGroupIds = docs
                    .filter { !it.metadata.hasPendingWrites() }
                    .mapNotNull { it.toFriendlyGroup()?.id }
                    .toSet()
                syncGroupSubListeners(confirmedGroupIds)
                _snapshot.update {
                    it.copy(
                        groups = groups,
                        memberProfiles = profiles,
                        isConnected = true
                    )
                }
            }
    }

    private fun syncGroupSubListeners(activeGroupIds: Set<String>) {
        // Remove listeners for groups user is no longer part of.
        val removed = groupSubListeners.keys - activeGroupIds
        removed.forEach { groupId ->
            groupSubListeners.remove(groupId)?.forEach { it.remove() }
            requestsByGroup.remove(groupId)
            offersByGroup.remove(groupId)
            transactionsByGroup.remove(groupId)
        }

        // Attach listeners for newly joined groups.
        val added = activeGroupIds - groupSubListeners.keys
        added.forEach { groupId ->
            val groupRef = db.collection(COL_GROUPS).document(groupId)
            val reqReg = groupRef.collection(COL_REQUESTS)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        Log.w(TAG, "Requests listener error for $groupId", err)
                        return@addSnapshotListener
                    }
                    requestsByGroup[groupId] = snap?.documents?.mapNotNull { it.toMoneyRequest() }.orEmpty()
                    publishGroupCollections()
                }
            val offReg = groupRef.collection(COL_OFFERS)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        Log.w(TAG, "Offers listener error for $groupId", err)
                        return@addSnapshotListener
                    }
                    offersByGroup[groupId] = snap?.documents?.mapNotNull { it.toLendOffer() }.orEmpty()
                    publishGroupCollections()
                }
            val txReg = groupRef.collection(COL_TRANSACTIONS)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        Log.w(TAG, "Transactions listener error for $groupId", err)
                        return@addSnapshotListener
                    }
                    transactionsByGroup[groupId] = snap?.documents?.mapNotNull { it.toLoanTransaction() }.orEmpty()
                    publishGroupCollections()
                }
            groupSubListeners[groupId] = mutableListOf(reqReg, offReg, txReg)
        }

        if (removed.isNotEmpty()) {
            publishGroupCollections()
        }
    }

    private fun publishGroupCollections() {
        val allRequests = requestsByGroup.values.flatten().sortedByDescending { it.createdAtMillis }
        val requestKeys = allRequests.map { it.groupId to it.id }.toSet()
        val allOffers = offersByGroup.values.flatten()
            .filter { (it.groupId to it.requestId) in requestKeys }
            .sortedByDescending { it.createdAtMillis }
        val allTxs = transactionsByGroup.values.flatten().sortedByDescending { it.createdAtMillis }
        _snapshot.update {
            it.copy(
                requests = allRequests,
                offers = allOffers,
                transactions = allTxs
            )
        }
    }

    fun detachAllListeners() {
        groupsListener?.remove()
        groupsListener = null
        notificationsListener?.remove()
        notificationsListener = null
        groupSubListeners.values.flatten().forEach { it.remove() }
        groupSubListeners.clear()
        requestsByGroup.clear()
        offersByGroup.clear()
        transactionsByGroup.clear()
    }

    // ---- Cloud Mutations ----

    suspend fun upsertUserProfile(
        uid: String,
        displayName: String,
        phoneNumber: String,
        email: String,
        joinedGroupIds: List<String>
    ): Result<Unit> = runCatching {
        val cleanName = displayName.trim().take(100)
        val cleanPhone = phoneNumber.trim().take(40)
        val cleanEmail = email.trim().take(120)
        val now = System.currentTimeMillis()
        val batch = db.batch()
        batch.set(
            db.collection(COL_USERS).document(uid),
            mapOf(
                "uid" to uid,
                "displayName" to cleanName,
                "phoneNumber" to cleanPhone,
                "email" to cleanEmail,
                "updatedAtMillis" to now
            )
        )
        val profileMap = profileToMap(cleanName, cleanPhone, cleanEmail)
        joinedGroupIds.forEach { groupId ->
            batch.update(
                db.collection(COL_GROUPS).document(groupId),
                "memberProfiles.$uid",
                profileMap
            )
        }
        batch.commit().await()
    }

    suspend fun createGroup(
        uid: String,
        group: FriendlyGroup,
        memberProfiles: Map<String, FriendlyContact>
    ): Result<Unit> = runCatching {
        val code = group.inviteCode.trim().uppercase(Locale.US)
        val profilesMap = memberProfiles.mapValues { (_, c) ->
            profileToMap(c.displayName, c.phoneNumber, c.email)
        }
        val groupPayload = mapOf(
            "id" to group.id,
            "name" to group.name.trim().take(120),
            "description" to group.description.trim().take(500),
            "inviteCode" to code,
            "memberIds" to (group.memberIds + uid).distinct(),
            "memberProfiles" to profilesMap,
            "createdByUserId" to uid,
            "createdAtMillis" to group.createdAtMillis
        )
        val invitePayload = mapOf(
            "groupId" to group.id,
            "inviteCode" to code,
            "groupName" to group.name.trim().take(120),
            "createdByUserId" to uid,
            "createdAtMillis" to group.createdAtMillis
        )
        val batch = db.batch()
        batch.set(db.collection(COL_GROUPS).document(group.id), groupPayload)
        batch.set(db.collection(COL_GROUP_INVITES).document(code), invitePayload)
        batch.commit().await()
    }

    suspend fun addMembersToGroup(
        groupId: String,
        newContacts: List<FriendlyContact>
    ): Result<Unit> = runCatching {
        val updates = mutableMapOf<String, Any>(
            "memberIds" to FieldValue.arrayUnion(*newContacts.map { it.id }.toTypedArray())
        )
        newContacts.forEach { c ->
            updates["memberProfiles.${c.id}"] = profileToMap(c.displayName, c.phoneNumber, c.email)
        }
        db.collection(COL_GROUPS).document(groupId).update(updates).await()
    }

    suspend fun joinGroupByCode(
        uid: String,
        myProfile: FriendlyContact,
        rawCode: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<String> = runCatching {
        val code = rawCode.trim().uppercase(Locale.US)
        if (code.isBlank()) throw IllegalArgumentException("Please enter a group invite code.")

        val inviteDoc = db.collection(COL_GROUP_INVITES).document(code).get().await()
        if (!inviteDoc.exists()) {
            throw IllegalArgumentException("No group found with code \"$code\". Check the code or ask a group member.")
        }
        val groupId = inviteDoc.getString("groupId")
            ?: throw IllegalStateException("Invite record is missing group ID.")
        val groupName = inviteDoc.getString("groupName") ?: "Group"

        if (_snapshot.value.groups.any { it.id == groupId }) {
            throw IllegalArgumentException("You are already a member of \"$groupName\".")
        }

        val notif = AppNotification(
            id = FriendlyRepository.generateId("ntf"),
            recipientId = uid,
            groupId = groupId,
            kind = NotificationKind.GROUP_JOINED,
            title = "Joined $groupName",
            body = "You joined \"$groupName\" using code $code.",
            isRead = false,
            createdAtMillis = nowMillis
        )
        val batch = db.batch()
        batch.update(
            db.collection(COL_GROUPS).document(groupId),
            mapOf(
                "memberIds" to FieldValue.arrayUnion(uid),
                "memberProfiles.$uid" to profileToMap(myProfile.displayName, myProfile.phoneNumber, myProfile.email)
            )
        )
        batch.set(
            db.collection(COL_USERS).document(uid).collection(COL_NOTIFICATIONS).document(notif.id),
            notif.toFirestoreMap(senderId = uid)
        )
        batch.commit().await()
        groupName
    }

    suspend fun createRequest(
        uid: String,
        request: MoneyRequest,
        notifications: List<AppNotification>
    ): Result<Unit> = runCatching {
        val batch = db.batch()
        batch.set(
            db.collection(COL_GROUPS).document(request.groupId)
                .collection(COL_REQUESTS).document(request.id),
            request.toFirestoreMap()
        )
        notifications.filter { isRemoteUid(it.recipientId) }.forEach { notif ->
            batch.set(
                db.collection(COL_USERS).document(notif.recipientId)
                    .collection(COL_NOTIFICATIONS).document(notif.id),
                notif.toFirestoreMap(senderId = uid)
            )
        }
        batch.commit().await()
    }

    suspend fun createOffer(
        uid: String,
        offer: LendOffer,
        notification: AppNotification
    ): Result<Unit> = runCatching {
        val batch = db.batch()
        batch.set(
            db.collection(COL_GROUPS).document(offer.groupId)
                .collection(COL_OFFERS).document(offer.id),
            offer.toFirestoreMap()
        )
        if (isRemoteUid(notification.recipientId)) {
            batch.set(
                db.collection(COL_USERS).document(notification.recipientId)
                    .collection(COL_NOTIFICATIONS).document(notification.id),
                notification.toFirestoreMap(senderId = uid)
            )
        }
        batch.commit().await()
    }

    suspend fun recordTransaction(
        uid: String,
        tx: LoanTransaction,
        notification: AppNotification
    ): Result<Unit> = runCatching {
        val batch = db.batch()
        val group = db.collection(COL_GROUPS).document(tx.groupId)
        batch.update(group.collection(COL_REQUESTS).document(tx.requestId), "recordedTransactionId", tx.id)
        batch.set(
            group.collection(COL_TRANSACTIONS).document(tx.id),
            tx.toFirestoreMap()
        )
        if (isRemoteUid(notification.recipientId)) {
            batch.set(
                db.collection(COL_USERS).document(notification.recipientId)
                    .collection(COL_NOTIFICATIONS).document(notification.id),
                notification.toFirestoreMap(senderId = uid)
            )
        }
        batch.commit().await()
    }

    suspend fun deleteRequest(request: MoneyRequest): Result<Unit> = runCatching {
        FirebaseFunctions.getInstance().getHttpsCallable("deleteMoneyRequest")
            .call(mapOf("groupId" to request.groupId, "requestId" to request.id))
            .await()
    }

    suspend fun registerPaidBack(
        uid: String,
        tx: LoanTransaction,
        notification: AppNotification
    ): Result<Unit> = runCatching {
        val batch = db.batch()
        batch.update(
            db.collection(COL_GROUPS).document(tx.groupId)
                .collection(COL_TRANSACTIONS).document(tx.id),
            mapOf(
                "status" to TransactionStatus.REPAID_PENDING_CLOSURE.name,
                "repaidDateMillis" to tx.repaidDateMillis,
                "repaidNote" to tx.repaidNote.take(1000)
            )
        )
        if (isRemoteUid(notification.recipientId)) {
            batch.set(
                db.collection(COL_USERS).document(notification.recipientId)
                    .collection(COL_NOTIFICATIONS).document(notification.id),
                notification.toFirestoreMap(senderId = uid)
            )
        }
        batch.commit().await()
    }

    suspend fun closeTransaction(
        uid: String,
        tx: LoanTransaction,
        notification: AppNotification
    ): Result<Unit> = runCatching {
        val batch = db.batch()
        batch.update(
            db.collection(COL_GROUPS).document(tx.groupId)
                .collection(COL_TRANSACTIONS).document(tx.id),
            mapOf(
                "status" to TransactionStatus.CLOSED.name,
                "closedAtMillis" to tx.closedAtMillis
            )
        )
        if (isRemoteUid(notification.recipientId)) {
            batch.set(
                db.collection(COL_USERS).document(notification.recipientId)
                    .collection(COL_NOTIFICATIONS).document(notification.id),
                notification.toFirestoreMap(senderId = uid)
            )
        }
        batch.commit().await()
    }

    suspend fun reopenTransaction(tx: LoanTransaction): Result<Unit> = runCatching {
        db.collection(COL_GROUPS).document(tx.groupId)
            .collection(COL_TRANSACTIONS).document(tx.id)
            .update(
                mapOf(
                    "status" to TransactionStatus.ACTIVE_LOAN.name,
                    "repaidDateMillis" to null,
                    "repaidNote" to ""
                )
            ).await()
    }

    suspend fun markNotificationRead(uid: String, notificationId: String): Result<Unit> = runCatching {
        db.collection(COL_USERS).document(uid)
            .collection(COL_NOTIFICATIONS).document(notificationId)
            .update("isRead", true)
            .await()
    }

    suspend fun markAllNotificationsRead(uid: String, unreadIds: List<String>): Result<Unit> = runCatching {
        if (unreadIds.isEmpty()) return@runCatching
        val batch = db.batch()
        unreadIds.forEach { id ->
            batch.update(
                db.collection(COL_USERS).document(uid)
                    .collection(COL_NOTIFICATIONS).document(id),
                "isRead",
                true
            )
        }
        batch.commit().await()
    }

    companion object {
        private const val TAG = "FirebaseSyncManager"
        private const val COL_USERS = "users"
        private const val COL_NOTIFICATIONS = "notifications"
        private const val COL_GROUPS = "groups"
        private const val COL_GROUP_INVITES = "groupInvites"
        private const val COL_REQUESTS = "requests"
        private const val COL_OFFERS = "offers"
        private const val COL_TRANSACTIONS = "transactions"

        fun isRemoteUid(id: String): Boolean =
            id.isNotBlank() &&
                !id.startsWith("ct_") &&
                !id.startsWith("demo_") &&
                id != "self_user"

        private fun profileToMap(name: String, phone: String, email: String): Map<String, String> =
            mapOf(
                "displayName" to name.trim().ifBlank { "Member" }.take(100),
                "phoneNumber" to phone.trim().take(40),
                "email" to email.trim().take(120)
            )

        private fun MoneyRequest.toFirestoreMap(): Map<String, Any?> = mapOf(
            "id" to id,
            "groupId" to groupId,
            "requestorId" to requestorId,
            "amount" to amount,
            "currency" to currency.uppercase(Locale.US),
            "dateNeededMillis" to dateNeededMillis,
            "dateReturnMillis" to dateReturnMillis,
            "type" to type.name,
            "note" to note.take(1000),
            "createdAtMillis" to createdAtMillis
        )

        private fun LendOffer.toFirestoreMap(): Map<String, Any?> = mapOf(
            "id" to id,
            "requestId" to requestId,
            "groupId" to groupId,
            "lenderId" to lenderId,
            "lenderName" to lenderName.trim().ifBlank { "Member" }.take(100),
            "lenderPhone" to lenderPhone.trim().take(40),
            "lenderEmail" to lenderEmail.trim().take(120),
            "amount" to amount,
            "currency" to currency.uppercase(Locale.US),
            "dateCanLendMillis" to dateCanLendMillis,
            "datePaybackNeededMillis" to datePaybackNeededMillis,
            "note" to note.take(1000),
            "createdAtMillis" to createdAtMillis
        )

        private fun LoanTransaction.toFirestoreMap(): Map<String, Any?> = mapOf(
            "id" to id,
            "requestId" to requestId,
            "offerId" to offerId,
            "groupId" to groupId,
            "lenderId" to lenderId,
            "lenderName" to lenderName.trim().ifBlank { "Member" }.take(100),
            "amount" to amount,
            "currency" to currency.uppercase(Locale.US),
            "dateGivenMillis" to dateGivenMillis,
            "expectedReturnDateMillis" to expectedReturnDateMillis,
            "note" to note.take(1000),
            "status" to status.name,
            "repaidDateMillis" to repaidDateMillis,
            "repaidNote" to repaidNote.take(1000),
            "createdAtMillis" to createdAtMillis,
            "closedAtMillis" to closedAtMillis
        )

        private fun AppNotification.toFirestoreMap(senderId: String): Map<String, Any?> = mapOf(
            "id" to id,
            "recipientId" to recipientId,
            "senderId" to senderId,
            "groupId" to groupId,
            "requestId" to requestId,
            "transactionId" to transactionId,
            "kind" to kind.name,
            "title" to title.take(160),
            "body" to body.take(600),
            "isRead" to isRead,
            "createdAtMillis" to createdAtMillis
        )

        @Suppress("UNCHECKED_CAST")
        private fun DocumentSnapshot.toFriendlyGroup(): FriendlyGroup? {
            val id = getString("id") ?: id
            val name = getString("name") ?: return null
            val inviteCode = getString("inviteCode") ?: return null
            val memberIds = (get("memberIds") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
            return FriendlyGroup(
                id = id,
                name = name,
                description = getString("description").orEmpty(),
                inviteCode = inviteCode,
                memberIds = memberIds,
                createdByUserId = getString("createdByUserId").orEmpty(),
                createdAtMillis = getLong("createdAtMillis") ?: 0L
            )
        }

        private fun DocumentSnapshot.extractMemberProfiles(selfUid: String): Map<String, FriendlyContact> {
            val raw = get("memberProfiles") as? Map<*, *> ?: return emptyMap()
            val out = mutableMapOf<String, FriendlyContact>()
            raw.forEach { (k, v) ->
                val memberId = k as? String ?: return@forEach
                val info = v as? Map<*, *> ?: return@forEach
                val name = (info["displayName"] as? String).orEmpty().ifBlank { "Member" }
                val phone = (info["phoneNumber"] as? String).orEmpty()
                val email = (info["email"] as? String).orEmpty()
                out[memberId] = FriendlyContact(
                    id = memberId,
                    displayName = name,
                    phoneNumber = phone,
                    email = email,
                    isCurrentUser = memberId == selfUid
                )
            }
            return out
        }

        private fun DocumentSnapshot.toMoneyRequest(): MoneyRequest? {
            val id = getString("id") ?: id
            val groupId = getString("groupId") ?: return null
            val requestorId = getString("requestorId") ?: return null
            val amount = getDouble("amount") ?: return null
            return MoneyRequest(
                id = id,
                groupId = groupId,
                requestorId = requestorId,
                amount = amount,
                currency = getString("currency") ?: "USD",
                dateNeededMillis = getLong("dateNeededMillis") ?: 0L,
                dateReturnMillis = getLong("dateReturnMillis") ?: 0L,
                type = runCatching { RequestType.valueOf(getString("type").orEmpty()) }
                    .getOrDefault(RequestType.ORDINARY),
                note = getString("note").orEmpty(),
                createdAtMillis = getLong("createdAtMillis") ?: 0L,
                hasRecordedTransaction = !getString("recordedTransactionId").isNullOrBlank()
            )
        }

        private fun DocumentSnapshot.toLendOffer(): LendOffer? {
            val id = getString("id") ?: id
            val requestId = getString("requestId") ?: return null
            val groupId = getString("groupId") ?: return null
            val lenderId = getString("lenderId") ?: return null
            val amount = getDouble("amount") ?: return null
            return LendOffer(
                id = id,
                requestId = requestId,
                groupId = groupId,
                lenderId = lenderId,
                lenderName = getString("lenderName") ?: "Member",
                lenderPhone = getString("lenderPhone").orEmpty(),
                lenderEmail = getString("lenderEmail").orEmpty(),
                amount = amount,
                currency = getString("currency") ?: "USD",
                dateCanLendMillis = getLong("dateCanLendMillis") ?: 0L,
                datePaybackNeededMillis = getLong("datePaybackNeededMillis") ?: 0L,
                note = getString("note").orEmpty(),
                createdAtMillis = getLong("createdAtMillis") ?: 0L
            )
        }

        private fun DocumentSnapshot.toLoanTransaction(): LoanTransaction? {
            val id = getString("id") ?: id
            val requestId = getString("requestId") ?: return null
            val offerId = getString("offerId") ?: return null
            val groupId = getString("groupId") ?: return null
            val lenderId = getString("lenderId") ?: return null
            val amount = getDouble("amount") ?: return null
            return LoanTransaction(
                id = id,
                requestId = requestId,
                offerId = offerId,
                groupId = groupId,
                lenderId = lenderId,
                lenderName = getString("lenderName") ?: "Member",
                amount = amount,
                currency = getString("currency") ?: "USD",
                dateGivenMillis = getLong("dateGivenMillis") ?: 0L,
                expectedReturnDateMillis = getLong("expectedReturnDateMillis") ?: 0L,
                note = getString("note").orEmpty(),
                status = runCatching { TransactionStatus.valueOf(getString("status").orEmpty()) }
                    .getOrDefault(TransactionStatus.ACTIVE_LOAN),
                repaidDateMillis = getLong("repaidDateMillis"),
                repaidNote = getString("repaidNote").orEmpty(),
                createdAtMillis = getLong("createdAtMillis") ?: 0L,
                closedAtMillis = getLong("closedAtMillis")
            )
        }

        private fun DocumentSnapshot.toAppNotification(): AppNotification? {
            val id = getString("id") ?: id
            val recipientId = getString("recipientId") ?: return null
            val groupId = getString("groupId") ?: return null
            val title = getString("title") ?: return null
            val body = getString("body") ?: return null
            return AppNotification(
                id = id,
                recipientId = recipientId,
                groupId = groupId,
                requestId = getString("requestId"),
                transactionId = getString("transactionId"),
                kind = runCatching { NotificationKind.valueOf(getString("kind").orEmpty()) }
                    .getOrDefault(NotificationKind.NEW_REQUEST),
                title = title,
                body = body,
                isRead = getBoolean("isRead") ?: false,
                createdAtMillis = getLong("createdAtMillis") ?: 0L
            )
        }
    }
}
