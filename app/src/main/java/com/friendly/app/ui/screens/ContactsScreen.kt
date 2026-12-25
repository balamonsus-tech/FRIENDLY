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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.friendly.app.model.DevicePhoneContact
import com.friendly.app.model.FriendlyContact
import com.friendly.app.model.FriendlyState
import com.friendly.app.ui.components.AvatarCircle
import com.friendly.app.ui.components.EmptyStateCard
import com.friendly.app.ui.components.FriendlyCard
import com.friendly.app.ui.components.PrivacyBanner

@Composable
fun ContactsScreen(
    state: FriendlyState,
    onAddFromPhoneContacts: () -> Unit,
    onPickSingleContact: () -> Unit,
    onRemoveContact: (String) -> Unit,
    onLoadSampleCircle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val savedContacts = remember(state.contacts, state.currentUserId) {
        state.contacts.filter { it.id != state.currentUserId && !it.isCurrentUser }
    }
    var contactToDelete by remember { mutableStateOf<FriendlyContact?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            PrivacyBanner(
                text = "Contacts in FRIENDLY come straight from your phone contacts (just like Splitwise). Add them to groups so they can respond to requests."
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onAddFromPhoneContacts,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Contacts,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Phone Contacts", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onPickSingleContact,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PersonAdd,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Pick One", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (savedContacts.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Rounded.Contacts,
                    title = "No contacts added yet",
                    subtitle = "Import trusted people from your phone contacts to invite them into FRIENDLY groups.",
                    primaryActionLabel = "Browse Phone Contacts",
                    onPrimaryAction = onAddFromPhoneContacts,
                    secondaryActionLabel = "Or load sample circle to test",
                    onSecondaryAction = onLoadSampleCircle
                )
            }
        } else {
            item {
                Text(
                    text = "${savedContacts.size} SAVED CONTACT${if (savedContacts.size == 1) "" else "S"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(savedContacts, key = { it.id }) { contact ->
                val groupNames = remember(state.groups, contact.id) {
                    state.groups.filter { contact.id in it.memberIds }.map { it.name }
                }
                FriendlyCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AvatarCircle(label = contact.displayName, size = 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = contact.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = contact.phoneNumber.ifBlank { "No phone number" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (groupNames.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Groups: ${groupNames.joinToString(", ")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(onClick = { contactToDelete = contact }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Remove contact",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    contactToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { contactToDelete = null },
            title = { Text("Remove ${target.displayName}?") },
            text = {
                Text("They will be removed from your FRIENDLY contacts and groups. Your phone's contacts app is not affected.")
            },
            confirmButton = {
                Button(onClick = {
                    onRemoveContact(target.id)
                    contactToDelete = null
                }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { contactToDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun PhoneContactPickerDialog(
    deviceContacts: List<DevicePhoneContact>,
    isLoading: Boolean,
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
    onUseSystemPicker: () -> Unit,
    onConfirmSelection: (List<DevicePhoneContact>) -> Unit,
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<DevicePhoneContact>() }

    val filtered = remember(deviceContacts, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) deviceContacts
        else deviceContacts.filter {
            it.displayName.lowercase().contains(q) || it.phoneNumber.contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Add Phone Contacts", style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close")
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                when {
                    !hasPermission -> {
                        Text(
                            text = "Grant Contacts permission to browse and multi-select existing phone contacts (like Splitwise), or use the system picker to choose one without granting full access.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = onRequestPermission,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Allow Contacts Access")
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = onUseSystemPicker,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Use System Contact Picker")
                        }
                    }

                    isLoading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    deviceContacts.isEmpty() -> {
                        Text(
                            text = "No phone contacts with numbers were found on this device. Add contacts in your device's Contacts app first, or use the system picker.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = onUseSystemPicker,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Open System Picker")
                        }
                    }

                    else -> {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = { Text("Search name or phone") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        ) {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 120.dp, max = 320.dp)
                            ) {
                                items(filtered, key = { "${it.lookupKey}_${it.phoneNumber}" }) { item ->
                                    val isChecked = selected.contains(item)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                if (isChecked) selected.remove(item)
                                                else selected.add(item)
                                            }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = isChecked,
                                            onCheckedChange = { checked ->
                                                if (checked && !selected.contains(item)) selected.add(item)
                                                else if (!checked) selected.remove(item)
                                            }
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        AvatarCircle(label = item.displayName, size = 34.dp)
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.displayName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = item.phoneNumber,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (hasPermission && deviceContacts.isNotEmpty()) {
                Button(
                    enabled = selected.isNotEmpty(),
                    onClick = { onConfirmSelection(selected.toList()) }
                ) {
                    Text("Add (${selected.size})")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
