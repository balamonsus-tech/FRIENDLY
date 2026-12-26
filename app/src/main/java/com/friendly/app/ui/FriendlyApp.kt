package com.friendly.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.friendly.app.ui.components.AvatarCircle
import com.friendly.app.ui.screens.ActivityScreen
import com.friendly.app.ui.screens.AddMembersToGroupDialog
import com.friendly.app.ui.screens.ContactsScreen
import com.friendly.app.ui.screens.CreateGroupDialog
import com.friendly.app.ui.screens.CreateRequestDialog
import com.friendly.app.ui.screens.GroupDetailScreen
import com.friendly.app.ui.screens.GroupsHomeScreen
import com.friendly.app.ui.screens.JoinGroupDialog
import com.friendly.app.ui.screens.NotificationsScreen
import com.friendly.app.ui.screens.PhoneContactPickerDialog
import com.friendly.app.ui.screens.ProfileAndPerspectiveDialog
import com.friendly.app.ui.screens.RequestDetailScreen
import com.friendly.app.viewmodel.FriendlyViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private enum class BottomTab(val label: String, val icon: ImageVector) {
    GROUPS("Groups", Icons.Rounded.Groups),
    ACTIVITY("Activity", Icons.AutoMirrored.Rounded.ReceiptLong),
    CONTACTS("Contacts", Icons.Rounded.Contacts),
    ALERTS("Alerts", Icons.Rounded.Notifications)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendlyApp(vm: FriendlyViewModel = viewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val syncStatus by vm.syncStatus.collectAsStateWithLifecycle()
    val deviceContacts by vm.deviceContacts.collectAsStateWithLifecycle()
    val loadingDeviceContacts by vm.loadingDeviceContacts.collectAsStateWithLifecycle()
    val deletingRequestId by vm.deletingRequestId.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(BottomTab.GROUPS) }
    var activeGroupId by remember { mutableStateOf<String?>(null) }
    var activeRequestId by remember { mutableStateOf<String?>(null) }

    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var showJoinGroupDialog by remember { mutableStateOf(false) }
    var showCreateRequestDialog by remember { mutableStateOf(false) }
    var showAddMembersDialog by remember { mutableStateOf(false) }
    var showPhonePickerDialog by remember { mutableStateOf(false) }
    var phonePickerTargetGroupId by remember { mutableStateOf<String?>(null) }
    var showProfileDialog by remember { mutableStateOf(false) }

    var hasContactsPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CONTACTS
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        vm.events.collectLatest { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Request POST_NOTIFICATIONS once on Android 13+ so group alerts appear in system tray
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasContactsPermission = granted
        if (granted) {
            vm.loadPhoneContacts()
        }
    }

    val systemContactPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data
            if (uri != null) {
                vm.addPickedContactUri(uri, autoAddToGroupId = phonePickerTargetGroupId)
            }
        }
        phonePickerTargetGroupId = null
        showPhonePickerDialog = false
    }

    fun launchSystemPhonePicker() {
        val intent = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
        runCatching {
            systemContactPickerLauncher.launch(intent)
        }.onFailure {
            scope.launch { snackbarHostState.showSnackbar("No Contacts app available on this device.") }
        }
    }

    fun openPhonePicker(autoAddGroupId: String? = null) {
        phonePickerTargetGroupId = autoAddGroupId
        hasContactsPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (hasContactsPermission) {
            vm.loadPhoneContacts()
        }
        showPhonePickerDialog = true
    }

    val activeGroup = state.groups.firstOrNull { it.id == activeGroupId }
    val activeRequest = state.requests.firstOrNull { it.id == activeRequestId }
    LaunchedEffect(activeRequestId, activeRequest == null) {
        if (activeRequest == null) activeRequestId = null
    }
    val isInDetail = activeRequest != null || activeGroup != null
    val unreadCount = state.unreadNotificationCount()

    BackHandler(enabled = isInDetail) {
        if (activeRequestId != null) {
            activeRequestId = null
        } else {
            activeGroupId = null
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                navigationIcon = {
                    if (isInDetail) {
                        IconButton(onClick = {
                            if (activeRequestId != null) activeRequestId = null
                            else activeGroupId = null
                        }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    }
                },
                title = {
                    when {
                        activeRequest != null -> Text(
                            text = "Request Details",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        activeGroup != null -> Text(
                            text = activeGroup.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        else -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "FRIENDLY",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = currentTab.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                },
                actions = {
                    // Perspective chip showing current active member
                    Row(
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { showProfileDialog = true }
                            .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AvatarCircle(label = state.currentUser.displayName, size = 26.dp)
                        Text(
                            text = state.currentUser.displayName.substringBefore(" "),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            if (activeGroup != null && activeRequest == null) {
                ExtendedFloatingActionButton(
                    onClick = { showCreateRequestDialog = true },
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    text = { Text("New Request") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            }
        },
        bottomBar = {
            if (!isInDetail) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    BottomTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = {
                                if (tab == BottomTab.ALERTS && unreadCount > 0) {
                                    BadgedBox(
                                        badge = { Badge { Text(unreadCount.toString()) } }
                                    ) {
                                        Icon(tab.icon, contentDescription = tab.label)
                                    }
                                } else {
                                    Icon(tab.icon, contentDescription = tab.label)
                                }
                            },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        val contentMod = Modifier.padding(innerPadding)

        when {
            activeRequest != null -> {
                RequestDetailScreen(
                    state = state,
                    request = activeRequest,
                    onCreateOffer = { amount, currency, lendDate, paybackDate, note ->
                        vm.createOffer(activeRequest.id, amount, currency, lendDate, paybackDate, note)
                    },
                    onRecordTransaction = { offerId, amount, currency, dateGiven, expectedReturn, note ->
                        vm.recordTransaction(offerId, amount, currency, dateGiven, expectedReturn, note)
                    },
                    onRegisterPaidBack = { txId, repaidDate, note ->
                        vm.registerPaidBack(txId, repaidDate, note)
                    },
                    onCloseTransaction = { txId -> vm.closeTransaction(txId) },
                    onReopenTransaction = { txId -> vm.reopenTransaction(txId) },
                    onDeleteRequest = { vm.deleteRequest(activeRequest.id) },
                    isDeletingRequest = deletingRequestId == activeRequest.id,
                    onExternalLaunchError = { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    },
                    modifier = contentMod
                )
            }

            activeGroup != null -> {
                GroupDetailScreen(
                    state = state,
                    group = activeGroup,
                    onOpenRequest = { activeRequestId = it },
                    onCreateRequestClick = { showCreateRequestDialog = true },
                    onAddMembersClick = { showAddMembersDialog = true },
                    onCopiedInviteCode = {
                        scope.launch { snackbarHostState.showSnackbar("Copied invite code ${activeGroup.inviteCode}") }
                    },
                    modifier = contentMod
                )
            }

            else -> when (currentTab) {
                BottomTab.GROUPS -> GroupsHomeScreen(
                    state = state,
                    onOpenGroup = { activeGroupId = it },
                    onCreateGroupClick = { showCreateGroupDialog = true },
                    onJoinGroupClick = { showJoinGroupDialog = true },
                    onLoadSampleCircle = { vm.loadSampleCircle() },
                    modifier = contentMod
                )

                BottomTab.ACTIVITY -> ActivityScreen(
                    state = state,
                    onOpenRequest = { reqId ->
                        activeGroupId = state.requests.firstOrNull { it.id == reqId }?.groupId
                        activeRequestId = reqId
                    },
                    onExternalLaunchError = { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    },
                    modifier = contentMod
                )

                BottomTab.CONTACTS -> ContactsScreen(
                    state = state,
                    onAddFromPhoneContacts = { openPhonePicker(null) },
                    onPickSingleContact = {
                        phonePickerTargetGroupId = null
                        launchSystemPhonePicker()
                    },
                    onRemoveContact = { vm.removeContact(it) },
                    onLoadSampleCircle = { vm.loadSampleCircle() },
                    modifier = contentMod
                )

                BottomTab.ALERTS -> NotificationsScreen(
                    state = state,
                    onNotificationClick = { notif ->
                        vm.markNotificationRead(notif.id)
                        activeGroupId = notif.groupId
                        activeRequestId = notif.requestId
                    },
                    onMarkAllRead = { vm.markAllNotificationsRead() },
                    modifier = contentMod
                )
            }
        }
    }

    if (showCreateGroupDialog) {
        CreateGroupDialog(
            state = state,
            onImportPhoneContacts = { openPhonePicker(null) },
            onConfirm = { name, desc, memberIds -> vm.createGroup(name, desc, memberIds) },
            onDismiss = { showCreateGroupDialog = false }
        )
    }

    if (showJoinGroupDialog) {
        JoinGroupDialog(
            hintCode = state.directoryGroups.firstOrNull()?.inviteCode,
            onConfirm = { code -> vm.joinGroupByCode(code) },
            onDismiss = { showJoinGroupDialog = false }
        )
    }

    if (showCreateRequestDialog && activeGroup != null) {
        CreateRequestDialog(
            groupName = activeGroup.name,
            onConfirm = { amount, currency, dateNeeded, dateReturn, type, note ->
                vm.createRequest(activeGroup.id, amount, currency, dateNeeded, dateReturn, type, note)
            },
            onDismiss = { showCreateRequestDialog = false }
        )
    }

    if (showAddMembersDialog && activeGroup != null) {
        AddMembersToGroupDialog(
            state = state,
            group = activeGroup,
            onImportPhoneContacts = { openPhonePicker(activeGroup.id) },
            onConfirm = { ids -> vm.addMembersToGroup(activeGroup.id, ids) },
            onDismiss = { showAddMembersDialog = false }
        )
    }

    if (showPhonePickerDialog) {
        PhoneContactPickerDialog(
            deviceContacts = deviceContacts,
            isLoading = loadingDeviceContacts,
            hasPermission = hasContactsPermission,
            onRequestPermission = {
                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
            },
            onUseSystemPicker = {
                launchSystemPhonePicker()
            },
            onConfirmSelection = { selected ->
                vm.addSelectedDeviceContacts(selected, autoAddToGroupId = phonePickerTargetGroupId)
                phonePickerTargetGroupId = null
                showPhonePickerDialog = false
            },
            onDismiss = {
                phonePickerTargetGroupId = null
                showPhonePickerDialog = false
            }
        )
    }

    if (showProfileDialog) {
        ProfileAndPerspectiveDialog(
            state = state,
            syncStatus = syncStatus,
            onReturnToLiveAccount = {
                vm.returnToLiveAccount()
                activeRequestId = null
                activeGroupId = null
            },
            onUpdateProfile = { name, phone -> vm.updateProfile(name, phone) },
            onSwitchActiveUser = { userId ->
                vm.switchActiveUser(userId)
                activeRequestId = null
                activeGroupId = null
            },
            onLoadSampleCircle = {
                vm.loadSampleCircle()
                activeRequestId = null
                activeGroupId = null
            },
            onClearAllData = {
                vm.clearAllData()
                activeRequestId = null
                activeGroupId = null
            },
            onDismiss = { showProfileDialog = false }
        )
    }
}
