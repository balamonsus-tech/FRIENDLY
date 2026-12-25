package com.friendly.app.data

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import com.friendly.app.model.DevicePhoneContact
import com.friendly.app.model.FriendlyContact

/**
 * Reads existing contacts from the device's phone book (ContactsContract),
 * mirroring Splitwise's "add from phone contacts" workflow.
 */
object PhoneContactsHelper {

    fun loadAllPhoneContacts(context: Context): List<DevicePhoneContact> {
        val resolver = context.contentResolver
        val emailMap = mutableMapOf<String, String>()

        // Load primary emails keyed by contact ID (best-effort)
        runCatching {
            resolver.query(
                ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Email.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Email.ADDRESS
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.CONTACT_ID)
                val addrIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.ADDRESS)
                while (cursor.moveToNext()) {
                    if (idIdx < 0 || addrIdx < 0) continue
                    val contactId = cursor.getString(idIdx) ?: continue
                    val email = cursor.getString(addrIdx)?.trim().orEmpty()
                    if (email.isNotBlank() && !emailMap.containsKey(contactId)) {
                        emailMap[contactId] = email
                    }
                }
            }
        }

        val results = LinkedHashMap<String, DevicePhoneContact>()
        runCatching {
            resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} COLLATE NOCASE ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val keyIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    if (nameIdx < 0 || numIdx < 0) continue
                    val contactId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else ""
                    val lookupKey = if (keyIdx >= 0) cursor.getString(keyIdx).orEmpty() else contactId
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val number = cursor.getString(numIdx)?.trim().orEmpty()
                    if (name.isBlank() || number.isBlank()) continue
                    val dedupeKey = "${name.lowercase()}|${FriendlyRepository.normalizePhone(number)}"
                    if (!results.containsKey(dedupeKey)) {
                        results[dedupeKey] = DevicePhoneContact(
                            lookupKey = lookupKey.ifBlank { dedupeKey },
                            displayName = name,
                            phoneNumber = number,
                            email = emailMap[contactId].orEmpty()
                        )
                    }
                }
            }
        }

        return results.values.toList()
    }

    /**
     * Resolves a single contact URI returned by Android's system PickContact intent
     * (works without granting full READ_CONTACTS permission).
     */
    fun resolvePickedPhoneContact(context: Context, contactUri: Uri): FriendlyContact? {
        val resolver = context.contentResolver
        return runCatching {
            resolver.query(
                contactUri,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone._ID,
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                null
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val keyIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val contactId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else ""
                val lookupKey = if (keyIdx >= 0) cursor.getString(keyIdx).orEmpty() else ""
                val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                val number = if (numIdx >= 0) cursor.getString(numIdx)?.trim().orEmpty() else ""
                if (name.isBlank() && number.isBlank()) return@use null

                var email = ""
                if (contactId.isNotBlank()) {
                    runCatching {
                        resolver.query(
                            ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                            arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS),
                            "${ContactsContract.CommonDataKinds.Email.CONTACT_ID} = ?",
                            arrayOf(contactId),
                            null
                        )?.use { ec ->
                            if (ec.moveToFirst()) {
                                val aIdx = ec.getColumnIndex(ContactsContract.CommonDataKinds.Email.ADDRESS)
                                if (aIdx >= 0) email = ec.getString(aIdx)?.trim().orEmpty()
                            }
                        }
                    }
                }

                FriendlyContact(
                    id = "ct_${(lookupKey.ifBlank { FriendlyRepository.normalizePhone(number) }).hashCode().toUInt().toString(16)}",
                    displayName = name.ifBlank { number },
                    phoneNumber = number,
                    email = email,
                    isCurrentUser = false
                )
            }
        }.getOrNull()
    }

    fun toFriendlyContact(device: DevicePhoneContact): FriendlyContact {
        val stableHash = "${device.lookupKey}_${FriendlyRepository.normalizePhone(device.phoneNumber)}"
            .hashCode().toUInt().toString(16)
        return FriendlyContact(
            id = "ct_$stableHash",
            displayName = device.displayName,
            phoneNumber = device.phoneNumber,
            email = device.email,
            isCurrentUser = false
        )
    }
}
