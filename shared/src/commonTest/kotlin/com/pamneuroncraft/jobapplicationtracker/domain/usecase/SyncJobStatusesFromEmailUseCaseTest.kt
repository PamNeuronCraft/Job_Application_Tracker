package com.pamneuroncraft.jobapplicationtracker.domain.usecase

import androidx.paging.PagingData
import com.pamneuroncraft.jobapplicationtracker.AppConfig
import com.pamneuroncraft.jobapplicationtracker.data.local.LocalSettings
import com.pamneuroncraft.jobapplicationtracker.domain.model.EmailMessage
import com.pamneuroncraft.jobapplicationtracker.domain.model.EmailProvider
import com.pamneuroncraft.jobapplicationtracker.domain.model.JobApplication
import com.pamneuroncraft.jobapplicationtracker.domain.model.JobStatus
import com.pamneuroncraft.jobapplicationtracker.domain.model.JobStatusUpdate
import com.pamneuroncraft.jobapplicationtracker.domain.model.JobType
import com.pamneuroncraft.jobapplicationtracker.domain.repository.AuthService
import com.pamneuroncraft.jobapplicationtracker.domain.repository.EmailSyncService
import com.pamneuroncraft.jobapplicationtracker.domain.repository.ExtractedJob
import com.pamneuroncraft.jobapplicationtracker.domain.repository.JobExtractor
import com.pamneuroncraft.jobapplicationtracker.domain.repository.JobRepository
import com.pamneuroncraft.jobapplicationtracker.domain.repository.User
import com.russhwolf.settings.Settings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking

class SyncJobStatusesFromEmailUseCaseTest {

    private val cvsEmailBody = """
        Dear Pascal,

        Thank you for your interest in R1109548 Staff Software Development Engineer – Android (Open) . After careful review, we will not be moving forward with your application for this role.

        We also encourage you to explore other opportunities at CVS Health® that match your skills and interests. Visit
        https://jobs.cvshealth.com/us/en
        or text “CVS” to 29000 to connect with our virtual recruiting assistant.

        Sincerely,
        CVS Health Talent Acquisition
    """.trimIndent()

    private val jr122209EmailBody = """
        Your engagement in the JR122209 - SW Development Engineer 2 recruitment was appreciated. After careful consideration, we have chosen to pursue a candidate with skills and background which are more closely matched to the position.

        Our website is a great place to revisit periodically to find new opportunities, and our LinkedIn pages offer more profound insight into our corporate and regional activities.

        We wish you the best as you continue your career journey.

        This email box is not monitored. Please do not reply to this message.
    """.trimIndent()

    private val draftKingsEmailBody = """
        Pascal,

        Thank you for taking the time to apply for the Lead Android Engineer position at DraftKings. After carefully reviewing your application, we have decided to move forward with other candidates who more closely match the role's requirements and our team's current needs.

        We appreciate your interest in DraftKings and encourage you to join our Talent Community and fill out your Talent Profile to set up personalized job alerts.

        We hope you’ll consider a career at DraftKings again in the future.

        DraftKings Talent Acquisition
    """.trimIndent()

    @Test
    fun cvsHealthRejection_matchesDespiteEnDashReqIdAndOldRejectedJob() = runBlocking {
        val oldRejectedJob = job(
            id = "cvs-old",
            companyName = "CVS Health",
            jobName = "Senior Android Engineer",
            status = JobStatus.NO_OFFER
        )
        val activeAndroidJob = job(
            id = "cvs-active-android",
            companyName = "CVS Health",
            jobName = "Staff Software Development Engineer - Android",
            status = JobStatus.APPLIED
        )
        val activeIosJob = job(
            id = "cvs-active-ios",
            companyName = "CVS Health",
            jobName = "Staff Software Development Engineer - iOS",
            status = JobStatus.APPLIED
        )

        val repo = FakeJobRepository(listOf(oldRejectedJob, activeAndroidJob, activeIosJob))
        val settings = LocalSettings(InMemorySettings()).apply { isEmailSyncEnabled = true }
        val extractor = FakeJobExtractor { _, _, sender ->
            assertEquals("CVS Health Talent Acquisition <cvshealth@myworkday.com>", sender)
            Result.success(
                JobStatusUpdate(
                    companyName = "CVS Health®",
                    jobTitle = "R1109548 Staff Software Development Engineer – Android (Open)",
                    newStatus = JobStatus.NO_OFFER,
                    confidence = 0.95f
                )
            )
        }
        val emailService = FakeEmailSyncService(
            emails = listOf(
                EmailMessage(
                    id = "msg-cvs-1",
                    sender = "CVS Health Talent Acquisition <cvshealth@myworkday.com>",
                    subject = "Update on your application",
                    body = cvsEmailBody,
                    timestamp = 1_700_000_000_000L
                )
            )
        )

        val useCase = SyncJobStatusesFromEmailUseCase(
            emailSyncService = emailService,
            jobExtractor = extractor,
            jobRepository = repo,
            localSettings = settings,
            appConfig = FakeAppConfig(),
            authService = FakeAuthService(signedIn = true)
        )

        val result = useCase()

        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrNull())
        assertEquals(JobStatus.NO_OFFER, repo.getJobById("cvs-active-android")?.status)
        assertEquals(JobStatus.APPLIED, repo.getJobById("cvs-active-ios")?.status)
        assertTrue(settings.isEmailProcessed("msg-cvs-1"))
        assertEquals(1_700_000_000_000L, settings.lastEmailSyncTime)
    }

    @Test
    fun jr122209AnonymousRejection_matchesByNormalizedTitleWhenCompanyMissing() = runBlocking {
        val targetJob = job(
            id = "jr-job",
            companyName = "Acme Corp",
            jobName = "Software Development Engineer II",
            status = JobStatus.APPLIED
        )
        val unrelatedJob = job(
            id = "other-job",
            companyName = "DraftKings",
            jobName = "Lead Android Engineer",
            status = JobStatus.APPLIED
        )

        val repo = FakeJobRepository(listOf(targetJob, unrelatedJob))
        val settings = LocalSettings(InMemorySettings()).apply { isEmailSyncEnabled = true }
        val extractor = FakeJobExtractor { _, _, _ ->
            Result.success(
                JobStatusUpdate(
                    companyName = null,
                    jobTitle = "JR122209 - SW Development Engineer 2",
                    newStatus = JobStatus.NO_OFFER,
                    confidence = 0.92f
                )
            )
        }
        val emailService = FakeEmailSyncService(
            emails = listOf(
                EmailMessage(
                    id = "msg-jr-1",
                    sender = "no-reply@myworkday.com",
                    subject = "JR122209 - SW Development Engineer 2",
                    body = jr122209EmailBody,
                    timestamp = 1_700_000_100_000L
                )
            )
        )

        val useCase = SyncJobStatusesFromEmailUseCase(
            emailSyncService = emailService,
            jobExtractor = extractor,
            jobRepository = repo,
            localSettings = settings,
            appConfig = FakeAppConfig(),
            authService = FakeAuthService(signedIn = true)
        )

        val result = useCase()

        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrNull())
        assertEquals(JobStatus.NO_OFFER, repo.getJobById("jr-job")?.status)
        assertEquals(JobStatus.APPLIED, repo.getJobById("other-job")?.status)
    }

    @Test
    fun draftKingsRejection_stripsTalentAcquisitionSuffixAndUpdatesStatus() = runBlocking {
        val dkJob = job(
            id = "dk-1",
            companyName = "DraftKings",
            jobName = "Lead Android Engineer",
            status = JobStatus.INTERVIEW
        )
        val blankCompanyJob = job(
            id = "blank-1",
            companyName = "",
            jobName = "Unknown Role",
            status = JobStatus.APPLIED
        )

        val repo = FakeJobRepository(listOf(dkJob, blankCompanyJob))
        val settings = LocalSettings(InMemorySettings()).apply { isEmailSyncEnabled = true }
        val extractor = FakeJobExtractor { _, _, _ ->
            Result.success(
                JobStatusUpdate(
                    companyName = "DraftKings Talent Acquisition",
                    jobTitle = "Lead Android Engineer",
                    newStatus = JobStatus.NO_OFFER,
                    confidence = 0.96f
                )
            )
        }
        val emailService = FakeEmailSyncService(
            emails = listOf(
                EmailMessage(
                    id = "msg-dk-1",
                    sender = "DraftKings Talent Acquisition <careers@draftkings.com>",
                    subject = "Your application to DraftKings",
                    body = draftKingsEmailBody,
                    timestamp = 1_700_000_200_000L
                )
            )
        )

        val useCase = SyncJobStatusesFromEmailUseCase(
            emailSyncService = emailService,
            jobExtractor = extractor,
            jobRepository = repo,
            localSettings = settings,
            appConfig = FakeAppConfig(),
            authService = FakeAuthService(signedIn = true)
        )

        val result = useCase()

        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrNull())
        assertEquals(JobStatus.NO_OFFER, repo.getJobById("dk-1")?.status)
        assertEquals(JobStatus.APPLIED, repo.getJobById("blank-1")?.status)
    }

    @Test
    fun cloudFunctionFailure_doesNotMarkEmailProcessedOrAdvanceTimestamp() = runBlocking {
        val cvsJob = job(
            id = "cvs-1",
            companyName = "CVS Health",
            jobName = "Staff Software Development Engineer - Android",
            status = JobStatus.APPLIED
        )
        val repo = FakeJobRepository(listOf(cvsJob))
        val settings = LocalSettings(InMemorySettings()).apply {
            isEmailSyncEnabled = true
            lastEmailSyncTime = 1_600_000_000_000L
        }
        var shouldFail = true
        val extractor = FakeJobExtractor { _, _, _ ->
            if (shouldFail) {
                Result.failure(Exception("Temporary network error"))
            } else {
                Result.success(
                    JobStatusUpdate(
                        companyName = "CVS Health",
                        jobTitle = "Staff Software Development Engineer - Android",
                        newStatus = JobStatus.NO_OFFER,
                        confidence = 0.95f
                    )
                )
            }
        }
        val emailService = FakeEmailSyncService(
            emails = listOf(
                EmailMessage(
                    id = "msg-retry-1",
                    sender = "CVS Health <cvshealth@myworkday.com>",
                    subject = "Application Update",
                    body = cvsEmailBody,
                    timestamp = 1_700_000_300_000L
                )
            )
        )

        val useCase = SyncJobStatusesFromEmailUseCase(
            emailSyncService = emailService,
            jobExtractor = extractor,
            jobRepository = repo,
            localSettings = settings,
            appConfig = FakeAppConfig(),
            authService = FakeAuthService(signedIn = true)
        )

        // First attempt fails transiently
        val firstResult = useCase()
        assertTrue(firstResult.isFailure)
        assertFalse(settings.isEmailProcessed("msg-retry-1"))
        assertEquals(1_600_000_000_000L, settings.lastEmailSyncTime)
        assertEquals(JobStatus.APPLIED, repo.getJobById("cvs-1")?.status)

        // Second attempt succeeds and updates the job
        shouldFail = false
        val secondResult = useCase()
        assertTrue(secondResult.isSuccess)
        assertEquals(1, secondResult.getOrNull())
        assertTrue(settings.isEmailProcessed("msg-retry-1"))
        assertEquals(1_700_000_300_000L, settings.lastEmailSyncTime)
        assertEquals(JobStatus.NO_OFFER, repo.getJobById("cvs-1")?.status)
    }

    @Test
    fun chronologicalBatchEmails_applyInterviewThenRejectionInOrder() = runBlocking {
        val dkJob = job(
            id = "dk-batch",
            companyName = "DraftKings",
            jobName = "Lead Android Engineer",
            status = JobStatus.APPLIED
        )
        val repo = FakeJobRepository(listOf(dkJob))
        val settings = LocalSettings(InMemorySettings()).apply { isEmailSyncEnabled = true }
        val extractor = FakeJobExtractor { body, _, _ ->
            if (body.contains("interview")) {
                Result.success(
                    JobStatusUpdate("DraftKings", "Lead Android Engineer", JobStatus.INTERVIEW, 0.9f)
                )
            } else {
                Result.success(
                    JobStatusUpdate("DraftKings", "Lead Android Engineer", JobStatus.NO_OFFER, 0.95f)
                )
            }
        }
        // Intentionally returned newest-first to verify chronological sorting
        val emailService = FakeEmailSyncService(
            emails = listOf(
                EmailMessage(
                    id = "msg-2-reject",
                    sender = "careers@draftkings.com",
                    subject = "Update",
                    body = draftKingsEmailBody,
                    timestamp = 2_000_000L
                ),
                EmailMessage(
                    id = "msg-1-interview",
                    sender = "careers@draftkings.com",
                    subject = "Interview Invitation",
                    body = "We would like to invite you to an interview.",
                    timestamp = 1_000_000L
                )
            )
        )

        val useCase = SyncJobStatusesFromEmailUseCase(
            emailSyncService = emailService,
            jobExtractor = extractor,
            jobRepository = repo,
            localSettings = settings,
            appConfig = FakeAppConfig(),
            authService = FakeAuthService(signedIn = true)
        )

        val result = useCase()

        assertTrue(result.isSuccess)
        assertEquals(2, result.getOrNull())
        assertEquals(JobStatus.NO_OFFER, repo.getJobById("dk-batch")?.status)
    }

    @Test
    fun signedOutUser_returnsFailureWithoutFetchingEmails() = runBlocking {
        var fetchCalled = false
        val emailService = object : EmailSyncService {
            override suspend fun hasPermission(provider: EmailProvider): Boolean = true
            override suspend fun fetchNewEmails(
                provider: EmailProvider,
                sinceTimestamp: Long,
                activeCompanyNames: List<String>
            ): Result<List<EmailMessage>> {
                fetchCalled = true
                return Result.success(emptyList())
            }
        }
        val settings = LocalSettings(InMemorySettings()).apply { isEmailSyncEnabled = true }

        val useCase = SyncJobStatusesFromEmailUseCase(
            emailSyncService = emailService,
            jobExtractor = FakeJobExtractor { _, _, _ -> Result.success(null) },
            jobRepository = FakeJobRepository(listOf(job("1", "CVS Health", "Android", JobStatus.APPLIED))),
            localSettings = settings,
            appConfig = FakeAppConfig(),
            authService = FakeAuthService(signedIn = false)
        )

        val result = useCase()

        assertTrue(result.isFailure)
        assertFalse(fetchCalled)
    }

    @Test
    fun cvsMicrosoftBookingsConfirmation_updatesStatusInterviewDateAndSchedulesReminder() = runBlocking {
        val cvsJob = job(
            id = "cvs-interview-1",
            companyName = "CVS Health",
            jobName = "Staff Software Development Engineer - Android",
            status = JobStatus.APPLIED
        )
        val repo = FakeJobRepository(listOf(cvsJob))
        val settings = LocalSettings(InMemorySettings()).apply { isEmailSyncEnabled = true }
        val notifications = FakeNotificationService()
        val emailService = FakeEmailSyncService(
            emails = listOf(
                EmailMessage(
                    id = "msg-cvs-booking",
                    sender = "CVS Job Inquiry - Stewart Campbell <CVSJobInquiryStewartCampbell@bookings.cvshealth.com>",
                    subject = "Confirmed: CVS Intro & Job Inquiry",
                    body = "Hi Pascal Adjaero Your Booking is confirmed. Service Name: CVS Intro & Job Inquiry. " +
                        "With: Campbell, Stewart. When: Tuesday, December 8, 2026 10:00 AM - 10:30 AM (UTC-05:00) " +
                        "Eastern Time (US & Canada). Location: MS Teams. Powered by Microsoft Bookings",
                    timestamp = 1_796_659_620_000L
                )
            )
        )
        val extractor = FakeJobExtractor { _, _, _ ->
            Result.success(
                JobStatusUpdate(
                    companyName = "CVS Job Inquiry",
                    jobTitle = null,
                    newStatus = JobStatus.INTERVIEW,
                    confidence = 0.94f,
                    interviewDateIso = "2026-12-08T15:00:00Z"
                )
            )
        }

        val useCase = SyncJobStatusesFromEmailUseCase(
            emailSyncService = emailService,
            jobExtractor = extractor,
            jobRepository = repo,
            localSettings = settings,
            appConfig = FakeAppConfig(),
            authService = FakeAuthService(signedIn = true),
            notificationService = notifications
        )

        val result = useCase()

        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrNull())
        assertEquals(listOf("CVS Health"), emailService.lastActiveCompanies)
        val updated = repo.getJobById("cvs-interview-1")
        assertEquals(JobStatus.INTERVIEW, updated?.status)
        assertEquals(kotlin.time.Instant.parse("2026-12-08T15:00:00Z"), updated?.interviewDate)
        assertEquals(1, notifications.scheduledReminders.size)
        assertEquals("cvs-interview-1", notifications.scheduledReminders.first().id)
    }

    @Test
    fun teamsInviteAfterInitialInterviewEmail_populatesInterviewDateOnExistingInterviewJob() = runBlocking {
        val cvsJob = job(
            id = "cvs-interview-2",
            companyName = "CVS Health",
            jobName = "Staff Software Development Engineer - Android",
            status = JobStatus.INTERVIEW
        )
        val repo = FakeJobRepository(listOf(cvsJob))
        val settings = LocalSettings(InMemorySettings()).apply { isEmailSyncEnabled = true }
        val notifications = FakeNotificationService()
        val emailService = FakeEmailSyncService(
            emails = listOf(
                EmailMessage(
                    id = "msg-cvs-teams",
                    sender = "CVS Job Inquiry - Stewart Campbell <CVSJobInquiryStewartCampbell@bookings.cvshealth.com>",
                    subject = "CVS Intro & Job Inquiry - Pascal Adjaero",
                    body = "Microsoft Teams meeting\n" +
                        "Calendar Invite Details: Event: CVS Intro & Job Inquiry | DTSTART:20261208T150000Z",
                    timestamp = 1_796_659_630_000L
                )
            )
        )
        val extractor = FakeJobExtractor { _, _, _ ->
            Result.success(
                JobStatusUpdate(
                    companyName = "CVS Health",
                    jobTitle = null,
                    newStatus = JobStatus.INTERVIEW,
                    confidence = 0.91f,
                    interviewDateIso = "2026-12-08T15:00:00Z"
                )
            )
        }

        val useCase = SyncJobStatusesFromEmailUseCase(
            emailSyncService = emailService,
            jobExtractor = extractor,
            jobRepository = repo,
            localSettings = settings,
            appConfig = FakeAppConfig(),
            authService = FakeAuthService(signedIn = true),
            notificationService = notifications
        )

        val result = useCase()

        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrNull())
        val updated = repo.getJobById("cvs-interview-2")
        assertEquals(JobStatus.INTERVIEW, updated?.status)
        assertEquals(kotlin.time.Instant.parse("2026-12-08T15:00:00Z"), updated?.interviewDate)
        assertEquals(1, notifications.scheduledReminders.size)
    }

    @Test
    fun jobOfferEmail_transitionsInterviewToOfferAndBlocksLaterRegression() = runBlocking {
        val dkJob = job(
            id = "dk-offer",
            companyName = "DraftKings",
            jobName = "Lead Android Engineer",
            status = JobStatus.INTERVIEW
        )
        val repo = FakeJobRepository(listOf(dkJob))
        val settings = LocalSettings(InMemorySettings()).apply { isEmailSyncEnabled = true }
        val emailService = FakeEmailSyncService(
            emails = listOf(
                EmailMessage(
                    id = "msg-offer-1",
                    sender = "DocuSign <dse@docusign.net>",
                    subject = "Complete with DocuSign: Employment Agreement",
                    body = "Congratulations Pascal! DraftKings is thrilled to extend an offer " +
                        "for the Lead Android Engineer position. Please review and sign your offer letter.",
                    timestamp = 1_796_700_000_000L
                ),
                EmailMessage(
                    id = "msg-noise-after-offer",
                    sender = "careers@draftkings.com",
                    subject = "Update on your application",
                    body = "We will not be moving forward with another role.",
                    timestamp = 1_796_700_100_000L
                )
            )
        )
        val extractor = FakeJobExtractor { body, _, _ ->
            if (body.contains("extend an offer")) {
                Result.success(
                    JobStatusUpdate(
                        companyName = "DraftKings",
                        jobTitle = "Lead Android Engineer",
                        newStatus = JobStatus.OFFER,
                        confidence = 0.97f
                    )
                )
            } else {
                Result.success(
                    JobStatusUpdate(
                        companyName = "DraftKings",
                        jobTitle = null,
                        newStatus = JobStatus.NO_OFFER,
                        confidence = 0.90f
                    )
                )
            }
        }

        val useCase = SyncJobStatusesFromEmailUseCase(
            emailSyncService = emailService,
            jobExtractor = extractor,
            jobRepository = repo,
            localSettings = settings,
            appConfig = FakeAppConfig(),
            authService = FakeAuthService(signedIn = true)
        )

        val result = useCase()

        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrNull())
        assertEquals(JobStatus.OFFER, repo.getJobById("dk-offer")?.status)
    }

    private fun job(id: String, companyName: String, jobName: String, status: JobStatus) = JobApplication(
        id = id,
        jobName = jobName,
        companyName = companyName,
        description = "",
        jobType = JobType.REMOTE,
        compensationAmount = null,
        status = status
    )

    private class FakeAppConfig : AppConfig {
        override val featureAiImport = true
        override val featureGoogleDriveBackup = true
        override val featureSummary = true
        override val featureBiometrics = true
        override val featureExport = true
        override val featureEmailSync = true
        override val googleWebClientId = "test-client-id"
        override val isDebug = true
        override val isFirebaseTestLab = false
        override val appVersion = "1.0.0-test"
    }

    private class FakeAuthService(private val signedIn: Boolean) : AuthService {
        override val currentUser: Flow<User?> = emptyFlow()
        override suspend fun signUp(email: String, password: String, name: String) = Result.success(Unit)
        override suspend fun signIn(email: String, password: String) = Result.success(Unit)
        override suspend fun signInWithGoogle(idToken: String) = Result.success(Unit)
        override suspend fun signInWithApple(idToken: String, rawNonce: String) = Result.success(Unit)
        override suspend fun sendPasswordResetEmail(email: String) = Result.success(Unit)
        override suspend fun deleteAccount() = Result.success(Unit)
        override suspend fun signOut() {}
        override fun isUserSignedIn(): Boolean = signedIn
        override suspend fun requestEmailScope(provider: EmailProvider, context: Any?) = Result.success(Unit)
    }

    private class FakeEmailSyncService(private val emails: List<EmailMessage>, private val permitted: Boolean = true) :
        EmailSyncService {
        var lastActiveCompanies: List<String> = emptyList()
            private set

        override suspend fun hasPermission(provider: EmailProvider): Boolean = permitted
        override suspend fun fetchNewEmails(
            provider: EmailProvider,
            sinceTimestamp: Long,
            activeCompanyNames: List<String>
        ): Result<List<EmailMessage>> {
            lastActiveCompanies = activeCompanyNames
            return Result.success(emails)
        }
    }

    private class FakeNotificationService :
        com.pamneuroncraft.jobapplicationtracker.domain.repository.NotificationService {
        val scheduledReminders = mutableListOf<JobApplication>()
        override fun scheduleInterviewReminder(job: JobApplication) {
            scheduledReminders.add(job)
        }
        override fun showNotification(title: String, body: String) {}
    }

    private class FakeJobExtractor(private val handler: suspend (String, String, String) -> Result<JobStatusUpdate?>) :
        JobExtractor {
        override suspend fun extractFromUrl(url: String) = ExtractedJob()
        override suspend fun extractStatusUpdate(
            emailBody: String,
            subject: String,
            sender: String
        ): Result<JobStatusUpdate?> = handler(emailBody, subject, sender)
    }

    private class FakeJobRepository(initialJobs: List<JobApplication>) : JobRepository {
        private val jobsFlow = MutableStateFlow(initialJobs)

        override fun getAllJobs(): Flow<List<JobApplication>> = jobsFlow
        override fun getAllJobsPaged(): Flow<PagingData<JobApplication>> = emptyFlow()
        override fun searchJobs(query: String): Flow<List<JobApplication>> = jobsFlow
        override fun searchJobsPaged(query: String): Flow<PagingData<JobApplication>> = emptyFlow()
        override suspend fun getJobById(id: String): JobApplication? = jobsFlow.value.find { it.id == id }
        override suspend fun insertJob(job: JobApplication) {
            jobsFlow.value = jobsFlow.value + job
        }
        override suspend fun updateJob(job: JobApplication) {
            jobsFlow.value = jobsFlow.value.map { if (it.id == job.id) job else it }
        }
        override suspend fun deleteJob(job: JobApplication) {
            jobsFlow.value = jobsFlow.value.filterNot { it.id == job.id }
        }
        override suspend fun deleteAllJobs() {
            jobsFlow.value = emptyList()
        }
        override suspend fun getUnsyncedJobs(userId: String): List<JobApplication> = emptyList()
        override suspend fun markAsSynced(jobIds: List<String>, timestamp: Long) {}
        override suspend fun cleanupDeletedJobs(userId: String) {}
        override suspend fun upsertJobFromRemote(job: JobApplication) {}
        override suspend fun updateJobsUserId(userId: String) {}
    }

    private class InMemorySettings : Settings {
        private val map = mutableMapOf<String, Any>()
        override val keys: Set<String> get() = map.keys
        override val size: Int get() = map.size
        override fun clear() = map.clear()
        override fun remove(key: String) {
            map.remove(key)
        }
        override fun hasKey(key: String): Boolean = map.containsKey(key)
        override fun putInt(key: String, value: Int) {
            map[key] = value
        }
        override fun getInt(key: String, defaultValue: Int): Int = map[key] as? Int ?: defaultValue
        override fun getIntOrNull(key: String): Int? = map[key] as? Int
        override fun putLong(key: String, value: Long) {
            map[key] = value
        }
        override fun getLong(key: String, defaultValue: Long): Long = map[key] as? Long ?: defaultValue
        override fun getLongOrNull(key: String): Long? = map[key] as? Long
        override fun putString(key: String, value: String) {
            map[key] = value
        }
        override fun getString(key: String, defaultValue: String): String = map[key] as? String ?: defaultValue
        override fun getStringOrNull(key: String): String? = map[key] as? String
        override fun putFloat(key: String, value: Float) {
            map[key] = value
        }
        override fun getFloat(key: String, defaultValue: Float): Float = map[key] as? Float ?: defaultValue
        override fun getFloatOrNull(key: String): Float? = map[key] as? Float
        override fun putDouble(key: String, value: Double) {
            map[key] = value
        }
        override fun getDouble(key: String, defaultValue: Double): Double = map[key] as? Double ?: defaultValue
        override fun getDoubleOrNull(key: String): Double? = map[key] as? Double
        override fun putBoolean(key: String, value: Boolean) {
            map[key] = value
        }
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean = map[key] as? Boolean ?: defaultValue
        override fun getBooleanOrNull(key: String): Boolean? = map[key] as? Boolean
    }
}
