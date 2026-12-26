const { onDocumentCreated } = require("firebase-functions/v2/firestore");
const { logger } = require("firebase-functions");
const admin = require("firebase-admin");
const { onCall } = require("firebase-functions/v2/https");
const { createDeleteMoneyRequest } = require("./deleteMoneyRequest");

admin.initializeApp();

exports.deleteMoneyRequest = onCall((request) =>
  createDeleteMoneyRequest(admin.firestore())(request)
);

/**
 * Dispatches real FCM push notifications across separate phones whenever a
 * confidential notification document is created under users/{uid}/notifications/{notificationId}.
 *
 * Privacy: sends only the title/body already generated for the recipient
 * (never includes the requestor's name for NEW_REQUEST or REPAYMENT_REGISTERED).
 */
exports.sendFriendlyNotification = onDocumentCreated(
  "users/{uid}/notifications/{notificationId}",
  async (event) => {
    const snap = event.data;
    if (!snap) return;

    const uid = event.params.uid;
    const notifId = event.params.notificationId;
    const data = snap.data() || {};

    const title = String(data.title || "FRIENDLY update");
    const body = String(data.body || "");
    if (!body) return;

    const devicesSnap = await admin
      .firestore()
      .collection("users")
      .document(uid)
      .collection("devices")
      .get();

    const tokens = [];
    const docByToken = new Map();
    for (const doc of devicesSnap.docs) {
      const token = doc.get("token");
      if (typeof token === "string" && token.length > 0) {
        tokens.push(token);
        docByToken.set(token, doc.ref);
      }
    }

    if (tokens.length === 0) {
      logger.info("No FCM tokens registered for recipient", { uid, notifId });
      return;
    }

    const message = {
      tokens,
      notification: {
        title,
        body,
      },
      android: {
        priority: "high",
        notification: {
          channelId: "friendly_group_updates",
        },
      },
      data: {
        id: String(data.id || notifId),
        recipientId: uid,
        groupId: String(data.groupId || ""),
        requestId: String(data.requestId || ""),
        transactionId: String(data.transactionId || ""),
        kind: String(data.kind || "NEW_REQUEST"),
        title,
        body,
        createdAtMillis: String(data.createdAtMillis || Date.now()),
      },
    };

    const response = await admin.messaging().sendEachForMulticast(message);
    logger.info("Sent FCM multicast", {
      uid,
      notifId,
      successCount: response.successCount,
      failureCount: response.failureCount,
    });

    // Clean up stale or unregistered tokens automatically.
    const cleanup = [];
    response.responses.forEach((res, idx) => {
      if (!res.success && res.error) {
        const code = res.error.code;
        if (
          code === "messaging/invalid-registration-token" ||
          code === "messaging/registration-token-not-registered"
        ) {
          const ref = docByToken.get(tokens[idx]);
          if (ref) cleanup.push(ref.delete());
        }
      }
    });
    if (cleanup.length > 0) {
      await Promise.all(cleanup);
    }
  }
);
