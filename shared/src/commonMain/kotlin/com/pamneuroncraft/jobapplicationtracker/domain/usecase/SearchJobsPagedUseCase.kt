package com.pamneuroncraft.jobapplicationtracker.domain.usecase

import androidx.paging.PagingData
import com.pamneuroncraft.jobapplicationtracker.domain.model.JobApplication
import com.pamneuroncraft.jobapplicationtracker.domain.repository.JobRepository
import kotlinx.coroutines.flow.Flow

class SearchJobsPagedUseCase(private val repository: JobRepository) {
    operator fun invoke(query: String): Flow<PagingData<JobApplication>> = repository.searchJobsPaged(query)
}
