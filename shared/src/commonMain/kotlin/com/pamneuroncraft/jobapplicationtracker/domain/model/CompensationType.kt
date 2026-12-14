package com.pamneuroncraft.jobapplicationtracker.domain.model

import com.pamneuroncraft.jobapplicationtracker.shared.*
import kotlinx.serialization.Serializable

@Serializable
enum class CompensationType {
    HOURLY,
    ANNUAL;

    val labelRes get() = when (this) {
        HOURLY -> Res.string.compensation_hourly
        ANNUAL -> Res.string.compensation_annual
    }
}
