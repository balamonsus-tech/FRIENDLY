package com.friendly.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.friendly.app.data.FriendlyRepository
import com.friendly.app.model.CurrencyOption
import com.friendly.app.model.FriendlyGroup
import com.friendly.app.model.FriendlyState
import com.friendly.app.model.MoneyRequest
import com.friendly.app.model.RequestType
import com.friendly.app.model.TransactionStatus
import com.friendly.app.ui.components.AmountCurrencyInput
import com.friendly.app.ui.components.AvatarCircle
import com.friendly.app.ui.components.DatePickerField
import com.friendly.app.ui.components.EmptyStateCard
import com.friendly.app.ui.components.FriendlyCard
import com.friendly.app.ui.components.InfoPair
import com.friendly.app.ui.components.PrivacyBanner
import com.friendly.app.ui.components.RequestTypeBadge
import com.friendly.app.ui.components.TransactionStatusBadge
import com.friendly.app.ui.components.formatRelativeTime
import com.friendly.app.ui.components.formatShortDate

@Composable
fun GroupsHomeScreen(
    state: FriendlyState,
    onOpenGroup: (String) -> Unit,
    onCreateGroupClick: () -> Unit,
    onJoinGroupClick: () -> Unit,
    onLoadSampleCircle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myGroups = remember(state.groups, state.currentUserId) { state.myGroups() }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onCreateGroupClick,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Create Group")
                }
                OutlinedButton(
                    onClick = onJoinGroupClick,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Join Group")
                }
            }
        }

        if (state.directoryGroups.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Joinable sample group available",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Tap Join Group and enter code ${state.directoryGroups.first().inviteCode}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        TextButton(onClick = onJoinGroupClick) {
                            Text("Join")
                        }
                    }
                }
            }
        }

        if (myGroups.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Rounded.Groups,
                    title = "Welcome to FRIENDLY",
                    subtitle = "Create a private circle using your phone contacts, or join an existing group with its invite code. Money requests inside groups keep the requestor's name confidential.",
                    primaryActionLabel = "Create First Group",
                    onPrimaryAction = onCreateGroupClick,
                    secondaryActionLabel = "Load Sample Circle to Explore",
                    onSecondaryAction = onLoadSampleCircle
                )
            }
        } else {
            item {
                Text(
                    text = "YOUR GROUPS (${myGroups.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(myGroups, key = { it.id }) { group ->
                val groupRequests = state.requests.filter { it.groupId == group.id }
                val activeTxCount = state.transactions.count {
                    it.groupId == group.id && it.status != TransactionStatus.CLOSED
                }
                val urgentCount = groupRequests.count { it.type == RequestType.EMERGENCY || it.type == RequestType.URGENT }

                FriendlyCard(onClick = { onOpenGroup(group.id) }) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarCircle(label = group.name, size = 46.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = group.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${group.memberIds.size} member${if (group.memberIds.size == 1) "" else "s"} · Code: ${group.inviteCode}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Open group",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (group.description.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = group.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${groupRequests.size} request${if (groupRequests.size == 1) "" else "s"}" +
                                    if (urgentCount > 0) " · $urgentCount urgent" else "",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (urgentCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "$activeTxCount active loan${if (activeTxCount == 1) "" else "s"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GroupDetailScreen(
    state: FriendlyState,
    group: FriendlyGroup,
    onOpenRequest: (String) -> Unit,
    onCreateRequestClick: () -> Unit,
    onAddMembersClick: () -> Unit,
    onCopiedInviteCode: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val context = LocalContext.current

    val groupRequests = remember(state.requests, group.id) {
        state.requests.filter { it.groupId == group.id }.sortedByDescending { it.createdAtMillis }
    }
    val groupTransactions = remember(state.transactions, group.id) {
        state.transactions.filter { it.groupId == group.id }.sortedByDescending { it.createdAtMillis }
    }
    val members = remember(state.contacts, group.memberIds) {
        group.memberIds.mapNotNull { id -> state.contactById(id) }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header strip with invite code & member count
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        if (group.description.isNotBlank()) {
                            Text(
                                text = group.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                        Text(
                            text = "${members.size} member${if (members.size == 1) "" else "s"} · Invite code: ${group.inviteCode}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Invite Code", group.inviteCode))
                        onCopiedInviteCode()
                    }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy invite code")
                    }
                }
            }
        }

        SecondaryTabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Requests (${groupRequests.size})") }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Loans (${groupTransactions.size})") }
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("Members (${members.size})") }
            )
        }

        when (selectedTab) {
            0 -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    PrivacyBanner(
                        text = "Requests here never reveal the requestor's name to other members. When you respond to help, your name will be shown."
                    )
                }
                if (groupRequests.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Rounded.VolunteerActivism,
                            title = "No requests yet",
                            subtitle = "Need short-term help? Raise an anonymous request with amount, currency, dates, and urgency level.",
                            primaryActionLabel = "New Money Request",
                            onPrimaryAction = onCreateRequestClick
                        )
                    }
                } else {
                    items(groupRequests, key = { it.id }) { req ->
                        RequestSummaryCard(
                            request = req,
                            isMine = req.requestorId == state.currentUserId,
                            offerCount = state.offers.count { it.requestId == req.id },
                            transactionStatuses = state.transactions.filter { it.requestId == req.id }.map { it.status },
                            groupName = null,
                            onClick = { onOpenRequest(req.id) }
                        )
                    }
                }
            }

            1 -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    PrivacyBanner(
                        text = "Recorded transactions store NO requestor name. Requestors mark paid back; lenders confirm and close."
                    )
                }
                if (groupTransactions.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                            title = "No recorded transactions",
                            subtitle = "After a lender responds and gives money off-app, they can record the transaction confidentially on the request."
                        )
                    }
                } else {
                    items(groupTransactions, key = { it.id }) { tx ->
                        val isLender = tx.lenderId == state.currentUserId
                        val isRequestor = state.requests.firstOrNull { it.id == tx.requestId }?.requestorId == state.currentUserId
                        FriendlyCard(onClick = { onOpenRequest(tx.requestId) }) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = FriendlyRepository.formatMoney(tx.amount, tx.currency),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    TransactionStatusBadge(tx.status)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Lender: ${tx.lenderName}" + if (isLender) " (You)" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Recipient: ${if (isRequestor) "You (hidden from record)" else FriendlyRepository.ANONYMOUS_REQUESTOR_LABEL}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    InfoPair("Given", formatShortDate(tx.dateGivenMillis), Modifier.weight(1f))
                                    InfoPair("Expected Return", formatShortDate(tx.expectedReturnDateMillis), Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            2 -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    OutlinedButton(
                        onClick = onAddMembersClick,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Add Contacts to Group")
                    }
                }
                items(members, key = { it.id }) { member ->
                    FriendlyCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarCircle(label = member.displayName, size = 42.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = member.displayName + if (member.id == state.currentUserId) " (Active)" else "",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = member.phoneNumber.ifBlank { "Member" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RequestSummaryCard(
    request: MoneyRequest,
    isMine: Boolean,
    offerCount: Int,
    transactionStatuses: List<TransactionStatus>,
    groupName: String?,
    onClick: () -> Unit
) {
    FriendlyCard(onClick = onClick) {
        Column(modifier = Modifier.padding(15.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (isMine) "Your Request · Hidden" else FriendlyRepository.ANONYMOUS_REQUESTOR_LABEL,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isMine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                RequestTypeBadge(request.type)
            }
            if (groupName != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = groupName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = FriendlyRepository.formatMoney(request.amount, request.currency),
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold)
            )
            if (request.note.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = request.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                InfoPair("Needed by", formatShortDate(request.dateNeededMillis), Modifier.weight(1f))
                InfoPair("Return by", formatShortDate(request.dateReturnMillis), Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$offerCount response${if (offerCount == 1) "" else "s"} · ${formatRelativeTime(request.createdAtMillis)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val primaryTxStatus = transactionStatuses.firstOrNull { it != TransactionStatus.CLOSED }
                    ?: transactionStatuses.firstOrNull()
                if (primaryTxStatus != null) {
                    TransactionStatusBadge(primaryTxStatus)
                } else {
                    Text(
                        text = "View",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
fun CreateGroupDialog(
    state: FriendlyState,
    onImportPhoneContacts: () -> Unit,
    onConfirm: (name: String, description: String, memberIds: List<String>) -> Boolean,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    val selectedIds = remember { mutableStateListOf<String>() }
    val availableContacts = remember(state.contacts, state.currentUserId) {
        state.contacts.filter { it.id != state.currentUserId && !it.isCurrentUser }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Group") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Group Name *") },
                    placeholder = { Text("e.g., Family Circle") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    placeholder = { Text("Purpose of this trusted circle") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Add Contacts (${selectedIds.size})",
                        style = MaterialTheme.typography.labelLarge
                    )
                    TextButton(onClick = onImportPhoneContacts) {
                        Text("+ Phone Contacts")
                    }
                }
                if (availableContacts.isEmpty()) {
                    Text(
                        text = "No saved contacts yet. Import contacts from your phone book to add members now, or add them later.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            availableContacts.forEach { contact ->
                                val checked = contact.id in selectedIds
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (checked) selectedIds.remove(contact.id)
                                            else selectedIds.add(contact.id)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = {
                                            if (it && contact.id !in selectedIds) selectedIds.add(contact.id)
                                            else if (!it) selectedIds.remove(contact.id)
                                        }
                                    )
                                    AvatarCircle(label = contact.displayName, size = 30.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(contact.displayName, style = MaterialTheme.typography.bodyMedium)
                                        if (contact.phoneNumber.isNotBlank()) {
                                            Text(
                                                contact.phoneNumber,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    if (onConfirm(name, description, selectedIds.toList())) {
                        onDismiss()
                    }
                }
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun JoinGroupDialog(
    hintCode: String?,
    onConfirm: (String) -> Boolean,
    onDismiss: () -> Unit
) {
    var code by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Join a Group") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter the invite code shared by a group member.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase() },
                    label = { Text("Invite Code") },
                    placeholder = { Text(hintCode ?: "e.g., TRIP-2026") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (hintCode != null) {
                    TextButton(onClick = { code = hintCode }) {
                        Text("Use sample code: $hintCode")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = code.isNotBlank(),
                onClick = {
                    if (onConfirm(code)) onDismiss()
                }
            ) { Text("Join") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun AddMembersToGroupDialog(
    state: FriendlyState,
    group: FriendlyGroup,
    onImportPhoneContacts: () -> Unit,
    onConfirm: (List<String>) -> Boolean,
    onDismiss: () -> Unit
) {
    val candidates = remember(state.contacts, group.memberIds) {
        state.contacts.filter { it.id !in group.memberIds }
    }
    val selectedIds = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to ${group.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = onImportPhoneContacts) {
                    Text("+ Import More From Phone Contacts")
                }
                if (candidates.isEmpty()) {
                    Text(
                        text = "All your saved contacts are already in this group. Import more from your phone contacts first.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                        items(candidates, key = { it.id }) { contact ->
                            val checked = contact.id in selectedIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (checked) selectedIds.remove(contact.id)
                                        else selectedIds.add(contact.id)
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = {
                                        if (it && contact.id !in selectedIds) selectedIds.add(contact.id)
                                        else if (!it) selectedIds.remove(contact.id)
                                    }
                                )
                                AvatarCircle(label = contact.displayName, size = 34.dp)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(contact.displayName, style = MaterialTheme.typography.bodyMedium)
                                    if (contact.phoneNumber.isNotBlank()) {
                                        Text(
                                            contact.phoneNumber,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = selectedIds.isNotEmpty(),
                onClick = { if (onConfirm(selectedIds.toList())) onDismiss() }
            ) { Text("Add (${selectedIds.size})") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun CreateRequestDialog(
    groupName: String,
    onConfirm: (
        amount: Double,
        currency: String,
        dateNeededMillis: Long,
        dateReturnMillis: Long,
        type: RequestType,
        note: String
    ) -> Boolean,
    onDismiss: () -> Unit
) {
    val today = remember { FriendlyRepository.startOfTodayMillis() }
    var amountText by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(CurrencyOption.USD.code) }
    var dateNeeded by remember { mutableStateOf(today + 2 * 86_400_000L) }
    var dateReturn by remember { mutableStateOf(today + 30 * 86_400_000L) }
    var type by remember { mutableStateOf(RequestType.ORDINARY) }
    var note by remember { mutableStateOf("") }

    val parsedAmount = amountText.toDoubleOrNull() ?: 0.0
    val isValid = parsedAmount > 0.0 && dateReturn >= dateNeeded

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Raise Anonymous Request") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PrivacyBanner(
                    text = "Notifications go to all other members of \"$groupName\" WITHOUT your name."
                )
                AmountCurrencyInput(
                    amountText = amountText,
                    onAmountChange = { amountText = it },
                    currencyCode = currency,
                    onCurrencyChange = { currency = it },
                    label = "Amount needed *"
                )
                DatePickerField(
                    label = "Date amount needed *",
                    dateMillis = dateNeeded,
                    onDateSelected = {
                        dateNeeded = it
                        if (dateReturn < it) dateReturn = it
                    }
                )
                DatePickerField(
                    label = "Date amount will be returned *",
                    dateMillis = dateReturn,
                    onDateSelected = { dateReturn = it }
                )
                if (dateReturn < dateNeeded) {
                    Text(
                        text = "Return date must be on or after the date needed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Text(
                    text = "Request Type *",
                    style = MaterialTheme.typography.labelLarge
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RequestType.entries.forEach { option ->
                        FilterChip(
                            selected = type == option,
                            onClick = { type = option },
                            label = {
                                Text(
                                    text = option.label.lowercase().replaceFirstChar { it.uppercase() },
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (avoid adding your name)") },
                    placeholder = { Text("Optional context for the group") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = isValid,
                onClick = {
                    if (onConfirm(parsedAmount, currency, dateNeeded, dateReturn, type, note)) {
                        onDismiss()
                    }
                }
            ) { Text("Send Request") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
