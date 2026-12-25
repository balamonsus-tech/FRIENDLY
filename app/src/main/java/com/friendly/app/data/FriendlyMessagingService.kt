package com.friendly.app.data

import android.content.Context
import android.provider.Settings
import com.friendly.app.model.AppNotification
import com.friendly.app.model.NotificationKind
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.firestore
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.google.firebase.messaging.messaging
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Handles incoming Firebase Cloud Messaging (FCM) push notifications and device token refreshes.
 * Confidential notification payloads never include the requestor's name.
 */
class FriendlyMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        cacheToken(applicationContext, token)
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        uploadToken(applicationContext, uid, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val title = data["title"] ?: message.notification?.title ?: "FRIENDLY update"
        val body = data["body"] ?: message.notification?.body ?: return
        val notifId = data["id"] ?: message.messageId ?: FriendlyRepository.generateId("fcm")
        val groupId = data["groupId"].orEmpty()
        val requestId = data["requestId"]?.takeIf { it.isNotBlank() }
        val transactionId = data["transactionId"]?.takeIf { it.isNotBlank() }
        val recipientId = data["recipientId"] ?: FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        val kind = runCatching {
            NotificationKind.valueOf(data["kind"] ?: NotificationKind.NEW_REQUEST.name)
        }.getOrDefault(NotificationKind.NEW_REQUEST)
        val createdAtMillis = data["createdAtMillis"]?.toLongOrNull() ?: System.currentTimeMillis()

        val item = AppNotification(
            id = notifId,
            recipientId = recipientId,
            groupId = groupId,
            requestId = requestId,
            transactionId = transactionId,
            kind = kind,
            title = title,
            body = body,
            isRead = false,
            createdAtMillis = createdAtMillis
        )
        NotificationHelper.postSystemNotification(applicationContext, item)
    }

    companion object {
        private const val PREFS_NAME = "friendly_fcm_prefs"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_CACHED_TOKEN = "fcm_token"

        fun getOrCreateDeviceId(context: Context): String {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val existing = prefs.getString(KEY_DEVICE_ID, null)
            if (!existing.isNullOrBlank()) return existing
            val androidId = runCatching {
                Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            }.getOrNull()
            val generated = if (!androidId.isNullOrBlank()) {
                "android_$androidId"
            } else {
                "android_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            }
            prefs.edit().putString(KEY_DEVICE_ID, generated).apply()
            return generated
        }

        private fun cacheToken(context: Context, token: String) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CACHED_TOKEN, token)
                .apply()
        }

        suspend fun syncCurrentToken(context: Context, uid: String) {
            val token = runCatching {
                Firebase.messaging.token.await()
            }.getOrNull() ?: context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_CACHED_TOKEN, null)

            if (!token.isNullOrBlank()) {
                cacheToken(context, token)
                uploadToken(context, uid, token)
            }
        }

        private fun uploadToken(context: Context, uid: String, token: String) {
            val deviceId = getOrCreateDeviceId(context)
            val payload = hashMapOf(
                "token" to token,
                "platform" to "android",
                "updatedAtMillis" to System.currentTimeMillis()
            )
            Firebase.firestore
                .collection("users")
                .document(uid)
                .collection("devices")
                .document(deviceId)
                .set(payload)
        }
    }
}
