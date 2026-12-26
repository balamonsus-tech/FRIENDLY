package com.friendly.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.friendly.app.data.FriendlyRepository
import com.friendly.app.model.FriendlyState
import com.friendly.app.model.TransactionStatus
import com.friendly.app.ui.components.EmptyStateCard
import com.friendly.app.ui.components.FriendlyCard
import com.friendly.app.ui.components.InfoPair
import com.friendly.app.ui.components.LenderContactButtons
import com.friendly.app.ui.components.TransactionStatusBadge
import com.friendly.app.ui.components.formatShortDate
import com.friendly.app.ui.components.lenderPhone

private enum class ActivityFilter(val label: String) {
    ALL("All"),
    OPEN_REQUESTS("Open Requests"),
    MY_REQUESTS("My Requests"),
    ACTIVE_LOANS("Active Loans"),
    PENDING_CLOSE("Pending Close"),
    CLOSED("Closed")
}

@Composable
fun ActivityScreen(
    state: FriendlyState,
    onOpenRequest: (String) -> Unit,
    onExternalLaunchError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var filter by remember { mutableStateOf(ActivityFilter.ALL) }
    val myGroupIds = remember(state.groups, state.currentUserId) {
        state.myGroups().map { it.id }.toSet()
    }
    val groupNameMap = remember(state.groups) {
        state.groups.associate { it.id to it.name }
    }

    val visibleRequests = remember(state.requests, state.currentUserId, myGroupIds, filter) {
        state.requests.filter { req ->
            if (req.groupId !in myGroupIds) return@filter false
            when (filter) {
                ActivityFilter.ALL -> true
                ActivityFilter.OPEN_REQUESTS -> req.requestorId != state.currentUserId
                ActivityFilter.MY_REQUESTS -> req.requestorId == state.currentUserId
                else -> false
            }
        }.sortedByDescending { it.createdAtMillis }
    }

    val visibleTxs = remember(state.transactions, myGroupIds, filter) {
        state.transactions.filter { tx ->
            if (tx.groupId !in myGroupIds) return@filter false
            when (filter) {
                ActivityFilter.ALL -> true
                ActivityFilter.ACTIVE_LOANS -> tx.status == TransactionStatus.ACTIVE_LOAN
                ActivityFilter.PENDING_CLOSE -> tx.status == TransactionStatus.REPAID_PENDING_CLOSURE
                ActivityFilter.CLOSED -> tx.status == TransactionStatus.CLOSED
                else -> false
            }
        }.sortedByDescending { it.createdAtMillis }
    }

    Column(modifier = modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(ActivityFilter.entries) { item ->
                FilterChip(
                    selected = filter == item,
                    onClick = { filter = item },
                    label = { Text(item.label) }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (visibleRequests.isEmpty() && visibleTxs.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                        title = "Nothing matching \"${filter.label}\"",
                        subtitle = "Raise a request inside a group, respond to help someone, or record a transaction to track it confidentially here."
                    )
                }
            } else {
                if (visibleTxs.isNotEmpty()) {
                    item {
                        Text(
                            text = "TRANSACTIONS (${visibleTxs.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(visibleTxs, key = { it.id }) { tx ->
                        val isLender = tx.lenderId == state.currentUserId
                        val isRequestor = state.requests.any {
                            it.id == tx.requestId && it.groupId == tx.groupId && it.requestorId == state.currentUserId
                        }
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
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "${groupNameMap[tx.groupId] ?: "Group"} · Lender: ${tx.lenderName}" +
                                        if (isLender) " (You)" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Recipient: ${if (isRequestor) "You (hidden from record)" else FriendlyRepository.ANONYMOUS_REQUESTOR_LABEL}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    InfoPair("Given", formatShortDate(tx.dateGivenMillis), Modifier.weight(1f))
                                    InfoPair("Return Due", formatShortDate(tx.expectedReturnDateMillis), Modifier.weight(1f))
                                }
                                if (isRequestor) {
                                    val offerPhone = state.offers.firstOrNull {
                                        it.id == tx.offerId && it.requestId == tx.requestId &&
                                            it.groupId == tx.groupId && it.lenderId == tx.lenderId
                                    }?.lenderPhone.orEmpty()
                                    Spacer(Modifier.height(8.dp))
                                    LenderContactButtons(
                                        state.lenderPhone(tx.groupId, tx.lenderId, offerPhone),
                                        tx.lenderName,
                                        onExternalLaunchError
                                    )
                                }
                            }
                        }
                    }
                }

                if (visibleRequests.isNotEmpty()) {
                    item {
                        Text(
                            text = "REQUESTS (${visibleRequests.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = if (visibleTxs.isNotEmpty()) 6.dp else 0.dp)
                        )
                    }
                    items(visibleRequests, key = { it.id }) { req ->
                        RequestSummaryCard(
                            request = req,
                            isMine = req.requestorId == state.currentUserId,
                            offerCount = state.offers.count { it.requestId == req.id },
                            transactionStatuses = state.transactions.filter { it.requestId == req.id }.map { it.status },
                            groupName = groupNameMap[req.groupId],
                            onClick = { onOpenRequest(req.id) }
                        )
                    }
                }
            }
        }
    }
}
