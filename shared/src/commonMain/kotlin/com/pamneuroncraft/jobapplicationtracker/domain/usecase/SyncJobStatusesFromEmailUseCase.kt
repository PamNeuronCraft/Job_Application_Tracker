package com.pamneuroncraft.jobapplicationtracker.domain.usecase

import com.pamneuroncraft.jobapplicationtracker.AppConfig
import com.pamneuroncraft.jobapplicationtracker.data.local.LocalSettings
import com.pamneuroncraft.jobapplicationtracker.domain.model.EmailProvider
import com.pamneuroncraft.jobapplicationtracker.domain.model.JobApplication
import com.pamneuroncraft.jobapplicationtracker.domain.model.JobStatus
import com.pamneuroncraft.jobapplicationtracker.domain.repository.AuthService
import com.pamneuroncraft.jobapplicationtracker.domain.repository.EmailSyncService
import com.pamneuroncraft.jobapplicationtracker.domain.repository.JobExtractor
import com.pamneuroncraft.jobapplicationtracker.domain.repository.JobRepository
import com.pamneuroncraft.jobapplicationtracker.domain.repository.NotificationService
import kotlin.time.Instant
import kotlinx.coroutines.flow.first

class SyncJobStatusesFromEmailUseCase(
    private val emailSyncService: EmailSyncService,
    private val jobExtractor: JobExtractor,
    private val jobRepository: JobRepository,
    private val localSettings: LocalSettings,
    private val appConfig: AppConfig,
    private val authService: AuthService,
    private val notificationService: NotificationService? = null
) {
    companion object {
        const val MIN_CONFIDENCE_THRESHOLD = 0.7f
        private const val SAME_COMPANY_TITLE_THRESHOLD = 0.6
        private const val COMPANYLESS_TITLE_THRESHOLD = 0.85

        private val COMPANY_NOISE_WORDS = Regex(
            "\\b(inc|llc|corp|corporation|ltd|limited|co|company|group|technologies|technology|tech|labs|solutions|gmbh|plc|talent|acquisition|recruiting|recruitment|careers|career|hr|hiring|team|job|inquiry|bookings|booking)\\b"
        )
        private val REQ_ID_PREFIX =
            Regex("^\\s*(?:[a-z]{1,4}[-_]?\\d{4,}|req[-_\\s]?\\d+|job[-_\\s]?\\d+|#\\d+)\\s*[-–—:|]?\\s*")
        private val PARENTHETICAL_TAG =
            Regex("\\((?:open|closed|remote|hybrid|onsite|on-site|full[-\\s]?time|part[-\\s]?time|contract|us|usa)\\)")
    }

    suspend operator fun invoke(): Result<Int> {
        if (!appConfig.featureEmailSync || !localSettings.isEmailSyncEnabled) return Result.success(0)

        if (!authService.isUserSignedIn()) {
            return Result.failure(Exception("User must be signed in to sync email statuses"))
        }

        // Currently supporting Gmail
        val provider = EmailProvider.GMAIL
        if (!emailSyncService.hasPermission(provider)) {
            return Result.failure(Exception("Permission not granted for $provider"))
        }

        val workingJobs = jobRepository.getAllJobs().first().toMutableList()
        val activeJobs = workingJobs.filter {
            it.status == JobStatus.APPLIED || it.status == JobStatus.INTERVIEW
        }
        if (activeJobs.isEmpty()) return Result.success(0)

        val activeCompanyNames = activeJobs
            .sortedByDescending { it.updatedAt }
            .map { it.companyName }
            .filter { it.isNotBlank() }
            .distinct()

        val lastSyncTime = localSettings.lastEmailSyncTime
        val emailsResult = emailSyncService.fetchNewEmails(provider, lastSyncTime, activeCompanyNames)

        if (emailsResult.isFailure) return Result.failure(emailsResult.exceptionOrNull()!!)

        val emails = emailsResult.getOrNull().orEmpty().sortedBy { it.timestamp }
        if (emails.isEmpty()) return Result.success(0)

        var updateCount = 0
        var latestProcessedTimestamp = lastSyncTime
        var canAdvanceTimestamp = true
        var lastError: Throwable? = null

        for (email in emails) {
            // Deduplication check by source email ID
            if (email.id.isNotEmpty() && localSettings.isEmailProcessed(email.id)) {
                if (canAdvanceTimestamp && email.timestamp > latestProcessedTimestamp) {
                    latestProcessedTimestamp = email.timestamp
                }
                continue
            }

            val extractResult = jobExtractor.extractStatusUpdate(
                emailBody = email.body,
                subject = email.subject,
                sender = email.sender
            )

            if (extractResult.isFailure) {
                // Do not mark failed emails as processed or advance sync watermark past them
                lastError = extractResult.exceptionOrNull()
                canAdvanceTimestamp = false
                continue
            }

            val extractedUpdate = extractResult.getOrNull()
            if (extractedUpdate != null && extractedUpdate.confidence >= MIN_CONFIDENCE_THRESHOLD) {
                val parsedInterviewDate = if (extractedUpdate.newStatus == JobStatus.INTERVIEW) {
                    extractedUpdate.interviewDateIso?.let { runCatching { Instant.parse(it) }.getOrNull() }
                } else {
                    null
                }

                val matchingJob = findMatchingJob(
                    jobs = workingJobs,
                    extractedCompanyName = extractedUpdate.companyName,
                    extractedJobTitle = extractedUpdate.jobTitle,
                    newStatus = extractedUpdate.newStatus,
                    hasInterviewDate = parsedInterviewDate != null
                )

                if (matchingJob != null) {
                    val statusChanged = isValidStatusTransition(matchingJob.status, extractedUpdate.newStatus)
                    val interviewDateChanged = extractedUpdate.newStatus == JobStatus.INTERVIEW &&
                        matchingJob.status == JobStatus.INTERVIEW &&
                        parsedInterviewDate != null &&
                        matchingJob.interviewDate != parsedInterviewDate

                    if (statusChanged || interviewDateChanged) {
                        val updatedJob = matchingJob.copy(
                            status = if (statusChanged) extractedUpdate.newStatus else matchingJob.status,
                            interviewDate = parsedInterviewDate ?: matchingJob.interviewDate
                        )
                        jobRepository.updateJob(updatedJob)
                        val idx = workingJobs.indexOfFirst { it.id == matchingJob.id }
                        if (idx >= 0) {
                            workingJobs[idx] = updatedJob
                        }
                        if (updatedJob.status == JobStatus.INTERVIEW && parsedInterviewDate != null) {
                            notificationService?.scheduleInterviewReminder(updatedJob)
                        }
                        updateCount++
                    }
                }
            }

            if (email.id.isNotEmpty()) {
                localSettings.markEmailProcessed(email.id)
            }
            if (canAdvanceTimestamp && email.timestamp > latestProcessedTimestamp) {
                latestProcessedTimestamp = email.timestamp
            }
        }

        if (latestProcessedTimestamp > lastSyncTime) {
            localSettings.lastEmailSyncTime = latestProcessedTimestamp
        }

        if (updateCount == 0 && lastError != null) {
            return Result.failure(lastError)
        }

        return Result.success(updateCount)
    }

    internal fun findMatchingJob(
        jobs: List<JobApplication>,
        extractedCompanyName: String?,
        extractedJobTitle: String?,
        newStatus: JobStatus,
        hasInterviewDate: Boolean = false
    ): JobApplication? {
        // Only consider jobs that can validly transition, or active INTERVIEW jobs receiving a confirmed date
        val eligibleJobs = jobs.filter { job ->
            isValidStatusTransition(job.status, newStatus) ||
                (newStatus == JobStatus.INTERVIEW && hasInterviewDate && job.status == JobStatus.INTERVIEW)
        }
        if (eligibleJobs.isEmpty()) return null

        val normalizedExtractedCompany = extractedCompanyName?.let { normalizeCompanyName(it) }.orEmpty()

        if (normalizedExtractedCompany.isNotBlank()) {
            val companyCandidates = eligibleJobs.filter { job ->
                val normalizedJobCompany = normalizeCompanyName(job.companyName)
                normalizedJobCompany.isNotBlank() && (
                    normalizedJobCompany.contains(normalizedExtractedCompany) ||
                        normalizedExtractedCompany.contains(normalizedJobCompany)
                    )
            }

            if (companyCandidates.size == 1) {
                return companyCandidates.first()
            }

            if (companyCandidates.size > 1 && !extractedJobTitle.isNullOrBlank()) {
                return findBestTitleMatch(
                    candidates = companyCandidates,
                    extractedJobTitle = extractedJobTitle,
                    minScore = SAME_COMPANY_TITLE_THRESHOLD
                )
            }

            // Multiple or zero company matches and cannot disambiguate
            if (companyCandidates.size > 1) return null
        }

        // Fallback when email does not identify the company (e.g., anonymous ATS noreply email)
        if (normalizedExtractedCompany.isBlank() && !extractedJobTitle.isNullOrBlank()) {
            return findBestTitleMatch(
                candidates = eligibleJobs,
                extractedJobTitle = extractedJobTitle,
                minScore = COMPANYLESS_TITLE_THRESHOLD
            )
        }

        return null
    }

    private fun findBestTitleMatch(
        candidates: List<JobApplication>,
        extractedJobTitle: String,
        minScore: Double
    ): JobApplication? {
        val extractedTokens = normalizeJobTitleTokens(extractedJobTitle)
        if (extractedTokens.isEmpty()) return null

        val scored = candidates.mapNotNull { job ->
            val jobTokens = normalizeJobTitleTokens(job.jobName)
            if (jobTokens.isEmpty()) return@mapNotNull null
            val score = computeTitleSimilarity(extractedTokens, jobTokens)
            if (score >= minScore) job to score else null
        }.sortedByDescending { it.second }

        if (scored.isEmpty()) return null
        // Require a unique best match to avoid updating the wrong role
        if (scored.size > 1 && scored[0].second == scored[1].second) return null

        return scored.first().first
    }

    private fun computeTitleSimilarity(tokensA: List<String>, tokensB: List<String>): Double {
        if (tokensA == tokensB) return 1.0

        val joinedA = tokensA.joinToString(" ")
        val joinedB = tokensB.joinToString(" ")
        if (joinedA.contains(joinedB) || joinedB.contains(joinedA)) {
            return 0.92
        }

        val setA = tokensA.toSet()
        val setB = tokensB.toSet()
        val commonCount = setA.intersect(setB).size
        if (commonCount == 0) return 0.0

        val containment = commonCount.toDouble() / minOf(setA.size, setB.size)
        val jaccard = commonCount.toDouble() / setA.union(setB).size
        return (containment * 0.65) + (jaccard * 0.35)
    }

    internal fun normalizeCompanyName(name: String): String = name.lowercase()
        .replace("®", "")
        .replace("™", "")
        .replace("©", "")
        .replace(COMPANY_NOISE_WORDS, " ")
        .replace(Regex("[^a-z0-9]"), "")
        .trim()

    internal fun normalizeJobTitleTokens(title: String): List<String> {
        val cleaned = title.lowercase()
            .replace(REQ_ID_PREFIX, "")
            .replace(PARENTHETICAL_TAG, " ")
            .replace(Regex("[–—\\-/|_,.:()\\[\\]]"), " ")
            .replace(Regex("[^a-z0-9\\s+]"), " ")
            .trim()

        if (cleaned.isBlank()) return emptyList()

        return cleaned.split(Regex("\\s+"))
            .flatMap { token ->
                when (token) {
                    "sde" -> listOf("software", "development", "engineer")
                    "swe" -> listOf("software", "engineer")
                    "sw" -> listOf("software")
                    "sr" -> listOf("senior")
                    "jr" -> listOf("junior")
                    "eng", "engr" -> listOf("engineer")
                    "dev" -> listOf("development")
                    "mgr" -> listOf("manager")
                    "assoc" -> listOf("associate")
                    "prin" -> listOf("principal")
                    "arch" -> listOf("architect")
                    "i" -> listOf("1")
                    "ii" -> listOf("2")
                    "iii" -> listOf("3")
                    "iv" -> listOf("4")
                    "v" -> listOf("5")
                    else -> listOf(token)
                }
            }
            .filter { it.isNotBlank() }
    }

    private fun isValidStatusTransition(currentStatus: JobStatus, newStatus: JobStatus): Boolean {
        if (currentStatus == newStatus) return false
        return when (currentStatus) {
            JobStatus.APPLIED -> newStatus in listOf(JobStatus.INTERVIEW, JobStatus.OFFER, JobStatus.NO_OFFER)

            JobStatus.INTERVIEW -> newStatus in listOf(JobStatus.OFFER, JobStatus.NO_OFFER)

            JobStatus.OFFER -> false

            // Terminal status
            JobStatus.NO_OFFER -> false // Terminal status
        }
    }
}
