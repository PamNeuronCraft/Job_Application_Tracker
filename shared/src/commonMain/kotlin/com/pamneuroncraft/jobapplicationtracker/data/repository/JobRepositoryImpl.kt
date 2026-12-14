package com.pamneuroncraft.jobapplicationtracker.data.repository

import androidx.paging.*
import com.pamneuroncraft.jobapplicationtracker.data.local.JobDao
import com.pamneuroncraft.jobapplicationtracker.data.local.entity.JobApplicationEntity
import com.pamneuroncraft.jobapplicationtracker.domain.model.JobApplication
import com.pamneuroncraft.jobapplicationtracker.domain.repository.AuthService
import com.pamneuroncraft.jobapplicationtracker.domain.repository.JobRepository
import com.pamneuroncraft.jobapplicationtracker.domain.repository.SyncManager
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map

class JobRepositoryImpl(
    private val dao: JobDao,
    private val authService: AuthService,
    private val syncManager: SyncManager
) : JobRepository {

    override fun getAllJobs(): Flow<List<JobApplication>> = dao.getAllJobs().map { entities ->
        entities.map { it.toDomainModel() }
    }

    override fun getAllJobsPaged(): Flow<PagingData<JobApplication>> = Pager(
        config = PagingConfig(pageSize = 20),
        pagingSourceFactory = { dao.getAllJobsPaged() }
    ).flow.map { pagingData ->
        pagingData.map { it.toDomainModel() }
    }

    override fun searchJobs(query: String): Flow<List<JobApplication>> = dao.searchJobs(query).map { entities ->
        entities.map { it.toDomainModel() }
    }

    override fun searchJobsPaged(query: String): Flow<PagingData<JobApplication>> = Pager(
        config = PagingConfig(pageSize = 20),
        pagingSourceFactory = { dao.searchJobsPaged(query) }
    ).flow.map { pagingData ->
        pagingData.map { it.toDomainModel() }
    }

    override suspend fun getJobById(id: String): JobApplication? = dao.getJobById(id)?.toDomainModel()

    override suspend fun insertJob(job: JobApplication) {
        val currentUserId = authService.currentUser.firstOrNull()?.uid
        val jobToInsert = job.copy(
            userId = job.userId ?: currentUserId,
            updatedAt = Clock.System.now()
        )
        dao.insertJob(JobApplicationEntity.fromDomainModel(jobToInsert))
        syncManager.triggerSync()
    }

    override suspend fun updateJob(job: JobApplication) {
        val currentUserId = authService.currentUser.firstOrNull()?.uid
        val existingJob = dao.getJobByIdIncludingDeleted(job.id)

        val jobToUpdate = job.copy(
            userId = job.userId ?: existingJob?.userId ?: currentUserId,
            dateAdded = existingJob?.dateAdded?.let { Instant.fromEpochMilliseconds(it) } ?: job.dateAdded,
            updatedAt = Clock.System.now()
        )
        dao.updateJob(JobApplicationEntity.fromDomainModel(jobToUpdate))
        syncManager.triggerSync()
    }

    override suspend fun deleteJob(job: JobApplication) {
        dao.softDeleteJob(job.id, Clock.System.now().toEpochMilliseconds())
        syncManager.triggerSync()
    }

    override suspend fun deleteAllJobs() {
        dao.deleteAllJobs()
        syncManager.triggerSync()
    }

    override suspend fun getUnsyncedJobs(userId: String): List<JobApplication> = dao.getUnsyncedJobs(userId).map {
        it.toDomainModel()
    }

    override suspend fun markAsSynced(jobIds: List<String>, timestamp: Long) {
        dao.markAsSynced(jobIds, timestamp)
    }

    override suspend fun cleanupDeletedJobs(userId: String) {
        dao.cleanupDeletedJobs(userId)
    }

    override suspend fun upsertJobFromRemote(job: JobApplication) {
        val localJob = dao.getJobByIdIncludingDeleted(job.id)
        if (localJob == null || job.updatedAt > Instant.fromEpochMilliseconds(localJob.updatedAt)) {
            val jobToUpsert = if (job.lastSyncedAt == null) {
                job.copy(lastSyncedAt = Clock.System.now())
            } else {
                job
            }
            dao.insertJob(JobApplicationEntity.fromDomainModel(jobToUpsert))
        }
    }

    override suspend fun updateJobsUserId(userId: String) {
        dao.updateJobsUserId(userId)
    }
}
