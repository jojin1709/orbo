package org.orbo.dialer.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

/** Read-only contacts/call-log access; dialing itself needs no permission. */
class DialerRepository(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    fun queryContacts(): Result<List<ContactEntry>> {
        if (!hasPermission(Manifest.permission.READ_CONTACTS)) return Result.success(emptyList())
        return runCatching {
            val result = mutableListOf<ContactEntry>()
            resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone._ID,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                ),
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    result += ContactEntry(
                        id = cursor.getLong(0),
                        name = cursor.getString(1) ?: "",
                        number = cursor.getString(2) ?: "",
                    )
                }
            }
            result
        }
    }

    fun queryCallLog(): Result<List<CallEntry>> {
        if (!hasPermission(Manifest.permission.READ_CALL_LOG)) return Result.success(emptyList())
        return runCatching {
            val result = mutableListOf<CallEntry>()
            resolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(
                    CallLog.Calls._ID,
                    CallLog.Calls.NUMBER,
                    CallLog.Calls.DATE,
                    CallLog.Calls.TYPE,
                    CallLog.Calls.DURATION,
                ),
                null,
                null,
                "${CallLog.Calls.DATE} DESC",
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    result += CallEntry(
                        id = cursor.getLong(0),
                        number = cursor.getString(1) ?: "",
                        date = cursor.getLong(2),
                        type = cursor.getInt(3),
                        durationSec = cursor.getLong(4),
                    )
                }
            }
            result
        }
    }
}
