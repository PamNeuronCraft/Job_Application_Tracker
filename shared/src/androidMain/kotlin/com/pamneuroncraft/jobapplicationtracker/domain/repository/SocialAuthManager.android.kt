package com.pamneuroncraft.jobapplicationtracker.domain.repository

import android.content.Context
import android.content.ContextWrapper
import android.util.Base64
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.pamneuroncraft.jobapplicationtracker.AppConfig
import java.security.SecureRandom
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class AndroidSocialAuthManager :
    SocialAuthManager,
    KoinComponent {
    private val appConfig: AppConfig by inject()
    override val isAppleSignInSupported: Boolean = false

    private fun findActivity(context: Context): ComponentActivity? {
        var currentContext = context
        while (currentContext is ContextWrapper) {
            if (currentContext is ComponentActivity) return currentContext
            currentContext = currentContext.baseContext
        }
        return null
    }

    private fun generateNonce(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
    }

    override suspend fun signInWithGoogle(activityContext: Any?): SocialAuthResult? {
        Log.e("SocialAuth", "signInWithGoogle starting...")
        val context = activityContext as? Context ?: run {
            Log.e("SocialAuth", "Failed: activityContext is not a Context")
            return null
        }

        val packageName = context.packageName
        Log.e("SocialAuth", "Runtime Package Name: $packageName")

        val activity = findActivity(context) ?: run {
            Log.e("SocialAuth", "Failed: Could not find ComponentActivity from context")
            return null
        }

        val credentialManager = CredentialManager.create(activity)
        val clientId = appConfig.googleWebClientId
        val nonce = generateNonce()
        Log.e("SocialAuth", "Using Client ID: $clientId")

        // Use GetGoogleIdOption for a robust and modern Google Sign-In experience
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false) // Show all accounts on first sign-in
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true) // Still allow auto-select if one account is authorized
            .setNonce(nonce)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return try {
            Log.e("SocialAuth", "Calling getCredential...")
            val result = credentialManager.getCredential(activity, request)
            handleCredentialResponse(result.credential)
        } catch (e: NoCredentialException) {
            Log.e("SocialAuth", "No credentials available. Ensure SHA-1 is registered in Google Console.")
            null
        } catch (e: GetCredentialCancellationException) {
            Log.e("SocialAuth", "User cancelled the sign-in flow")
            null
        } catch (e: GetCredentialException) {
            Log.e("SocialAuth", "Credential Manager error (${e.type}): ${e.message}", e)
            null
        } catch (e: Exception) {
            Log.e("SocialAuth", "Unexpected error during sign-in: ${e.message}", e)
            null
        }
    }

    private fun handleCredentialResponse(credential: androidx.credentials.Credential): SocialAuthResult? {
        Log.e("SocialAuth", "Got credential: ${credential.type}")

        return if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            try {
                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                Log.e("SocialAuth", "Success! Got ID Token")
                SocialAuthResult(idToken = googleIdTokenCredential.idToken)
            } catch (e: Exception) {
                Log.e("SocialAuth", "Failed to parse Google ID Token: ${e.message}")
                null
            }
        } else {
            Log.e("SocialAuth", "Failed: Credential is not GoogleIdTokenCredential")
            null
        }
    }

    override suspend fun signInWithApple(activityContext: Any?): SocialAuthResult? = null

    override suspend fun requestEmailScope(
        provider: com.pamneuroncraft.jobapplicationtracker.domain.model.EmailProvider,
        activityContext: Any?
    ): Boolean {
        if (provider != com.pamneuroncraft.jobapplicationtracker.domain.model.EmailProvider.GMAIL) return false

        val context = activityContext as? Context ?: return false
        val activity = findActivity(context) ?: return false

        val gmailScope = "https://www.googleapis.com/auth/gmail.readonly"
        val authRequest = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(gmailScope)))
            .build()

        val authClient = Identity.getAuthorizationClient(activity)
        val initialResult = try {
            authClient.authorize(authRequest).await()
        } catch (e: Exception) {
            Log.e("SocialAuth", "Failed to start Gmail scope authorization: ${e.message}", e)
            return false
        }

        if (!initialResult.hasResolution()) {
            return !initialResult.accessToken.isNullOrBlank()
        }

        val pendingIntent = initialResult.pendingIntent ?: return false

        return suspendCancellableCoroutine { continuation ->
            val key = "gmail_scope_request_${System.currentTimeMillis()}"
            var launcher: ActivityResultLauncher<IntentSenderRequest>? = null

            try {
                launcher = activity.activityResultRegistry.register(
                    key,
                    ActivityResultContracts.StartIntentSenderForResult()
                ) { result ->
                    try {
                        val resolved = authClient.getAuthorizationResultFromIntent(result.data)
                        val hasScope = !resolved.accessToken.isNullOrBlank() ||
                            resolved.grantedScopes.contains(gmailScope)
                        if (continuation.isActive) {
                            continuation.resume(hasScope)
                        }
                    } catch (e: Exception) {
                        Log.e("SocialAuth", "Failed to grant email scope: ${e.message}", e)
                        if (continuation.isActive) {
                            continuation.resume(false)
                        }
                    } finally {
                        try {
                            launcher?.unregister()
                        } catch (_: Exception) {}
                    }
                }

                continuation.invokeOnCancellation {
                    try {
                        launcher?.unregister()
                    } catch (_: Exception) {}
                }

                val intentSenderRequest = IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                launcher.launch(intentSenderRequest)
            } catch (e: Exception) {
                Log.e("SocialAuth", "Failed to launch Gmail authorization intent", e)
                try {
                    launcher?.unregister()
                } catch (_: Exception) {}
                if (continuation.isActive) {
                    continuation.resume(false)
                }
            }
        }
    }
}

actual fun createSocialAuthManager(): SocialAuthManager = AndroidSocialAuthManager()
