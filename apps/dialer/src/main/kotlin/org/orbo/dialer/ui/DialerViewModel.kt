package org.orbo.dialer.ui

import androidx.lifecycle.ViewModel
import org.orbo.dialer.data.CallEntry
import org.orbo.dialer.data.ContactEntry
import org.orbo.dialer.data.DialerRepository

class DialerViewModel(private val repository: DialerRepository) : ViewModel() {

    fun hasPermission(permission: String): Boolean = repository.hasPermission(permission)

    fun queryContacts(): Result<List<ContactEntry>> = repository.queryContacts()

    fun queryCallLog(): Result<List<CallEntry>> = repository.queryCallLog()
}
