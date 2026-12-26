package com.friendly.app.data

import com.friendly.app.model.FriendlyState
import com.friendly.app.model.MoneyRequest

fun FriendlyState.hasRecordedTransaction(request: MoneyRequest): Boolean =
    request.hasRecordedTransaction ||
        transactions.any { it.groupId == request.groupId && it.requestId == request.id }

/**
 * Deletes a request only while NO transaction has been recorded for it,
 * and only by the user who created it.
 */
fun FriendlyRepository.deleteRequest(
    state: FriendlyState,
    requestId: String
): FriendlyRepository.MutationResult {
    val request = state.requests.firstOrNull { it.id == requestId }
        ?: return FriendlyRepository.MutationResult(state, error = "Request not found.")
    if (request.requestorId != state.currentUserId) {
        return FriendlyRepository.MutationResult(state, error = "Only the requestor can delete this request.")
    }
    if (state.hasRecordedTransaction(request)) {
        return FriendlyRepository.MutationResult(
            state,
            error = "A transaction has been recorded, so this request can no longer be deleted."
        )
    }
    return FriendlyRepository.MutationResult(
        state = state.copy(
            requests = state.requests.filterNot { it.id == requestId },
            offers = state.offers.filterNot { it.groupId == request.groupId && it.requestId == requestId },
            notifications = state.notifications.filterNot { it.groupId == request.groupId && it.requestId == requestId }
        ),
        message = "Request deleted."
    )
}
