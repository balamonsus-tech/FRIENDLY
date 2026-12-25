package com.friendly.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.friendly.app.data.FriendlyRepository
import com.friendly.app.model.FriendlyState
import com.friendly.app.model.LendOffer
import com.friendly.app.model.LoanTransaction
import com.friendly.app.model.MoneyRequest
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
fun RequestDetailScreen(
    state: FriendlyState,
    request: MoneyRequest,
    onCreateOffer: (
        amount: Double,
        currency: String,
        dateCanLendMillis: Long,
        datePaybackNeededMillis: Long,
        note: String
    ) -> Boolean,
    onRecordTransaction: (
        offerId: String,
        amount: Double,
        currency: String,
        dateGivenMillis: Long,
        expectedReturnDateMillis: Long,
        note: String
    ) -> Boolean,
    onRegisterPaidBack: (
        transactionId: String,
        repaidDateMillis: Long,
        repaidNote: String
    ) -> Boolean,
    onCloseTransaction: (String) -> Boolean,
    onReopenTransaction: (String) -> Boolean,
    onExternalLaunchError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val group = state.groups.firstOrNull { it.id == request.groupId }
    val isRequestor = request.requestorId == state.currentUserId
    val offers = remember(state.offers, request.id) {
        state.offers.filter { it.requestId == request.id }.sortedByDescending { it.createdAtMillis }
    }
    val transactionsByOffer = remember(state.transactions, request.id) {
        state.transactions.filter { it.requestId == request.id }.associateBy { it.offerId }
    }

    var showRespondDialog by remember { mutableStateOf(false) }
    var offerToRecord by remember { mutableStateOf<LendOffer?>(null) }
    var txToRepay by remember { mutableStateOf<LoanTransaction?>(null) }
    var txToClose by remember { mutableStateOf<LoanTransaction?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Request summary card — NEVER displays requestor's name
        item {
            FriendlyCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AvatarCircle(label = "?", size = 38.dp, isAnonymous = true)
                            Column {
                                Text(
                                    text = if (isRequestor) "Your Request (Confidential)" else FriendlyRepository.ANONYMOUS_REQUESTOR_LABEL,
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "${group?.name ?: "Group"} · ${formatRelativeTime(request.createdAtMillis)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        RequestTypeBadge(request.type)
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = FriendlyRepository.formatMoney(request.amount, request.currency),
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    if (request.note.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = request.note,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        InfoPair("Date Needed", formatShortDate(request.dateNeededMillis), Modifier.weight(1f))
                        InfoPair("Return Date", formatShortDate(request.dateReturnMillis), Modifier.weight(1f))
                    }

                    if (!isRequestor) {
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = { showRespondDialog = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VolunteerActivism,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Respond / Offer to Lend")
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Your name (${state.currentUser.displayName}) will be shown on your response.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            PrivacyBanner(
                text = if (isRequestor) {
                    "Your identity stays hidden on the request and any recorded transaction. Responding members share their name so you can contact them outside the app."
                } else {
                    "The requestor remains anonymous. If you lend money, record the transaction below without storing the requestor's name."
                }
            )
        }

        item {
            Text(
                text = "RESPONSES & TRANSACTIONS (${offers.size})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (offers.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Rounded.VolunteerActivism,
                    title = "No responses yet",
                    subtitle = if (isRequestor) {
                        "Other members of ${group?.name ?: "this group"} were notified anonymously. When someone offers to help, their name and terms will appear here."
                    } else {
                        "Be the first to offer help. You can lend the full amount or a partial amount with your preferred dates."
                    }
                )
            }
        } else {
            items(offers, key = { it.id }) { offer ->
                val isMyOffer = offer.lenderId == state.currentUserId
                val linkedTx = transactionsByOffer[offer.id]

                OfferAndTransactionCard(
                    offer = offer,
                    linkedTx = linkedTx,
                    isRequestor = isRequestor,
                    isMyOffer = isMyOffer,
                    groupName = group?.name ?: "FRIENDLY group",
                    onCall = { launchDial(context, offer.lenderPhone, onExternalLaunchError) },
                    onSms = {
                        launchSms(
                            context = context,
                            phone = offer.lenderPhone,
                            message = "Hi ${offer.lenderName}, thank you for responding to my FRIENDLY request (${FriendlyRepository.formatMoney(offer.amount, offer.currency)} in ${group?.name ?: "our group"}). Can we coordinate the transfer?",
                            onError = onExternalLaunchError
                        )
                    },
                    onEmail = {
                        launchEmail(
                            context = context,
                            email = offer.lenderEmail,
                            subject = "FRIENDLY: Following up on your offer",
                            body = "Hi ${offer.lenderName},\n\nThanks for offering ${FriendlyRepository.formatMoney(offer.amount, offer.currency)}. Let's coordinate the transfer details.\n\nBest regards",
                            onError = onExternalLaunchError
                        )
                    },
                    onShare = {
                        launchShare(
                            context = context,
                            text = "Hi ${offer.lenderName}, thank you for offering ${FriendlyRepository.formatMoney(offer.amount, offer.currency)} on FRIENDLY. Let's discuss the transfer details."
                        )
                    },
                    onRecordTransactionClick = { offerToRecord = offer },
                    onMarkPaidBackClick = { linkedTx?.let { txToRepay = it } },
                    onConfirmCloseClick = { linkedTx?.let { txToClose = it } },
                    onReopenClick = { linkedTx?.let { onReopenTransaction(it.id) } }
                )
            }
        }
    }

    if (showRespondDialog) {
        RespondOfferDialog(
            defaultAmount = request.amount,
            defaultCurrency = request.currency,
            defaultLendDate = request.dateNeededMillis,
            defaultPaybackDate = request.dateReturnMillis,
            responderName = state.currentUser.displayName,
            onConfirm = onCreateOffer,
            onDismiss = { showRespondDialog = false }
        )
    }

    offerToRecord?.let { offer ->
        RecordTransactionDialog(
            offer = offer,
            onConfirm = { amount, currency, dateGiven, expectedReturn, note ->
                onRecordTransaction(offer.id, amount, currency, dateGiven, expectedReturn, note)
            },
            onDismiss = { offerToRecord = null }
        )
    }

    txToRepay?.let { tx ->
        RegisterPaidBackDialog(
            tx = tx,
            onConfirm = { repaidDate, note ->
                onRegisterPaidBack(tx.id, repaidDate, note)
            },
            onDismiss = { txToRepay = null }
        )
    }

    txToClose?.let { tx ->
        AlertDialog(
            onDismissRequest = { txToClose = null },
            title = { Text("Confirm & Close Transaction") },
            text = {
                Text(
                    "Confirm that you received ${FriendlyRepository.formatMoney(tx.amount, tx.currency)} back from ${FriendlyRepository.ANONYMOUS_REQUESTOR_LABEL}. This will close the record permanently."
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (onCloseTransaction(tx.id)) txToClose = null
                }) { Text("Confirm & Close") }
            },
            dismissButton = {
                TextButton(onClick = { txToClose = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun OfferAndTransactionCard(
    offer: LendOffer,
    linkedTx: LoanTransaction?,
    isRequestor: Boolean,
    isMyOffer: Boolean,
    groupName: String,
    onCall: () -> Unit,
    onSms: () -> Unit,
    onEmail: () -> Unit,
    onShare: () -> Unit,
    onRecordTransactionClick: () -> Unit,
    onMarkPaidBackClick: () -> Unit,
    onConfirmCloseClick: () -> Unit,
    onReopenClick: () -> Unit
) {
    FriendlyCard {
        Column(modifier = Modifier.padding(15.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AvatarCircle(label = offer.lenderName, size = 42.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = offer.lenderName + if (isMyOffer) " (You)" else "",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Responded ${formatRelativeTime(offer.createdAtMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (linkedTx != null) {
                    TransactionStatusBadge(linkedTx.status)
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = "Can lend ${FriendlyRepository.formatMoney(offer.amount, offer.currency)}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            if (offer.note.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = offer.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                InfoPair("Can lend on", formatShortDate(offer.dateCanLendMillis), Modifier.weight(1f))
                InfoPair("Payback needed", formatShortDate(offer.datePaybackNeededMillis), Modifier.weight(1f))
            }

            // Requirement 7: Requestor can contact the responding user through other medium
            if (isRequestor) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Contact ${offer.lenderName} outside FRIENDLY to transact:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onCall,
                        enabled = offer.lenderPhone.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Call", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onSms,
                        enabled = offer.lenderPhone.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Sms, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Text", style = MaterialTheme.typography.labelMedium)
                    }
                    if (offer.lenderEmail.isNotBlank()) {
                        OutlinedButton(
                            onClick = onEmail,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Email", style = MaterialTheme.typography.labelMedium)
                        }
                    } else {
                        OutlinedButton(
                            onClick = onShare,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Other", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // Requirement 8: Lender can record transaction (without requestor name)
            if (isMyOffer && linkedTx == null) {
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onRecordTransactionClick,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Record Transaction (No Requestor Name)")
                }
            }

            // Linked Transaction Record & Requirement 9 lifecycle
            if (linkedTx != null) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Recorded Transaction · ${groupName}",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            text = "Amount given: ${FriendlyRepository.formatMoney(linkedTx.amount, linkedTx.currency)}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Recipient: ${FriendlyRepository.ANONYMOUS_REQUESTOR_LABEL} (name omitted)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            InfoPair("Given", formatShortDate(linkedTx.dateGivenMillis), Modifier.weight(1f))
                            InfoPair("Return Due", formatShortDate(linkedTx.expectedReturnDateMillis), Modifier.weight(1f))
                        }
                        if (linkedTx.note.isNotBlank()) {
                            Text(
                                text = "Note: ${linkedTx.note}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (linkedTx.repaidDateMillis != null) {
                            Text(
                                text = "Marked paid back on ${formatShortDate(linkedTx.repaidDateMillis)}" +
                                    if (linkedTx.repaidNote.isNotBlank()) " · ${linkedTx.repaidNote}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (linkedTx.closedAtMillis != null) {
                            Text(
                                text = "Closed by ${linkedTx.lenderName} on ${formatShortDate(linkedTx.closedAtMillis)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        // Action buttons for Requirement 9
                        if (isRequestor && linkedTx.status == TransactionStatus.ACTIVE_LOAN) {
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = onMarkPaidBackClick,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Register Paid Back")
                            }
                        }

                        if (isMyOffer && linkedTx.status == TransactionStatus.REPAID_PENDING_CLOSURE) {
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onConfirmCloseClick,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Confirm & Close")
                                }
                                OutlinedButton(
                                    onClick = onReopenClick,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Reopen")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RespondOfferDialog(
    defaultAmount: Double,
    defaultCurrency: String,
    defaultLendDate: Long,
    defaultPaybackDate: Long,
    responderName: String,
    onConfirm: (
        amount: Double,
        currency: String,
        dateCanLendMillis: Long,
        datePaybackNeededMillis: Long,
        note: String
    ) -> Boolean,
    onDismiss: () -> Unit
) {
    var amountText by remember {
        mutableStateOf(if (defaultAmount % 1.0 == 0.0) defaultAmount.toInt().toString() else defaultAmount.toString())
    }
    var currency by remember { mutableStateOf(defaultCurrency) }
    var lendDate by remember { mutableStateOf(defaultLendDate) }
    var paybackDate by remember { mutableStateOf(defaultPaybackDate) }
    var note by remember { mutableStateOf("") }

    val parsed = amountText.toDoubleOrNull() ?: 0.0
    val isValid = parsed > 0.0 && paybackDate >= lendDate

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Respond to Request") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                ) {
                    Text(
                        text = "Your name ($responderName) will be displayed to the requestor so they can contact you directly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                AmountCurrencyInput(
                    amountText = amountText,
                    onAmountChange = { amountText = it },
                    currencyCode = currency,
                    onCurrencyChange = { currency = it },
                    label = "Amount you can lend *"
                )
                DatePickerField(
                    label = "Date you can lend *",
                    dateMillis = lendDate,
                    onDateSelected = {
                        lendDate = it
                        if (paybackDate < it) paybackDate = it
                    }
                )
                DatePickerField(
                    label = "Payback needed by *",
                    dateMillis = paybackDate,
                    onDateSelected = { paybackDate = it }
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Message / transfer preference") },
                    placeholder = { Text("e.g., Text me for Zelle or cash") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = isValid,
                onClick = {
                    if (onConfirm(parsed, currency, lendDate, paybackDate, note)) onDismiss()
                }
            ) { Text("Send Response") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun RecordTransactionDialog(
    offer: LendOffer,
    onConfirm: (
        amount: Double,
        currency: String,
        dateGivenMillis: Long,
        expectedReturnDateMillis: Long,
        note: String
    ) -> Boolean,
    onDismiss: () -> Unit
) {
    val today = remember { FriendlyRepository.startOfTodayMillis() }
    var amountText by remember {
        mutableStateOf(if (offer.amount % 1.0 == 0.0) offer.amount.toInt().toString() else offer.amount.toString())
    }
    var currency by remember { mutableStateOf(offer.currency) }
    var dateGiven by remember { mutableStateOf(today) }
    var returnDate by remember { mutableStateOf(offer.datePaybackNeededMillis.coerceAtLeast(today)) }
    var note by remember { mutableStateOf("") }

    val parsed = amountText.toDoubleOrNull() ?: 0.0
    val isValid = parsed > 0.0 && returnDate >= dateGiven

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record Transaction") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PrivacyBanner(
                    text = "Confidential ledger: The requestor's name is NOT stored or displayed on this transaction."
                )
                AmountCurrencyInput(
                    amountText = amountText,
                    onAmountChange = { amountText = it },
                    currencyCode = currency,
                    onCurrencyChange = { currency = it },
                    label = "Amount given *"
                )
                DatePickerField(
                    label = "Date given *",
                    dateMillis = dateGiven,
                    onDateSelected = {
                        dateGiven = it
                        if (returnDate < it) returnDate = it
                    }
                )
                DatePickerField(
                    label = "Expected return date *",
                    dateMillis = returnDate,
                    onDateSelected = { returnDate = it }
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Reference note (no names)") },
                    placeholder = { Text("e.g., Bank transfer ref #4412") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = isValid,
                onClick = {
                    if (onConfirm(parsed, currency, dateGiven, returnDate, note)) onDismiss()
                }
            ) { Text("Record") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun RegisterPaidBackDialog(
    tx: LoanTransaction,
    onConfirm: (repaidDateMillis: Long, note: String) -> Boolean,
    onDismiss: () -> Unit
) {
    val today = remember { FriendlyRepository.startOfTodayMillis() }
    var repaidDate by remember { mutableStateOf(today) }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Register Paid Back") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Notify ${tx.lenderName} (without revealing your name) that ${FriendlyRepository.formatMoney(tx.amount, tx.currency)} has been paid back so they can confirm and close it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                DatePickerField(
                    label = "Date paid back *",
                    dateMillis = repaidDate,
                    onDateSelected = { repaidDate = it }
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Payment reference (no names)") },
                    placeholder = { Text("e.g., Sent via Zelle / cash") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                if (onConfirm(repaidDate, note)) onDismiss()
            }) { Text("Mark Paid Back") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun launchDial(context: Context, phone: String, onError: (String) -> Unit) {
    runCatching {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(phone)}"))
        context.startActivity(intent)
    }.onFailure { onError("No dialer app available on this device.") }
}

private fun launchSms(context: Context, phone: String, message: String, onError: (String) -> Unit) {
    runCatching {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phone)}")).apply {
            putExtra("sms_body", message)
        }
        context.startActivity(intent)
    }.onFailure { onError("No messaging app available on this device.") }
}

private fun launchEmail(context: Context, email: String, subject: String, body: String, onError: (String) -> Unit) {
    runCatching {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(email)}")).apply {
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
        }
        context.startActivity(intent)
    }.onFailure { onError("No email app available on this device.") }
}

private fun launchShare(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Contact via"))
}
