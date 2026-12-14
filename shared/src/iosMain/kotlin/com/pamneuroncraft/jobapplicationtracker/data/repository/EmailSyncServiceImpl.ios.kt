@file:Suppress("ktlint:standard:filename")

package com.pamneuroncraft.jobapplicationtracker.data.repository

import com.pamneuroncraft.jobapplicationtracker.domain.model.EmailMessage
import com.pamneuroncraft.jobapplicationtracker.domain.model.EmailProvider
import com.pamneuroncraft.jobapplicationtracker.domain.repository.EmailSyncService
import com.pamneuroncraft.jobapplicationtracker.domain.util.EmailSearchQueryBuilder
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

class IosEmailSyncService(private val httpClient: HttpClient) : EmailSyncService {

    override suspend fun hasPermission(provider: EmailProvider): Boolean {
        // In a real iOS app, you'd check GIDSignIn.sharedInstance.hasPermissions(...)
        return false
    }

    override suspend fun fetchNewEmails(
        provider: EmailProvider,
        sinceTimestamp: Long,
        activeCompanyNames: List<String>
    ): Result<List<EmailMessage>> = withContext(Dispatchers.Default) {
        if (provider != EmailProvider.GMAIL) return@withContext Result.failure(Exception("Unsupported provider"))

        try {
            // Placeholder: Get the OAuth Access Token from your Auth system
            val accessToken = "YOUR_ACCESS_TOKEN"

            val afterSeconds = ((sinceTimestamp / 1000L) - 300L).coerceAtLeast(0L)
            val query = EmailSearchQueryBuilder.buildGmailQuery(afterSeconds, activeCompanyNames)

            val response: JsonObject = httpClient.get("https://gmail.googleapis.com/gmail/v1/users/me/messages") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                parameter("q", query)
                parameter("maxResults", 50)
            }.body()

            val messages = response["messages"]?.jsonArray ?: emptyList<JsonElement>()
            val result = messages.map { msg ->
                val id = msg.jsonObject["id"]?.jsonPrimitive?.content ?: ""
                val fullMsg: JsonObject = httpClient.get(
                    "https://gmail.googleapis.com/gmail/v1/users/me/messages/$id"
                ) {
                    header(HttpHeaders.Authorization, "Bearer $accessToken")
                    parameter("format", "full")
                }.body()

                val payload = fullMsg["payload"]?.jsonObject
                val headers = payload?.get("headers")?.jsonArray ?: emptyList<JsonElement>()

                EmailMessage(
                    id = id,
                    sender = headers.findHeader("From"),
                    subject = headers.findHeader("Subject"),
                    body = fullMsg["snippet"]?.jsonPrimitive?.content ?: "",
                    timestamp = fullMsg["internalDate"]?.jsonPrimitive?.content?.toLong() ?: 0L
                )
            }.sortedBy { it.timestamp }

            Result.success(result)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun List<JsonElement>.findHeader(name: String): String = this.find {
        it.jsonObject["name"]?.jsonPrimitive?.content.equals(name, ignoreCase = true)
    }
        ?.jsonObject?.get("value")?.jsonPrimitive?.content ?: ""
}
