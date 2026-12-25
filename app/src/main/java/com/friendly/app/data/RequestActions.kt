package com.friendly.app.data

import com.friendly.app.model.FriendlyState
import com.google.firebase.firestore.FirebaseFirestore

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
    if (state.transactions.any { it.requestId == requestId }) {
        return FriendlyRepository.MutationResult(
            state,
            error = "A transaction has been recorded, so this request can no longer be deleted."
        )
    }
    return FriendlyRepository.MutationResult(
        state = state.copy(
            requests = state.requests.filterNot { it.id == requestId },
            offers = state.offers.filterNot { it.requestId == requestId },
            notifications = state.notifications.filterNot { it.requestId == requestId }
        ),
        message = "Request deleted."
    )
}

object RequestActions {
    fun deleteFromCloud(groupId: String, requestId: String, onDone: (String) -> Unit) {
        FirebaseFirestore.getInstance()
            .collection("groups").document(groupId)
            .collection("requests").document(requestId)
            .delete()
            .addOnSuccessListener { onDone("Request deleted.") }
            .addOnFailureListener { onDone("Failed to delete request: ${it.localizedMessage}") }
    }
}
