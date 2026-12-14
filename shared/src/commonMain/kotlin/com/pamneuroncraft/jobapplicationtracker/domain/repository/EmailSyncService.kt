package com.pamneuroncraft.jobapplicationtracker.domain.repository

import com.pamneuroncraft.jobapplicationtracker.domain.model.EmailMessage
import com.pamneuroncraft.jobapplicationtracker.domain.model.EmailProvider

interface EmailSyncService {
    /**
     * Checks if the app has permission to sync from the specified provider.
     */
    suspend fun hasPermission(provider: EmailProvider): Boolean

    /**
     * Fetches new emails since the last sync timestamp, optionally scoped with active
     * tracked company names to catch casual recruiter/booking/calendar emails.
     */
    suspend fun fetchNewEmails(
        provider: EmailProvider,
        sinceTimestamp: Long,
        activeCompanyNames: List<String> = emptyList()
    ): Result<List<EmailMessage>>
}
