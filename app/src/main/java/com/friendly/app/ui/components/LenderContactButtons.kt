package com.friendly.app.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.friendly.app.model.FriendlyState

internal fun FriendlyState.lenderPhone(groupId: String, lenderId: String, sharedPhone: String): String {
    val group = groups.firstOrNull { it.id == groupId }
    return sharedPhone.trim().ifBlank {
        if (group != null && lenderId in group.memberIds) {
            contacts.firstOrNull { it.id == lenderId }?.phoneNumber.orEmpty().trim()
        } else {
            ""
        }
    }
}

@Composable
internal fun LenderContactButtons(
    phone: String,
    lenderName: String,
    onError: (String) -> Unit
) {
    val context = LocalContext.current

    fun launch(action: String, scheme: String, error: String) {
        runCatching {
            context.startActivity(Intent(action, Uri.fromParts(scheme, phone, null)))
        }.onFailure { onError(error) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                enabled = phone.isNotBlank(),
                onClick = { launch(Intent.ACTION_DIAL, "tel", "No dialer app available on this device.") },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Call")
            }
            OutlinedButton(
                enabled = phone.isNotBlank(),
                onClick = { launch(Intent.ACTION_SENDTO, "smsto", "No messaging app available on this device.") },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Sms, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Text")
            }
        }
        if (phone.isBlank()) {
            Text(
                text = "No phone number is available for $lenderName.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
