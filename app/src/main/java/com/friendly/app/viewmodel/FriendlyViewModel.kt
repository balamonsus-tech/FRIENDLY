package com.friendly.app.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.friendly.app.data.CloudSnapshot
import com.friendly.app.data.FirebaseSyncManager
import com.friendly.app.data.FriendlyRepository
import com.friendly.app.data.NotificationHelper
import com.friendly.app.data.PhoneContactsHelper
import com.friendly.app.data.deleteRequest
import com.friendly.app.model.DevicePhoneContact
import com.friendly.app.model.FriendlyContact
import com.friendly.app.model.FriendlyState
import com.friendly.app.model.RequestType
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SyncStatusUi(
    val isConnected: Boolean = false,
    val isInitializing: Boolean = true,
    val isLocalPreviewMode: Boolean = false,
    val uid: String? = null,
    val statusText: String = "Connecting to real-time sync…"
)

class FriendlyViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val firebaseSync = FirebaseSyncManager(
        appContext = application.applicationContext,
        onIncomingNotification = { notif ->
            NotificationHelper.postSystemNotification(getApplication(), notif)
        }
    )

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<FriendlyState> = _state.asStateFlow()

    private val _syncStatus = MutableStateFlow(SyncStatusUi())
    val syncStatus: StateFlow<SyncStatusUi> = _syncStatus.asStateFlow()

    private val _deviceContacts = MutableStateFlow<List<DevicePhoneContact>>(emptyList())
    val deviceContacts: StateFlow<List<DevicePhoneContact>> = _deviceContacts.asStateFlow()

    private val _loadingDeviceContacts = MutableStateFlow(false)
    val loadingDeviceContacts: StateFlow<Boolean> = _loadingDeviceContacts.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val _deletingRequestId = MutableStateFlow<String?>(null)
    val deletingRequestId: StateFlow<String?> = _deletingRequestId.asStateFlow()

    private var isLocalPreviewMode = false
    private var localContacts: List<FriendlyContact> = _state.value.contacts.filter {
        !it.isCurrentUser && !it.id.startsWith("demo_")
    }
    private var cachedMyProfile: FriendlyContact = _state.value.currentUser
    private var lastCloudSnapshot: CloudSnapshot = CloudSnapshot()

    init {
        viewModelScope.launch {
            firebaseSync.snapshot.collectLatest { cloud ->
                lastCloudSnapshot = cloud
                val uid = cloud.uid
                if (cloud.isConnected && uid != null) {
                    val cloudProfile = cloud.memberProfiles[uid]
                    if (cloudProfile != null) {
                        cachedMyProfile = cloudProfile.copy(isCurrentUser = true)
                    } else if (cachedMyProfile.id != uid) {
                        cachedMyProfile = cachedMyProfile.copy(id = uid, isCurrentUser = true)
                    }
                    _syncStatus.value = SyncStatusUi(
                        isConnected = true,
                        isInitializing = false,
                        isLocalPreviewMode = isLocalPreviewMode,
                        uid = uid,
                        statusText = if (isLocalPreviewMode) {
                            "Local test preview (cloud paused)"
                        } else {
                            "Real-time sync active"
                        }
                    )
                    if (!isLocalPreviewMode) {
                        applyCloudSnapshot(cloud, uid)
                    }
                } else {
                    _syncStatus.value = SyncStatusUi(
                        isConnected = false,
                        isInitializing = cloud.isInitializing,
                        isLocalPreviewMode = isLocalPreviewMode,
                        uid = uid,
                        statusText = cloud.statusText
                    )
                }
            }
        }

        viewModelScope.launch {
            firebaseSync.start(
                defaultDisplayName = cachedMyProfile.displayName,
                defaultPhone = cachedMyProfile.phoneNumber
            )
        }
    }

    private fun applyCloudSnapshot(cloud: CloudSnapshot, uid: String) {
        val mergedContacts = LinkedHashMap<String, FriendlyContact>()
        val selfContact = cachedMyProfile.copy(id = uid, isCurrentUser = true)
        mergedContacts[uid] = selfContact

        cloud.memberProfiles.forEach { (id, contact) ->
            if (id != uid) {
                mergedContacts[id] = contact.copy(isCurrentUser = false)
            }
        }
        localContacts.forEach { contact ->
            if (contact.id != uid && contact.id != FriendlyState.DEFAULT_SELF_ID) {
                mergedContacts.putIfAbsent(contact.id, contact.copy(isCurrentUser = false))
            }
        }

        val next = FriendlyState(
            currentUserId = uid,
            contacts = mergedContacts.values.toList(),
            groups = cloud.groups,
            directoryGroups = emptyList(),
            requests = cloud.requests,
            offers = cloud.offers,
            transactions = cloud.transactions,
            notifications = cloud.notifications
        )
        _state.value = next
        saveLocalCache(next)
    }

    private fun isCloudLive(): Boolean =
        !isLocalPreviewMode && lastCloudSnapshot.isConnected && lastCloudSnapshot.uid != null

    private fun activeCloudUid(): String? =
        if (isCloudLive()) lastCloudSnapshot.uid else null

    private fun loadInitialState(): FriendlyState {
        val raw = prefs.getString(KEY_STATE_JSON, null)
        return if (raw.isNullOrBlank()) {
            FriendlyState()
        } else {
            FriendlyRepository.deserialize(raw)
        }
    }

    private fun saveLocalCache(newState: FriendlyState) {
        prefs.edit().putString(KEY_STATE_JSON, FriendlyRepository.serialize(newState)).apply()
    }

    private fun persistLocal(newState: FriendlyState) {
        _state.value = newState
        saveLocalCache(newState)
    }

    private fun applyLocalResult(
        result: FriendlyRepository.MutationResult,
        postSystemAlertForBroadcast: Boolean = false
    ): Boolean {
        if (result.error != null) {
            _events.tryEmit(result.error)
            return false
        }
        persistLocal(result.state)
        if (postSystemAlertForBroadcast && result.dispatchedNotifications.isNotEmpty()) {
            NotificationHelper.postSystemNotification(
                getApplication(),
                result.dispatchedNotifications.first()
            )
        }
        result.message?.let { _events.tryEmit(it) }
        return true
    }

    fun loadPhoneContacts() {
        viewModelScope.launch {
            _loadingDeviceContacts.value = true
            val contacts = withContext(Dispatchers.IO) {
                PhoneContactsHelper.loadAllPhoneContacts(getApplication())
            }
            _deviceContacts.value = contacts
            _loadingDeviceContacts.value = false
        }
    }

    fun addSelectedDeviceContacts(selected: List<DevicePhoneContact>, autoAddToGroupId: String? = null) {
        val friendlyContacts = selected.map { PhoneContactsHelper.toFriendlyContact(it) }
        val result = FriendlyRepository.addOrUpdateContacts(_state.value, friendlyContacts)
        if (!applyLocalResult(result)) return
        localContacts = result.state.contacts.filter {
            !it.isCurrentUser && it.id != lastCloudSnapshot.uid && !it.id.startsWith("demo_")
        }
        if (!autoAddToGroupId.isNullOrBlank()) {
            addMembersToGroup(autoAddToGroupId, friendlyContacts.map { it.id })
        }
    }

    fun addPickedContactUri(uri: Uri, autoAddToGroupId: String? = null) {
        viewModelScope.launch {
            val contact = withContext(Dispatchers.IO) {
                PhoneContactsHelper.resolvePickedPhoneContact(getApplication(), uri)
            }
            if (contact == null) {
                _events.tryEmit("Selected contact doesn't have a phone number.")
                return@launch
            }
            val result = FriendlyRepository.addOrUpdateContacts(_state.value, listOf(contact))
            if (!applyLocalResult(result)) return@launch
            localContacts = result.state.contacts.filter {
                !it.isCurrentUser && it.id != lastCloudSnapshot.uid && !it.id.startsWith("demo_")
            }
            if (!autoAddToGroupId.isNullOrBlank()) {
                addMembersToGroup(autoAddToGroupId, listOf(contact.id))
            }
        }
    }

    fun removeContact(contactId: String) {
        val res = FriendlyRepository.removeContact(_state.value, contactId)
        if (applyLocalResult(res)) {
            localContacts = localContacts.filterNot { it.id == contactId }
        }
    }

    fun createGroup(name: String, description: String, memberIds: List<String>): Boolean {
        val result = FriendlyRepository.createGroup(_state.value, name, description, memberIds)
        if (result.error != null) {
            _events.tryEmit(result.error)
            return false
        }
        val uid = activeCloudUid()
        if (uid == null) {
            return applyLocalResult(result)
        }
        val createdGroup = result.state.groups.first()
        val profiles = createdGroup.memberIds.mapNotNull { id ->
            val contact = _state.value.contactById(id) ?: if (id == uid) cachedMyProfile else null
            contact?.let { id to it }
        }.toMap()
        viewModelScope.launch {
            firebaseSync.createGroup(uid, createdGroup, profiles)
                .onSuccess { _events.tryEmit(result.message ?: "Group created!") }
                .onFailure { _events.tryEmit("Failed to sync group: ${it.localizedMessage}") }
        }
        return true
    }

    fun addMembersToGroup(groupId: String, contactIds: List<String>): Boolean {
        val result = FriendlyRepository.addMembersToGroup(_state.value, groupId, contactIds)
        if (result.error != null) {
            _events.tryEmit(result.error)
            return false
        }
        if (!isCloudLive()) {
            return applyLocalResult(result)
        }
        val existingGroup = _state.value.groups.firstOrNull { it.id == groupId } ?: return false
        val newContacts = contactIds
            .filterNot { it in existingGroup.memberIds }
            .mapNotNull { _state.value.contactById(it) }
        if (newContacts.isEmpty()) return false
        viewModelScope.launch {
            firebaseSync.addMembersToGroup(groupId, newContacts)
                .onSuccess { _events.tryEmit(result.message ?: "Members added.") }
                .onFailure { _events.tryEmit("Failed to add members: ${it.localizedMessage}") }
        }
        return true
    }

    fun joinGroupByCode(code: String): Boolean {
        val uid = activeCloudUid()
        if (uid == null) {
            return applyLocalResult(
                FriendlyRepository.joinGroupByCode(_state.value, code),
                postSystemAlertForBroadcast = true
            )
        }
        if (code.trim().isEmpty()) {
            _events.tryEmit("Please enter a group invite code.")
            return false
        }
        val myProfile = cachedMyProfile.copy(id = uid, isCurrentUser = true)
        viewModelScope.launch {
            firebaseSync.joinGroupByCode(uid, myProfile, code)
                .onSuccess { groupName -> _events.tryEmit("Joined \"$groupName\"!") }
                .onFailure { _events.tryEmit(it.localizedMessage ?: "Could not join group.") }
        }
        return true
    }

    fun createRequest(
        groupId: String,
        amount: Double,
        currency: String,
        dateNeededMillis: Long,
        dateReturnMillis: Long,
        type: RequestType,
        note: String
    ): Boolean {
        val result = FriendlyRepository.createRequest(
            _state.value,
            groupId,
            amount,
            currency,
            dateNeededMillis,
            dateReturnMillis,
            type,
            note
        )
        if (result.error != null) {
            _events.tryEmit(result.error)
            return false
        }
        val uid = activeCloudUid()
        if (uid == null) {
            return applyLocalResult(result, postSystemAlertForBroadcast = true)
        }
        val request = result.state.requests.first()
        val remoteNotifs = result.dispatchedNotifications
        val remoteCount = remoteNotifs.count { FirebaseSyncManager.isRemoteUid(it.recipientId) }
        viewModelScope.launch {
            firebaseSync.createRequest(uid, request, remoteNotifs)
                .onSuccess {
                    val msg = if (remoteCount == 0) {
                        "Confidential request synced. Share the invite code so friends on other phones receive alerts!"
                    } else {
                        "Request sent anonymously in real time to $remoteCount member${if (remoteCount == 1) "" else "s"}."
                    }
                    _events.tryEmit(msg)
                }
                .onFailure { _events.tryEmit("Failed to post request: ${it.localizedMessage}") }
        }
        return true
    }

    fun deleteRequest(requestId: String) {
        if (_deletingRequestId.value != null) return
        val state = _state.value
        val result = FriendlyRepository.deleteRequest(state, requestId)
        if (result.error != null) {
            _events.tryEmit(result.error)
            return
        }
        val request = state.requests.first { it.id == requestId }
        if (activeCloudUid() == null) {
            if (!isLocalPreviewMode && FirebaseSyncManager.isRemoteUid(request.requestorId)) {
                _events.tryEmit("Reconnect to delete this synced request.")
            } else {
                applyLocalResult(result)
            }
            return
        }
        _deletingRequestId.value = requestId
        viewModelScope.launch {
            try {
                firebaseSync.deleteRequest(request)
                    .onSuccess { _events.tryEmit("Request deleted.") }
                    .onFailure {
                        val code = (it as? FirebaseFunctionsException)?.code
                        val message = when (code) {
                            FirebaseFunctionsException.Code.FAILED_PRECONDITION ->
                                "A transaction has already been recorded. This request cannot be deleted."
                            FirebaseFunctionsException.Code.PERMISSION_DENIED ->
                                "You no longer have permission to delete this request."
                            else -> "Could not delete the request. Check your connection and try again."
                        }
                        _events.tryEmit(message)
                    }
            } finally {
                _deletingRequestId.value = null
            }
        }
    }

    fun createOffer(
        requestId: String,
        amount: Double,
        currency: String,
        dateCanLendMillis: Long,
        datePaybackNeededMillis: Long,
        note: String
    ): Boolean {
        val result = FriendlyRepository.createOffer(
            _state.value,
            requestId,
            amount,
            currency,
            dateCanLendMillis,
            datePaybackNeededMillis,
            note
        )
        if (result.error != null) {
            _events.tryEmit(result.error)
            return false
        }
        val uid = activeCloudUid()
        if (uid == null) {
            return applyLocalResult(result, postSystemAlertForBroadcast = true)
        }
        val offer = result.state.offers.first()
        val notif = result.dispatchedNotifications.first()
        viewModelScope.launch {
            firebaseSync.createOffer(uid, offer, notif)
                .onSuccess { _events.tryEmit(result.message ?: "Response sent!") }
                .onFailure { _events.tryEmit("Failed to send response: ${it.localizedMessage}") }
        }
        return true
    }

    fun recordTransaction(
        offerId: String,
        amount: Double,
        currency: String,
        dateGivenMillis: Long,
        expectedReturnDateMillis: Long,
        note: String
    ): Boolean {
        val result = FriendlyRepository.recordTransaction(
            _state.value,
            offerId,
            amount,
            currency,
            dateGivenMillis,
            expectedReturnDateMillis,
            note
        )
        if (result.error != null) {
            _events.tryEmit(result.error)
            return false
        }
        val tx = result.state.transactions.first()
        val uid = activeCloudUid()
        if (uid == null) {
            if (!isLocalPreviewMode && FirebaseSyncManager.isRemoteUid(tx.lenderId)) {
                _events.tryEmit("Reconnect to record this transaction in your synced group.")
                return false
            }
            return applyLocalResult(result, postSystemAlertForBroadcast = true)
        }
        val notif = result.dispatchedNotifications.first()
        viewModelScope.launch {
            firebaseSync.recordTransaction(uid, tx, notif)
                .onSuccess { _events.tryEmit(result.message ?: "Transaction recorded.") }
                .onFailure { _events.tryEmit("Failed to record transaction: ${it.localizedMessage}") }
        }
        return true
    }

    fun registerPaidBack(
        transactionId: String,
        repaidDateMillis: Long,
        repaidNote: String
    ): Boolean {
        val result = FriendlyRepository.registerPaidBack(
            _state.value,
            transactionId,
            repaidDateMillis,
            repaidNote
        )
        if (result.error != null) {
            _events.tryEmit(result.error)
            return false
        }
        val uid = activeCloudUid()
        if (uid == null) {
            return applyLocalResult(result, postSystemAlertForBroadcast = true)
        }
        val updatedTx = result.state.transactions.first { it.id == transactionId }
        val notif = result.dispatchedNotifications.first()
        viewModelScope.launch {
            firebaseSync.registerPaidBack(uid, updatedTx, notif)
                .onSuccess { _events.tryEmit(result.message ?: "Repayment registered!") }
                .onFailure { _events.tryEmit("Failed to register repayment: ${it.localizedMessage}") }
        }
        return true
    }

    fun closeTransaction(transactionId: String): Boolean {
        val result = FriendlyRepository.closeTransaction(_state.value, transactionId)
        if (result.error != null) {
            _events.tryEmit(result.error)
            return false
        }
        val uid = activeCloudUid()
        if (uid == null) {
            return applyLocalResult(result, postSystemAlertForBroadcast = true)
        }
        val updatedTx = result.state.transactions.first { it.id == transactionId }
        val notif = result.dispatchedNotifications.first()
        viewModelScope.launch {
            firebaseSync.closeTransaction(uid, updatedTx, notif)
                .onSuccess { _events.tryEmit(result.message ?: "Transaction closed!") }
                .onFailure { _events.tryEmit("Failed to close transaction: ${it.localizedMessage}") }
        }
        return true
    }

    fun reopenTransaction(transactionId: String): Boolean {
        val result = FriendlyRepository.reopenTransaction(_state.value, transactionId)
        if (result.error != null) {
            _events.tryEmit(result.error)
            return false
        }
        if (!isCloudLive()) {
            return applyLocalResult(result)
        }
        val updatedTx = result.state.transactions.first { it.id == transactionId }
        viewModelScope.launch {
            firebaseSync.reopenTransaction(updatedTx)
                .onSuccess { _events.tryEmit(result.message ?: "Marked back as Active Loan.") }
                .onFailure { _events.tryEmit("Failed to reopen transaction: ${it.localizedMessage}") }
        }
        return true
    }

    fun markNotificationRead(notificationId: String) {
        val uid = activeCloudUid()
        if (uid == null) {
            persistLocal(FriendlyRepository.markNotificationRead(_state.value, notificationId))
            return
        }
        viewModelScope.launch {
            firebaseSync.markNotificationRead(uid, notificationId)
        }
    }

    fun markAllNotificationsRead() {
        val uid = activeCloudUid()
        if (uid == null) {
            persistLocal(FriendlyRepository.markAllNotificationsReadForCurrentUser(_state.value))
            return
        }
        val unreadIds = _state.value.notificationsForCurrentUser()
            .filter { !it.isRead }
            .map { it.id }
        viewModelScope.launch {
            firebaseSync.markAllNotificationsRead(uid, unreadIds)
        }
    }

    fun switchActiveUser(userId: String) {
        val target = _state.value.contacts.firstOrNull { it.id == userId } ?: return
        val liveUid = lastCloudSnapshot.uid
        if (liveUid != null && userId == liveUid && isLocalPreviewMode) {
            returnToLiveAccount()
            return
        }
        if (liveUid != null && userId != liveUid) {
            isLocalPreviewMode = true
            _syncStatus.value = _syncStatus.value.copy(
                isLocalPreviewMode = true,
                statusText = "Local test preview (cloud paused)"
            )
        }
        persistLocal(_state.value.copy(currentUserId = target.id))
        _events.tryEmit("Viewing app as ${target.displayName}")
    }

    fun returnToLiveAccount() {
        val uid = lastCloudSnapshot.uid ?: return
        isLocalPreviewMode = false
        _syncStatus.value = _syncStatus.value.copy(
            isLocalPreviewMode = false,
            statusText = "Real-time sync active"
        )
        applyCloudSnapshot(lastCloudSnapshot, uid)
        _events.tryEmit("Back on live real-time account.")
    }

    fun updateProfile(name: String, phone: String): Boolean {
        val result = FriendlyRepository.updateCurrentUserProfile(_state.value, name, phone)
        if (result.error != null) {
            _events.tryEmit(result.error)
            return false
        }
        val uid = activeCloudUid()
        if (uid == null) {
            return applyLocalResult(result)
        }
        val cleanName = name.trim()
        val cleanPhone = phone.trim()
        cachedMyProfile = cachedMyProfile.copy(
            id = uid,
            displayName = cleanName,
            phoneNumber = cleanPhone,
            isCurrentUser = true
        )
        val joinedGroupIds = _state.value.groups.filter { uid in it.memberIds }.map { it.id }
        viewModelScope.launch {
            firebaseSync.upsertUserProfile(
                uid = uid,
                displayName = cleanName,
                phoneNumber = cleanPhone,
                email = cachedMyProfile.email,
                joinedGroupIds = joinedGroupIds
            ).onSuccess {
                _events.tryEmit("Profile synced as $cleanName.")
            }.onFailure {
                _events.tryEmit("Failed to sync profile: ${it.localizedMessage}")
            }
        }
        return true
    }

    fun loadSampleCircle() {
        isLocalPreviewMode = true
        _syncStatus.value = _syncStatus.value.copy(
            isLocalPreviewMode = true,
            statusText = "Local sample preview (cloud paused)"
        )
        val sample = FriendlyRepository.createSampleState()
        persistLocal(sample)
        _events.tryEmit("Loaded local sample circle! Tap Back to Live Account anytime.")
    }

    fun clearAllData() {
        isLocalPreviewMode = false
        localContacts = emptyList()
        val uid = lastCloudSnapshot.uid
        if (uid != null && lastCloudSnapshot.isConnected) {
            _syncStatus.value = _syncStatus.value.copy(
                isLocalPreviewMode = false,
                statusText = "Real-time sync active"
            )
            applyCloudSnapshot(lastCloudSnapshot, uid)
            _events.tryEmit("Cleared local cache. Showing live cloud data.")
        } else {
            persistLocal(FriendlyState())
            _events.tryEmit("Cleared local FRIENDLY data.")
        }
    }

    override fun onCleared() {
        firebaseSync.detachAllListeners()
        super.onCleared()
    }

    companion object {
        private const val PREFS_NAME = "friendly_app_storage"
        private const val KEY_STATE_JSON = "friendly_state_v1"
    }
}
