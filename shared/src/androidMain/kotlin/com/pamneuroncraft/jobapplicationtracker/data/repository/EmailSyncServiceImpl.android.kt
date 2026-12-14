@file:Suppress("ktlint:standard:filename")

package com.pamneuroncraft.jobapplicationtracker.data.repository

import android.content.Context
import android.util.Base64
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.gmail.Gmail
import com.google.api.services.gmail.model.MessagePart
import com.google.auth.http.HttpCredentialsAdapter
import com.google.auth.oauth2.AccessToken
import com.google.auth.oauth2.GoogleCredentials
import com.pamneuroncraft.jobapplicationtracker.domain.model.EmailMessage
import com.pamneuroncraft.jobapplicationtracker.domain.model.EmailProvider
import com.pamneuroncraft.jobapplicationtracker.domain.repository.EmailSyncService
import com.pamneuroncraft.jobapplicationtracker.domain.util.EmailSearchQueryBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup

class AndroidEmailSyncService(private val context: Context) : EmailSyncService {

    companion object {
        private const val TAG = "AndroidEmailSyncService"
        private const val GMAIL_READONLY_SCOPE = "https://www.googleapis.com/auth/gmail.readonly"
        private const val DEFAULT_INITIAL_LOOKBACK_MS = 30L * 24 * 60 * 60 * 1000
        private const val SYNC_OVERLAP_SECONDS = 300L
        private const val MAX_MESSAGES_PER_SYNC = 50L
    }

    private suspend fun authorizeGmailSilently(): AuthorizationResult? = try {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(GMAIL_READONLY_SCOPE)))
            .build()
        val result = Identity.getAuthorizationClient(context)
            .authorize(request)
            .await()
        if (result.hasResolution()) null else result
    } catch (e: Exception) {
        Log.e(TAG, "Silent Gmail authorization failed: ${e.message}", e)
        null
    }

    override suspend fun hasPermission(provider: EmailProvider): Boolean {
        if (provider != EmailProvider.GMAIL) return false
        val authResult = authorizeGmailSilently() ?: return false
        return !authResult.accessToken.isNullOrBlank()
    }

    override suspend fun fetchNewEmails(
        provider: EmailProvider,
        sinceTimestamp: Long,
        activeCompanyNames: List<String>
    ): Result<List<EmailMessage>> = withContext(Dispatchers.IO) {
        if (provider != EmailProvider.GMAIL) return@withContext Result.failure(Exception("Unsupported provider"))

        try {
            val authResult = authorizeGmailSilently()
                ?: return@withContext Result.failure(
                    Exception("Gmail permission not granted or requires re-authorization")
                )

            val accessToken = authResult.accessToken
                ?: return@withContext Result.failure(Exception("Missing Gmail access token"))

            val credentials = GoogleCredentials.create(AccessToken(accessToken, null))
            val service = Gmail.Builder(
                NetHttpTransport(),
                GsonFactory.getDefaultInstance(),
                HttpCredentialsAdapter(credentials)
            )
                .setApplicationName("Job Application Tracker")
                .build()

            val effectiveSinceMs = if (sinceTimestamp > 0L) {
                sinceTimestamp
            } else {
                System.currentTimeMillis() - DEFAULT_INITIAL_LOOKBACK_MS
            }
            val afterSeconds = ((effectiveSinceMs / 1000L) - SYNC_OVERLAP_SECONDS).coerceAtLeast(0L)

            val query = EmailSearchQueryBuilder.buildGmailQuery(afterSeconds, activeCompanyNames)
            val response = service.users().messages().list("me")
                .setQ(query)
                .setMaxResults(MAX_MESSAGES_PER_SYNC)
                .execute()

            val messages = response.messages ?: emptyList()
            val result = messages.mapNotNull { msg ->
                try {
                    val fullMsg = service.users().messages().get("me", msg.id)
                        .setFormat("full")
                        .execute()
                    val headers = fullMsg.payload?.headers.orEmpty()
                    val sender = headers.find { it.name.equals("From", ignoreCase = true) }?.value ?: ""
                    val subject = headers.find { it.name.equals("Subject", ignoreCase = true) }?.value ?: ""
                    val decodedBody = extractBodyText(fullMsg.payload)
                    val body = decodedBody.ifBlank { fullMsg.snippet ?: "" }

                    EmailMessage(
                        id = fullMsg.id ?: msg.id,
                        sender = sender,
                        subject = subject,
                        body = body,
                        timestamp = fullMsg.internalDate ?: 0L
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to fetch message ${msg.id}: ${e.message}", e)
                    null
                }
            }.sortedBy { it.timestamp }

            Result.success(result)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch emails: ${e.message}", e)
            Result.failure(e)
        }
    }

    private fun extractBodyText(payload: MessagePart?): String {
        if (payload == null) return ""

        val plainTextParts = mutableListOf<String>()
        val htmlParts = mutableListOf<String>()
        val calendarParts = mutableListOf<String>()
        collectBodyParts(payload, plainTextParts, htmlParts, calendarParts)

        val mainBody = plainTextParts.joinToString("\n").trim().ifBlank {
            val htmlCombined = htmlParts.joinToString("\n").trim()
            if (htmlCombined.isNotBlank()) Jsoup.parse(htmlCombined).text().trim() else ""
        }

        val calendarMetadata = extractCalendarSummary(calendarParts)
        return when {
            mainBody.isNotBlank() && calendarMetadata.isNotBlank() -> "$mainBody\n$calendarMetadata"
            mainBody.isNotBlank() -> mainBody
            calendarMetadata.isNotBlank() -> calendarMetadata
            else -> ""
        }
    }

    private fun collectBodyParts(
        part: MessagePart,
        plainTextParts: MutableList<String>,
        htmlParts: MutableList<String>,
        calendarParts: MutableList<String>
    ) {
        val mimeType = part.mimeType?.lowercase().orEmpty()
        val rawData = part.body?.data

        if (!rawData.isNullOrBlank()) {
            val decoded = decodeBase64Url(rawData)
            if (decoded.isNotBlank()) {
                when {
                    mimeType.startsWith("text/plain") -> plainTextParts.add(decoded)

                    mimeType.startsWith("text/html") -> htmlParts.add(decoded)

                    mimeType.startsWith("text/calendar") || mimeType.startsWith("application/ics") -> {
                        calendarParts.add(decoded)
                    }

                    mimeType.isBlank() -> plainTextParts.add(decoded)
                }
            }
        }

        part.parts?.forEach { child ->
            collectBodyParts(child, plainTextParts, htmlParts, calendarParts)
        }
    }

    private fun extractCalendarSummary(calendarParts: List<String>): String {
        if (calendarParts.isEmpty()) return ""
        val lines = calendarParts
            .joinToString("\n")
            .replace("\r\n ", "")
            .replace("\n ", "")
            .lines()

        val summary = lines.firstOrNull { it.startsWith("SUMMARY", ignoreCase = true) }
            ?.substringAfter(":", "")?.trim()
        val dtStart = lines.firstOrNull { it.startsWith("DTSTART", ignoreCase = true) }?.trim()
        val dtEnd = lines.firstOrNull { it.startsWith("DTEND", ignoreCase = true) }?.trim()

        val details = listOfNotNull(
            summary?.takeIf { it.isNotBlank() }?.let { "Event: $it" },
            dtStart?.takeIf { it.isNotBlank() },
            dtEnd?.takeIf { it.isNotBlank() }
        )
        return if (details.isNotEmpty()) {
            "Calendar Invite Details: ${details.joinToString(" | ")}"
        } else {
            ""
        }
    }

    private fun decodeBase64Url(encoded: String): String = try {
        val bytes = Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP)
        String(bytes, Charsets.UTF_8)
    } catch (e: Exception) {
        Log.w(TAG, "Failed to decode Gmail body part: ${e.message}")
        ""
    }
}
