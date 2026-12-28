package org.orbo.messages.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat

/** Read-only SMS access; no send/receive services or default-SMS role. */
class MessagesRepository(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    fun hasSmsPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun queryMessages(): Result<List<SmsMessage>> {
        if (!hasSmsPermission()) return Result.success(emptyList())
        return runCatching {
            val result = mutableListOf<SmsMessage>()
            val projection =
                arrayOf(
                    Telephony.Sms._ID,
                    Telephony.Sms.THREAD_ID,
                    Telephony.Sms.ADDRESS,
                    Telephony.Sms.BODY,
                    Telephony.Sms.DATE,
                    Telephony.Sms.TYPE,
                    Telephony.Sms.READ,
                )
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Sms.DATE} DESC",
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val type = cursor.getInt(5)
                    result += SmsMessage(
                        id = cursor.getLong(0),
                        threadId = cursor.getLong(1),
                        address = cursor.getString(2) ?: "",
                        body = cursor.getString(3) ?: "",
                        date = cursor.getLong(4),
                        type = type,
                        isRead = cursor.getInt(6) != 0,
                        isIncoming = type == Telephony.Sms.MESSAGE_TYPE_INBOX,
                    )
                }
            }
            result
        }
    }
}
