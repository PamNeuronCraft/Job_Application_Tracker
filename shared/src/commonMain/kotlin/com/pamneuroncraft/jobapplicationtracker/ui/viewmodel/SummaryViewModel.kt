package com.pamneuroncraft.jobapplicationtracker.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pamneuroncraft.jobapplicationtracker.data.local.LocalSettings
import com.pamneuroncraft.jobapplicationtracker.domain.model.AppCurrency
import com.pamneuroncraft.jobapplicationtracker.domain.model.JobAnalytics
import com.pamneuroncraft.jobapplicationtracker.domain.usecase.GetJobAnalyticsUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class SummaryViewModel(
    private val getJobAnalyticsUseCase: GetJobAnalyticsUseCase,
    private val localSettings: LocalSettings
) : ViewModel() {

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _refreshTrigger = MutableStateFlow(0)

    val analytics: StateFlow<JobAnalytics?> = _refreshTrigger
        .flatMapLatest { getJobAnalyticsUseCase() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val preferredCurrency: StateFlow<AppCurrency> = localSettings.preferredCurrencyFlow

    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            _refreshTrigger.value++
            delay(400)
            _isRefreshing.value = false
        }
    }
}
