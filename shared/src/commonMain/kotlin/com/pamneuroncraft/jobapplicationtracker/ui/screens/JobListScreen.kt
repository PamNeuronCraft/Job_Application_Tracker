package com.pamneuroncraft.jobapplicationtracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.paging.*
import androidx.paging.compose.*
import com.pamneuroncraft.jobapplicationtracker.*
import com.pamneuroncraft.jobapplicationtracker.domain.model.CompensationType
import com.pamneuroncraft.jobapplicationtracker.domain.model.JobApplication
import com.pamneuroncraft.jobapplicationtracker.domain.model.JobStatus
import com.pamneuroncraft.jobapplicationtracker.domain.model.JobType
import com.pamneuroncraft.jobapplicationtracker.domain.repository.BillingManager
import com.pamneuroncraft.jobapplicationtracker.shared.*
import com.pamneuroncraft.jobapplicationtracker.ui.components.AdBanner
import com.pamneuroncraft.jobapplicationtracker.ui.components.EmptyState
import com.pamneuroncraft.jobapplicationtracker.ui.components.PaidFeatureDialog
import com.pamneuroncraft.jobapplicationtracker.ui.components.PremiumBadge
import com.pamneuroncraft.jobapplicationtracker.ui.navigation.JobAddEditKey
import com.pamneuroncraft.jobapplicationtracker.ui.theme.JobApplicationTrackerTheme
import com.pamneuroncraft.jobapplicationtracker.ui.theme.getJobStatusColor
import com.pamneuroncraft.jobapplicationtracker.ui.util.DateFormatter
import com.pamneuroncraft.jobapplicationtracker.ui.viewmodel.ImportViewModel
import com.pamneuroncraft.jobapplicationtracker.ui.viewmodel.JobListViewModel
import com.pamneuroncraft.jobapplicationtracker.util.rememberInAppReviewManager
import kotlinx.coroutines.flow.flow
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

enum class PaidFeatureType(val titleRes: StringResource, val messageRes: StringResource) {
    SUMMARY(
        Res.string.paid_feature_summary_title,
        Res.string.paid_feature_summary_message
    ),
    AI_IMPORT(
        Res.string.paid_feature_ai_import_title,
        Res.string.paid_feature_ai_import_message
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobListScreen(
    onAddJob: (JobAddEditKey) -> Unit,
    onJobClick: (String) -> Unit,
    onSummaryClick: () -> Unit,
    selectedJobId: String? = null,
    showPremiumShareRationale: Boolean = false,
    viewModel: JobListViewModel = koinViewModel(),
    importViewModel: ImportViewModel = koinViewModel(),
    appConfig: AppConfig = koinInject(),
    billingManager: BillingManager = koinInject()
) {
    val pagedJobs = viewModel.pagedJobs.collectAsLazyPagingItems()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val isPremium by billingManager.isPremium.collectAsState()
    val reviewManager = rememberInAppReviewManager()

    LaunchedEffect(Unit) {
        viewModel.shouldRequestReview.collect {
            reviewManager.requestReview()
        }
    }

    var showAddOptions by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var paidFeatureToShow by remember {
        mutableStateOf(if (showPremiumShareRationale) PaidFeatureType.AI_IMPORT else null)
    }

    JobListContent(
        jobs = pagedJobs,
        searchQuery = searchQuery,
        isRefreshing = isRefreshing,
        onRefresh = { viewModel.onRefresh() },
        onSearchQueryChange = { viewModel.onSearchQueryChange(it) },
        onAddJob = { showAddOptions = true },
        onJobClick = onJobClick,
        selectedJobId = selectedJobId,
        onDeleteJob = { viewModel.onDeleteJob(it) },
        showAds = !isPremium
    )

    paidFeatureToShow?.let { feature ->
        PaidFeatureDialog(
            onDismiss = { paidFeatureToShow = null },
            title = stringResource(feature.titleRes),
            message = stringResource(feature.messageRes)
        )
    }

    if (showAddOptions) {
        ModalBottomSheet(
            onDismissRequest = { showAddOptions = false }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .padding(bottom = 32.dp)
            ) {
                Text(
                    text = stringResource(Res.string.add_new_application),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 16.dp)
                )
                ListItem(
                    headlineContent = { Text(stringResource(Res.string.manual_entry)) },
                    leadingContent = { Icon(Icons.Default.EditNote, contentDescription = null) },
                    modifier = Modifier.clickable {
                        showAddOptions = false
                        onAddJob(JobAddEditKey())
                    }
                )
                ListItem(
                    headlineContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(Res.string.import_from_url_ai))
                            if (!isPremium) {
                                PremiumBadge(modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    },
                    leadingContent = { Icon(Icons.Default.Link, contentDescription = null) },
                    modifier = Modifier.clickable {
                        showAddOptions = false
                        if (appConfig.featureAiImport) {
                            showImportDialog = true
                        } else {
                            paidFeatureToShow = PaidFeatureType.AI_IMPORT
                        }
                    }
                )
            }
        }
    }

    if (showImportDialog) {
        ImportFromUrlDialog(
            viewModel = importViewModel,
            onDismiss = {
                showImportDialog = false
                importViewModel.resetState()
            },
            onImportSuccess = { extractedJob ->
                println("JobListScreen: Import success, navigating with: $extractedJob")
                showImportDialog = false
                importViewModel.resetState()
                onAddJob(
                    JobAddEditKey(
                        prefilledJobName = extractedJob.jobName,
                        prefilledCompanyName = extractedJob.companyName,
                        prefilledDescription = extractedJob.description,
                        prefilledCompensation = extractedJob.compensation
                    )
                )
            },
            onProceedManually = {
                showImportDialog = false
                importViewModel.resetState()
                onAddJob(JobAddEditKey())
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportFromUrlDialog(
    viewModel: ImportViewModel,
    onDismiss: () -> Unit,
    onImportSuccess: (com.pamneuroncraft.jobapplicationtracker.domain.repository.ExtractedJob) -> Unit,
    onProceedManually: () -> Unit
) {
    val state by viewModel.importState
    var url by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.import_from_url)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (state is ImportViewModel.ImportState.Idle) {
                    Text(stringResource(Res.string.import_from_url_description))
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text(stringResource(Res.string.job_url)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }

                if (state is ImportViewModel.ImportState.Loading) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(stringResource(Res.string.extracting_job_details))
                    }
                }

                if (state is ImportViewModel.ImportState.Error) {
                    Text(
                        text = (state as ImportViewModel.ImportState.Error).message,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(stringResource(Res.string.try_manual_entry))
                }
            }
        },
        confirmButton = {
            when (state) {
                is ImportViewModel.ImportState.Idle -> {
                    Button(
                        onClick = { viewModel.extractJob(url) },
                        enabled = url.isNotBlank()
                    ) {
                        Text(stringResource(Res.string.extract))
                    }
                }

                is ImportViewModel.ImportState.Error -> {
                    Button(onClick = onProceedManually) {
                        Text(stringResource(Res.string.enter_manually))
                    }
                }

                is ImportViewModel.ImportState.Success -> {
                    LaunchedEffect(state) {
                        onImportSuccess((state as ImportViewModel.ImportState.Success).job)
                    }
                }

                else -> {}
            }
        },
        dismissButton = {
            if (state !is ImportViewModel.ImportState.Loading) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobListContent(
    jobs: LazyPagingItems<JobApplication>,
    searchQuery: String,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onAddJob: () -> Unit,
    onJobClick: (String) -> Unit,
    selectedJobId: String? = null,
    onDeleteJob: (JobApplication) -> Unit,
    showAds: Boolean
) {
    val isListEmpty = jobs.loadState.refresh is LoadState.NotLoading && jobs.itemCount == 0

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(Res.string.job_applications)) }
            )
        },
        floatingActionButton = {
            if (!isListEmpty) {
                FloatingActionButton(onClick = onAddJob) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(Res.string.add_job))
                }
            }
        },
        bottomBar = {
            if (showAds) {
                AdBanner(modifier = Modifier.fillMaxWidth())
            }
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    placeholder = { Text(stringResource(Res.string.search_jobs)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(Icons.Default.Clear, contentDescription = stringResource(Res.string.clear_search))
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )

                Box(modifier = Modifier.weight(1f)) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(
                            count = jobs.itemCount,
                            key = jobs.itemKey { it.id }
                        ) { index ->
                            val job = jobs[index]
                            if (job != null) {
                                JobItem(
                                    job = job,
                                    isSelected = job.id == selectedJobId,
                                    onDelete = { onDeleteJob(job) },
                                    onClick = { onJobClick(job.id) }
                                )
                            }
                        }

                        when (val state = jobs.loadState.append) {
                            is LoadState.Loading -> {
                                item {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                    }
                                }
                            }

                            is LoadState.Error -> {
                                item {
                                    Text(
                                        text = stringResource(Res.string.error_loading_more, state.error.message ?: ""),
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            }

                            else -> {}
                        }
                    }

                    if (jobs.loadState.refresh is LoadState.Loading && jobs.itemCount == 0) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    if (jobs.loadState.refresh is LoadState.NotLoading && jobs.itemCount == 0) {
                        EmptyState(
                            imageVector = Icons.Default.WorkOutline,
                            title = stringResource(Res.string.empty_jobs_title),
                            description = stringResource(Res.string.empty_jobs_desc),
                            actionButtonText = stringResource(Res.string.add_job),
                            onActionClick = onAddJob
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobItem(job: JobApplication, isSelected: Boolean = false, onDelete: () -> Unit, onClick: () -> Unit) {
    val swipeState = rememberSwipeToDismissBoxState()

    SwipeToDismissBox(
        state = swipeState,
        onDismiss = {
            if (it != SwipeToDismissBoxValue.Settled) {
                onDelete()
            }
        },
        backgroundContent = {
            val color = when (swipeState.dismissDirection) {
                SwipeToDismissBoxValue.StartToEnd -> Color.Red.copy(alpha = 0.5f)
                SwipeToDismissBoxValue.EndToStart -> Color.Red.copy(alpha = 0.5f)
                else -> Color.Transparent
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(color)
                    .padding(horizontal = 20.dp),
                contentAlignment = if (swipeState.dismissDirection == SwipeToDismissBoxValue.StartToEnd) {
                    Alignment.CenterStart
                } else {
                    Alignment.CenterEnd
                }
            ) {
                Icon(Icons.Default.Delete, contentDescription = stringResource(Res.string.delete), tint = Color.White)
            }
        },
        content = {
            val containerColor = getJobStatusColor(job.status, isSystemInDarkTheme())
            val borderColor = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent

            Card(
                onClick = onClick,
                modifier = Modifier.fillMaxWidth(),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                border = if (isSelected) androidx.compose.foundation.BorderStroke(2.dp, borderColor) else null,
                colors = CardDefaults.cardColors(
                    containerColor = containerColor,
                    contentColor = contentColorFor(containerColor)
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = job.jobName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (job.companyName.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = job.companyName,
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalContentColor.current.copy(alpha = 0.8f)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = DateFormatter.format(job.dateAdded, "MMM dd, yyyy"),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalContentColor.current.copy(alpha = 0.6f)
                    )
                }
            }
        }
    )
}

@Preview
@Composable
fun JobListScreenPreview() {
    val jobs = flow {
        emit(
            PagingData.from(
                listOf(
                    JobApplication(
                        id = "1",
                        jobName = "Android Developer",
                        companyName = "Google",
                        description = "",
                        jobType = JobType.REMOTE,
                        compensationAmount = 150000.0,
                        compensationType = CompensationType.ANNUAL,
                        status = JobStatus.APPLIED
                    ),
                    JobApplication(
                        id = "2",
                        jobName = "Kotlin Engineer",
                        companyName = "JetBrains",
                        description = "",
                        jobType = JobType.HYBRID,
                        compensationAmount = 140000.0,
                        compensationType = CompensationType.ANNUAL,
                        status = JobStatus.INTERVIEW
                    )
                )
            )
        )
    }.collectAsLazyPagingItems()

    JobApplicationTrackerTheme {
        JobListContent(
            jobs = jobs,
            searchQuery = "",
            isRefreshing = false,
            onRefresh = {},
            onSearchQueryChange = {},
            onAddJob = {},
            onJobClick = {},
            onDeleteJob = {},
            showAds = false
        )
    }
}
