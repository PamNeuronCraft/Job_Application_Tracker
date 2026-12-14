package com.pamneuroncraft.jobapplicationtracker.di

import android.content.Context
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.google.firebase.functions.FirebaseFunctions
import com.pamneuroncraft.jobapplicationtracker.AppBuildKonfig
import com.pamneuroncraft.jobapplicationtracker.AppConfig
import com.pamneuroncraft.jobapplicationtracker.CommonAppConfig
import com.pamneuroncraft.jobapplicationtracker.data.local.JobDatabase
import com.pamneuroncraft.jobapplicationtracker.data.local.getDatabaseBuilder
import com.pamneuroncraft.jobapplicationtracker.data.repository.AndroidEmailSyncService
import com.pamneuroncraft.jobapplicationtracker.data.repository.JobExtractorImpl
import com.pamneuroncraft.jobapplicationtracker.domain.repository.AndroidBillingManager
import com.pamneuroncraft.jobapplicationtracker.domain.repository.BillingManager
import com.pamneuroncraft.jobapplicationtracker.domain.repository.EmailSyncService
import com.pamneuroncraft.jobapplicationtracker.domain.repository.ExportManager
import com.pamneuroncraft.jobapplicationtracker.domain.repository.JobExtractor
import com.pamneuroncraft.jobapplicationtracker.domain.repository.NotificationService
import com.pamneuroncraft.jobapplicationtracker.domain.repository.SyncManager
import com.pamneuroncraft.jobapplicationtracker.notification.AndroidNotificationService
import com.pamneuroncraft.jobapplicationtracker.util.AndroidExportManager
import com.pamneuroncraft.jobapplicationtracker.util.AndroidSyncManager
import kotlinx.coroutines.Dispatchers
import org.koin.dsl.module

actual val platformModule = module {
    single<BillingManager> { AndroidBillingManager(get(), get()) }
    single<SyncManager> { AndroidSyncManager(get()) }
    single<ExportManager> { AndroidExportManager(get()) }
    single<AppConfig> {
        val context = get<Context>()
        val isTestLab =
            android.provider.Settings.System.getString(context.contentResolver, "firebase.test.lab") == "true"
        val versionName = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
        } catch (e: Exception) {
            "1.0.0"
        }
        CommonAppConfig(get(), AppBuildKonfig.IS_DEBUG, isTestLab, versionName)
    }
    single<JobDatabase> {
        getDatabaseBuilder(get())
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
    }

    single { FirebaseFunctions.getInstance() }
    single<JobExtractor> { JobExtractorImpl(get()) }
    single<NotificationService> { AndroidNotificationService(get()) }
    single<EmailSyncService> { AndroidEmailSyncService(get<Context>()) }
}
