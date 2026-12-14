package com.pamneuroncraft.jobapplicationtracker.util

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability

class AndroidAppUpdateManager(context: Context, private val launcher: ActivityResultLauncher<IntentSenderRequest>) :
    AppUpdateManager {
    private val manager = AppUpdateManagerFactory.create(context)

    override fun checkForUpdates() {
        val task = manager.appUpdateInfo
        task.addOnSuccessListener { info ->
            if (info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE &&
                info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)
            ) {
                manager.startUpdateFlowForResult(
                    info,
                    launcher,
                    AppUpdateOptions.defaultOptions(AppUpdateType.IMMEDIATE)
                )
            }
        }
    }
}

@Composable
actual fun rememberAppUpdateManager(): AppUpdateManager {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) {
        // Immediate update flow result is handled by Play Core
    }
    return remember(context, launcher) {
        AndroidAppUpdateManager(context, launcher)
    }
}
