package com.pamneuroncraft.jobapplicationtracker

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.pamneuroncraft.jobapplicationtracker.data.local.LocalSettings
import com.pamneuroncraft.jobapplicationtracker.domain.repository.AuthService
import com.pamneuroncraft.jobapplicationtracker.domain.repository.BillingManager
import com.pamneuroncraft.jobapplicationtracker.domain.repository.SyncManager
import com.pamneuroncraft.jobapplicationtracker.shared.Res
import com.pamneuroncraft.jobapplicationtracker.shared.paid_feature_summary_message
import com.pamneuroncraft.jobapplicationtracker.shared.paid_feature_summary_title
import com.pamneuroncraft.jobapplicationtracker.ui.components.PaidFeatureDialog
import com.pamneuroncraft.jobapplicationtracker.ui.navigation.JobAddEditKey
import com.pamneuroncraft.jobapplicationtracker.ui.navigation.JobDetailKey
import com.pamneuroncraft.jobapplicationtracker.ui.navigation.JobListKey
import com.pamneuroncraft.jobapplicationtracker.ui.navigation.OnboardingKey
import com.pamneuroncraft.jobapplicationtracker.ui.navigation.ProfileKey
import com.pamneuroncraft.jobapplicationtracker.ui.navigation.SettingsKey
import com.pamneuroncraft.jobapplicationtracker.ui.navigation.SubscriptionKey
import com.pamneuroncraft.jobapplicationtracker.ui.navigation.SummaryKey
import com.pamneuroncraft.jobapplicationtracker.ui.screens.AdaptiveJobsScreen
import com.pamneuroncraft.jobapplicationtracker.ui.screens.JobAddEditScreen
import com.pamneuroncraft.jobapplicationtracker.ui.screens.JobDetailScreen
import com.pamneuroncraft.jobapplicationtracker.ui.screens.OnboardingScreen
import com.pamneuroncraft.jobapplicationtracker.ui.screens.ProfileScreen
import com.pamneuroncraft.jobapplicationtracker.ui.screens.SettingsScreen
import com.pamneuroncraft.jobapplicationtracker.ui.screens.SubscriptionScreen
import com.pamneuroncraft.jobapplicationtracker.ui.screens.SummaryScreen
import com.pamneuroncraft.jobapplicationtracker.ui.theme.JobApplicationTrackerTheme
import com.pamneuroncraft.jobapplicationtracker.ui.viewmodel.SettingsViewModel
import com.pamneuroncraft.jobapplicationtracker.util.BiometricResult
import com.pamneuroncraft.jobapplicationtracker.util.createBiometricManager
import com.pamneuroncraft.jobapplicationtracker.util.rememberAppUpdateManager
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun App(initialUrl: String? = null, initialShortcut: String? = null) {
    val localSettings: LocalSettings = koinInject()
    val authService: AuthService = koinInject()
    val billingManager: BillingManager = koinInject()
    val syncManager: SyncManager = koinInject()
    val appConfig: AppConfig = koinInject()
    val settingsViewModel: SettingsViewModel = koinViewModel()
    val themePreference by settingsViewModel.themePreference.collectAsState()
    val useDynamicColor by settingsViewModel.useDynamicColor.collectAsState()
    val appUpdateManager = rememberAppUpdateManager()

    LaunchedEffect(Unit) {
        billingManager.initialize()
        appUpdateManager.checkForUpdates()

        // Trigger initial sync on startup if user is signed in and has premium sync enabled
        if (authService.isUserSignedIn() && appConfig.featureGoogleDriveBackup) {
            syncManager.triggerSync()
        }

        // Trigger email status sync on app start if enabled
        if (authService.isUserSignedIn() && appConfig.featureEmailSync && localSettings.isEmailSyncEnabled) {
            syncManager.scheduleEmailSync()
            syncManager.triggerEmailSync()
        }
    }

    // Reconcile premium features when subscription status changes
    val isPremiumState by billingManager.isPremium.collectAsState()
    LaunchedEffect(isPremiumState) {
        if (!isPremiumState && !appConfig.isDebug) {
            if (localSettings.isBiometricEnabled) {
                localSettings.isBiometricEnabled = false
            }
            if (localSettings.isEmailSyncEnabled) {
                localSettings.isEmailSyncEnabled = false
            }
        }
    }

    var isAppLocked by remember { mutableStateOf(localSettings.isBiometricEnabled && appConfig.featureBiometrics) }
    var triggerBiometric by remember { mutableStateOf(isAppLocked) }

    JobApplicationTrackerTheme(
        themePreference = themePreference,
        dynamicColor = useDynamicColor
    ) {
        if (isAppLocked) {
            LockScreen(
                onUnlockRequested = { triggerBiometric = true },
                triggerBiometric = triggerBiometric,
                onAuthenticated = {
                    isAppLocked = false
                    triggerBiometric = false
                }
            )
        } else {
            MainAppNavigation(
                initialUrl = initialUrl,
                initialShortcut = initialShortcut
            )
        }
    }
}

@Composable
fun LockScreen(onUnlockRequested: () -> Unit, triggerBiometric: Boolean, onAuthenticated: () -> Unit) {
    val biometricManager = createBiometricManager()

    if (triggerBiometric) {
        biometricManager.Authenticate { result ->
            if (result is BiometricResult.Success) {
                onAuthenticated()
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize().safeDrawingPadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "App Locked",
                style = MaterialTheme.typography.headlineMedium
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Use biometric to unlock",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(48.dp))
            Button(onClick = onUnlockRequested) {
                Text("Unlock Now")
            }
        }
    }
}

@Composable
fun MainAppNavigation(initialUrl: String?, initialShortcut: String? = null) {
    val navController = rememberNavController()
    val localSettings: LocalSettings = koinInject()
    val appConfig: AppConfig = koinInject()
    val billingManager: BillingManager = koinInject()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val startDestination = if (localSettings.isOnboardingCompleted) {
        when {
            initialUrl != null && appConfig.featureAiImport -> JobAddEditKey(initialUrl = initialUrl)
            initialShortcut == "add_job" -> JobAddEditKey()
            initialShortcut == "summary" -> SummaryKey
            else -> JobListKey
        }
    } else {
        OnboardingKey
    }

    // Top-level destinations that should show the navigation suite
    val topLevelDestinations = listOf(
        JobListKey,
        SummaryKey,
        ProfileKey,
        SettingsKey
    )

    val showNavigationSuite = currentDestination?.hierarchy?.any { dest ->
        topLevelDestinations.any { topLevel -> dest.hasRoute(topLevel::class) }
    } == true

    val isPremium by billingManager.isPremium.collectAsState()
    var showPaidSummaryDialog by remember { mutableStateOf(false) }

    if (showNavigationSuite) {
        NavigationSuiteScaffold(
            navigationSuiteItems = {
                item(
                    selected = currentDestination.hierarchy.any { it.hasRoute(JobListKey::class) },
                    onClick = {
                        navController.navigate(JobListKey) {
                            popUpTo(JobListKey) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    icon = { Icon(Icons.Default.Work, contentDescription = null) },
                    label = { Text("Jobs") }
                )
                item(
                    selected = currentDestination.hierarchy.any { it.hasRoute(SummaryKey::class) },
                    onClick = {
                        if (appConfig.featureSummary) {
                            navController.navigate(SummaryKey) {
                                popUpTo(JobListKey) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        } else {
                            showPaidSummaryDialog = true
                        }
                    },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (!isPremium) {
                                    Icon(
                                        imageVector = Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(12.dp),
                                        tint = Color(0xFFFFD700)
                                    )
                                }
                            }
                        ) {
                            Icon(Icons.Default.Assessment, contentDescription = null)
                        }
                    },
                    label = { Text("Summary") }
                )
                item(
                    selected = currentDestination.hierarchy.any { it.hasRoute(ProfileKey::class) },
                    onClick = {
                        navController.navigate(ProfileKey) {
                            popUpTo(JobListKey) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    icon = { Icon(Icons.Default.Person, contentDescription = null) },
                    label = { Text("Profile") }
                )
                item(
                    selected = currentDestination.hierarchy.any { it.hasRoute(SettingsKey::class) },
                    onClick = {
                        navController.navigate(SettingsKey) {
                            popUpTo(JobListKey) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("Settings") }
                )
            }
        ) {
            AppNavHost(navController, startDestination, initialUrl, appConfig)
        }
    } else {
        AppNavHost(navController, startDestination, initialUrl, appConfig)
    }

    if (showPaidSummaryDialog) {
        PaidFeatureDialog(
            onDismiss = { showPaidSummaryDialog = false },
            title = stringResource(Res.string.paid_feature_summary_title),
            message = stringResource(Res.string.paid_feature_summary_message)
        )
    }
}

@Composable
private fun AppNavHost(
    navController: androidx.navigation.NavHostController,
    startDestination: Any,
    initialUrl: String?,
    appConfig: AppConfig
) {
    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable<OnboardingKey> {
            OnboardingScreen(
                onOnboardingComplete = {
                    navController.navigate(JobListKey) {
                        popUpTo(OnboardingKey) { inclusive = true }
                    }
                }
            )
        }
        composable<JobListKey> {
            AdaptiveJobsScreen(
                onAddJob = { key -> navController.navigate(key) },
                onEditJob = { jobId -> navController.navigate(JobAddEditKey(jobId)) },
                onSummaryClick = { navController.navigate(SummaryKey) },
                showPremiumShareRationale = (initialUrl != null && !appConfig.featureAiImport)
            )
        }
        composable<JobDetailKey> { backStackEntry ->
            val key = backStackEntry.toRoute<JobDetailKey>()
            JobDetailScreen(
                jobId = key.jobId,
                onBack = {
                    if (navController.currentDestination?.hasRoute(JobDetailKey::class) == true) {
                        navController.popBackStack()
                    }
                },
                onEditJob = { jobId -> navController.navigate(JobAddEditKey(jobId)) }
            )
        }
        composable<JobAddEditKey> { backStackEntry ->
            val key = backStackEntry.toRoute<JobAddEditKey>()
            JobAddEditScreen(
                jobId = key.jobId,
                prefilledJobName = key.prefilledJobName,
                prefilledCompanyName = key.prefilledCompanyName,
                prefilledDescription = key.prefilledDescription,
                prefilledCompensation = key.prefilledCompensation,
                initialUrl = key.initialUrl,
                onBack = {
                    if (navController.currentDestination?.hasRoute(JobAddEditKey::class) == true) {
                        navController.popBackStack()
                    }
                }
            )
        }
        composable<ProfileKey> {
            ProfileScreen(
                onBack = {
                    if (navController.currentDestination?.hasRoute(ProfileKey::class) == true) {
                        navController.popBackStack(JobListKey, inclusive = false)
                    }
                },
                onSubscriptionClick = { navController.navigate(SubscriptionKey) }
            )
        }
        composable<SettingsKey> {
            SettingsScreen(
                onBack = {
                    if (navController.currentDestination?.hasRoute(SettingsKey::class) == true) {
                        navController.popBackStack(JobListKey, inclusive = false)
                    }
                },
                onProfileClick = { navController.navigate(ProfileKey) },
                onSubscriptionClick = { navController.navigate(SubscriptionKey) }
            )
        }
        composable<SummaryKey> {
            SummaryScreen(
                onBack = {
                    if (navController.currentDestination?.hasRoute(SummaryKey::class) == true) {
                        navController.popBackStack(JobListKey, inclusive = false)
                    }
                }
            )
        }
        composable<SubscriptionKey> {
            SubscriptionScreen(
                onBack = {
                    if (navController.currentDestination?.hasRoute(SubscriptionKey::class) == true) {
                        navController.popBackStack()
                    }
                },
                onSignInClick = { navController.navigate(ProfileKey) }
            )
        }
    }
}
