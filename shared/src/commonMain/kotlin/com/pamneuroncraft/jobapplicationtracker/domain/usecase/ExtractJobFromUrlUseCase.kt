package com.pamneuroncraft.jobapplicationtracker.domain.usecase

import com.pamneuroncraft.jobapplicationtracker.domain.repository.ExtractedJob
import com.pamneuroncraft.jobapplicationtracker.domain.repository.JobExtractor

class ExtractJobFromUrlUseCase(private val extractor: JobExtractor) {
    suspend operator fun invoke(url: String): ExtractedJob = extractor.extractFromUrl(url)
}
