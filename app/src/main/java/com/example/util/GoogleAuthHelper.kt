package com.example.util

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

sealed interface AuthResult {
    data class Success(val user: FirebaseUser) : AuthResult
    data object Cancelled : AuthResult
    data object NoSavedCredential : AuthResult
    data class Error(val message: String) : AuthResult
}

object GoogleAuthHelper {
    private const val TAG = "GoogleAuthHelper"

    @SuppressLint("DiscouragedApi")
    private fun getWebClientId(context: Context): String? {
        return try {
            val resId = context.resources.getIdentifier(
                "default_web_client_id",
                "string",
                context.packageName
            )
            if (resId == 0) return null
            val id = context.getString(resId).trim()
            if (id.isNotEmpty() && !id.startsWith("REPLACE_")) id else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Attempts silent automatic Google sign-in at app startup using CredentialManager.
     * Uses a single GetGoogleIdOption per request.
     */
    suspend fun attemptAutoSignIn(context: Context): AuthResult {
        val activity = context.findActivity() ?: return AuthResult.NoSavedCredential
        val webClientId = getWebClientId(context)
            ?: return AuthResult.Error("Sign-in configuration is unavailable.")

        val credentialManager = CredentialManager.create(activity)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setServerClientId(webClientId)
            .setFilterByAuthorizedAccounts(true)
            .setAutoSelectEnabled(true)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return executeCredentialRequest(activity, credentialManager, request, isSilent = true)
    }

    /**
     * Launches the interactive Google Sign-In sheet using GetSignInWithGoogleOption.
     */
    suspend fun signInWithGoogle(context: Context): AuthResult {
        val activity = context.findActivity()
            ?: return AuthResult.Error("Unable to open sign-in right now. Please try again.")
        val webClientId = getWebClientId(context)
            ?: return AuthResult.Error("Sign-in configuration is unavailable.")

        val credentialManager = CredentialManager.create(activity)
        val signInOption = GetSignInWithGoogleOption.Builder(webClientId)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        return executeCredentialRequest(activity, credentialManager, request, isSilent = false)
    }

    private suspend fun executeCredentialRequest(
        activity: Activity,
        credentialManager: CredentialManager,
        request: GetCredentialRequest,
        isSilent: Boolean
    ): AuthResult {
        return try {
            val response = credentialManager.getCredential(activity, request)
            val credential = response.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                val firebaseCredential = GoogleAuthProvider.getCredential(
                    googleIdTokenCredential.idToken,
                    null
                )
                val authResult = FirebaseAuth.getInstance()
                    .signInWithCredential(firebaseCredential)
                    .await()
                val user = authResult.user
                if (user != null) {
                    AuthResult.Success(user)
                } else {
                    AuthResult.Error("Unable to complete sign-in. Please try again.")
                }
            } else {
                AuthResult.Error("Unsupported sign-in response. Please use a Google account.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google sign-in cancelled by user", e)
            AuthResult.Cancelled
        } catch (e: NoCredentialException) {
            if (isSilent) {
                AuthResult.NoSavedCredential
            } else {
                Log.w(TAG, "No Google accounts available on device", e)
                AuthResult.Error("No Google account found on this device. Please add one in Settings.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialException) {
            Log.e(TAG, "CredentialManager error during sign-in (silent=$isSilent)", e)
            if (isSilent) AuthResult.NoSavedCredential
            else AuthResult.Error("Google sign-in could not be completed. Check your connection and try again.")
        } catch (e: Exception) {
            Log.e(TAG, "Firebase sign-in error (silent=$isSilent)", e)
            AuthResult.Error("Sign-in failed. Please check your internet connection and try again.")
        }
    }

    /**
     * Clears CredentialManager state and signs out from Firebase Auth atomically.
     */
    suspend fun signOut(context: Context) {
        withContext(NonCancellable) {
            try {
                CredentialManager.create(context.applicationContext)
                    .clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear credential state during sign-out", e)
            }
            try {
                FirebaseAuth.getInstance().signOut()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to sign out of Firebase Auth", e)
            }
        }
    }
}
