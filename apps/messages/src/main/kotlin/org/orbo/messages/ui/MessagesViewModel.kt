package org.orbo.messages.ui

import androidx.lifecycle.ViewModel
import org.orbo.messages.data.MessagesRepository
import org.orbo.messages.data.SmsMessage

class MessagesViewModel(private val repository: MessagesRepository) : ViewModel() {

    fun hasSmsPermission(): Boolean = repository.hasSmsPermission()

    fun queryMessages(): Result<List<SmsMessage>> = repository.queryMessages()
}
