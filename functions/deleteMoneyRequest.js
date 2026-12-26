const { HttpsError } = require("firebase-functions/v2/https");
const { FieldValue } = require("firebase-admin/firestore");

const isDocumentId = (id) =>
  typeof id === "string" && /^[A-Za-z0-9_-]{1,80}$/.test(id) &&
  !(id.startsWith("__") && id.endsWith("__"));

function createDeleteMoneyRequest(db) {
  return async ({ auth, data }) => {
    if (!auth) throw new HttpsError("unauthenticated", "Sign in to delete a request.");
    const { groupId, requestId } = data || {};
    if (!isDocumentId(groupId) || !isDocumentId(requestId)) {
      throw new HttpsError("invalid-argument", "Invalid group or request.");
    }

    const group = db.collection("groups").doc(groupId);
    const request = group.collection("requests").doc(requestId);
    const tombstone = group.collection("deletedRequests").doc(requestId);
    const ledger = group.collection("transactions").where("requestId", "==", requestId).limit(1);

    return db.runTransaction(async (tx) => {
      const membership = await tx.get(group);
      if (!membership.get("memberIds")?.includes(auth.uid)) {
        throw new HttpsError("permission-denied", "You are not a member of this group.");
      }

      const current = await tx.get(request);
      if (!current.exists) {
        // An owner can retry safely if the first response was lost.
        if ((await tx.get(tombstone)).get("requestorId") === auth.uid) return { deleted: true };
        throw new HttpsError("not-found", "Request not found.");
      }
      if (current.get("requestorId") !== auth.uid) {
        throw new HttpsError("permission-denied", "Only the requestor can delete this request.");
      }

      // New client writes touch this same request. The query also protects legacy
      // transactions, including closed ones recorded before the marker existed.
      if (current.get("recordedTransactionId") || !(await tx.get(ledger)).empty) {
        throw new HttpsError("failed-precondition", "A transaction has already been recorded.");
      }

      tx.create(tombstone, { requestorId: auth.uid, deletedAt: FieldValue.serverTimestamp() });
      tx.delete(request);
      return { deleted: true };
    });
  };
}

module.exports = { createDeleteMoneyRequest };
