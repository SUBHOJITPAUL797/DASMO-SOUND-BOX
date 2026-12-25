package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.example.data.remote.AppAccessDecision
import com.example.data.remote.ReleaseEnforcementEvaluator
import com.example.data.remote.SessionEventType
import com.example.di.AppModule
import com.example.presentation.navigation.AppNavGraph
import com.example.presentation.screens.applock.AppLockActivity
import com.example.presentation.screens.auth.AccountUnavailableScreen
import com.example.presentation.screens.auth.AuthScreen
import com.example.presentation.screens.auth.ForceUpdateScreen
import com.example.presentation.screens.auth.MaintenanceScreen
import com.example.presentation.screens.onboarding.OnboardingScreen
import com.example.service.BootReceiver
import com.example.service.PaymentNotificationListener
import com.example.service.SoundBoxForegroundService
import com.example.ui.components.ShareAppBottomSheet
import com.example.ui.theme.MyApplicationTheme
import com.example.util.AdminAuthManager
import com.example.util.AppLockManager
import com.example.util.AppShareHelper
import com.example.util.AuthResult
import com.example.util.GoogleAuthHelper
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        AppModule.getOrInit(this)
        BootReceiver.scheduleWatchdog(this)
        val settingsRepo = AppModule.settingsRepository
        val cloudRepo = AppModule.cloudControlRepository

        setContent {
            val scope = rememberCoroutineScope()
            val settingsState = if (settingsRepo != null) {
                settingsRepo.getSettings().collectAsState(initial = null)
            } else {
                remember { mutableStateOf(null) }
            }
            val currentSettings = settingsState.value
            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = when (currentSettings?.theme ?: "LIGHT") {
                "DARK" -> true
                "LIGHT" -> false
                else -> systemDark
            }

            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val window = this@MainActivity.window
                    WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = !useDarkTheme
                        isAppearanceLightNavigationBars = !useDarkTheme
                    }
                }
            }

            val auth = remember {
                try {
                    FirebaseAuth.getInstance()
                } catch (_: Exception) {
                    null
                }
            }
            var currentUser by remember { mutableStateOf(auth?.currentUser) }
            var authLoading by remember { mutableStateOf(false) }
            var authError by remember { mutableStateOf<String?>(null) }
            var showShareSheet by remember { mutableStateOf(false) }
            var lastSyncedEventUid by remember { mutableStateOf<String?>(null) }

            DisposableEffect(auth) {
                if (auth == null) return@DisposableEffect onDispose {}
                val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
                    currentUser = firebaseAuth.currentUser
                }
                auth.addAuthStateListener(listener)
                onDispose { auth.removeAuthStateListener(listener) }
            }

            // Silent Google Sign-In attempt when unauthenticated at launch
            LaunchedEffect(Unit) {
                if (auth != null && auth.currentUser == null) {
                    authLoading = true
                    when (val res = GoogleAuthHelper.attemptAutoSignIn(this@MainActivity)) {
                        is AuthResult.Success -> {
                            currentUser = res.user
                            authError = null
                        }
                        is AuthResult.Error -> {
                            authError = res.message
                        }
                        AuthResult.Cancelled, AuthResult.NoSavedCredential -> Unit
                    }
                    authLoading = false
                }
            }

            val handleSignOut: () -> Unit = {
                scope.launch {
                    showShareSheet = false
                    lastSyncedEventUid = null
                    GoogleAuthHelper.signOut(this@MainActivity)
                    currentUser = null
                    authError = null
                }
            }

            MyApplicationTheme(darkTheme = useDarkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val signedInUser = currentUser
                    if (signedInUser == null) {
                        AuthScreen(
                            isLoading = authLoading,
                            errorMessage = authError,
                            onGoogleSignInClick = {
                                if (authLoading) return@AuthScreen
                                scope.launch {
                                    authLoading = true
                                    authError = null
                                    when (val result = GoogleAuthHelper.signInWithGoogle(this@MainActivity)) {
                                        is AuthResult.Success -> {
                                            currentUser = result.user
                                            authError = null
                                            cloudRepo?.syncCurrentUser(
                                                eventType = SessionEventType.SIGN_IN,
                                                shopName = currentSettings?.shopName.orEmpty()
                                            )
                                            lastSyncedEventUid = result.user.uid
                                        }
                                        is AuthResult.Cancelled -> Unit
                                        is AuthResult.NoSavedCredential -> {
                                            authError = "No Google account available on this device."
                                        }
                                        is AuthResult.Error -> {
                                            authError = result.message
                                        }
                                    }
                                    authLoading = false
                                }
                            }
                        )
                    } else {
                        // key(uid) ensures every user's UI state & listeners cleanly reset on account switch
                        key(signedInUser.uid) {
                            val isAdmin = AdminAuthManager.isAdmin(signedInUser)
                            val userAccount by (
                                cloudRepo?.observeCurrentUser(signedInUser.uid) ?: remember { emptyFlow() }
                            ).collectAsState(initial = null)
                            val releaseConfig by (
                                cloudRepo?.observeReleaseConfig() ?: remember { emptyFlow() }
                            ).collectAsState(initial = null)

                            // Log app open + fresh device specs once per signed-in session
                            LaunchedEffect(signedInUser.uid, currentSettings?.shopName) {
                                if (lastSyncedEventUid != signedInUser.uid && cloudRepo != null) {
                                    lastSyncedEventUid = signedInUser.uid
                                    cloudRepo.syncCurrentUser(
                                        eventType = SessionEventType.APP_OPEN,
                                        shopName = currentSettings?.shopName.orEmpty()
                                    )
                                }
                            }

                            val accessDecision = remember(isAdmin, userAccount, releaseConfig) {
                                ReleaseEnforcementEvaluator.evaluate(
                                    isAdmin = isAdmin,
                                    userAccount = userAccount,
                                    releaseConfig = releaseConfig,
                                    currentVersionCode = BuildConfig.VERSION_CODE
                                )
                            }

                            when (accessDecision) {
                                is AppAccessDecision.AccountUnavailable -> {
                                    AccountUnavailableScreen(
                                        email = signedInUser.email,
                                        onSwitchAccount = handleSignOut
                                    )
                                }
                                is AppAccessDecision.Maintenance -> {
                                    MaintenanceScreen(
                                        message = releaseConfig?.updateMessage.orEmpty(),
                                        onSignOut = handleSignOut
                                    )
                                }
                                is AppAccessDecision.ForceUpdateRequired -> {
                                    ForceUpdateScreen(
                                        config = accessDecision.config,
                                        isDiscontinued = accessDecision.isDiscontinued
                                    )
                                }
                                is AppAccessDecision.Allow -> {
                                    if (currentSettings != null) {
                                        LaunchedEffect(currentSettings.isEnabled, currentSettings.appLockEnabled) {
                                            if ((currentSettings.isEnabled || currentSettings.appLockEnabled) &&
                                                !SoundBoxForegroundService.isRunning
                                            ) {
                                                SoundBoxForegroundService.start(this@MainActivity)
                                            }
                                        }

                                        if (currentSettings.hasCompletedOnboarding) {
                                            AppNavGraph(
                                                userEmail = signedInUser.email,
                                                userDisplayName = signedInUser.displayName,
                                                onOpenShareSheet = { showShareSheet = true },
                                                onSignOut = handleSignOut
                                            )
                                        } else {
                                            OnboardingScreen(
                                                onComplete = {
                                                    SoundBoxForegroundService.start(this@MainActivity)
                                                }
                                            )
                                        }

                                        if (showShareSheet) {
                                            ShareAppBottomSheet(
                                                shareUrl = releaseConfig?.shareUrl
                                                    ?.takeIf { it.isNotBlank() }
                                                    ?: AppShareHelper.DEFAULT_SHARE_URL,
                                                onDismiss = { showShareSheet = false },
                                                onShareLogged = { method ->
                                                    scope.launch {
                                                        cloudRepo?.logShareEvent(method)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        PaymentNotificationListener.rebindIfDisconnected(this)
        checkAppLock()
    }

    private fun checkAppLock() {
        val settingsRepo = AppModule.settingsRepository ?: return
        val isSignedIn = try {
            FirebaseAuth.getInstance().currentUser != null
        } catch (_: Exception) {
            false
        }
        if (!isSignedIn) return

        lifecycleScope.launch {
            val settings = settingsRepo.getSettings().firstOrNull() ?: return@launch
            val hasCredentials = AppLockManager.hasConfiguredCredentials(settings)
            if (settings.appLockEnabled && hasCredentials && settings.lockedAppPackages.contains(packageName)) {
                if (!AppLockManager.isAppTemporarilyUnlocked(packageName)) {
                    try {
                        val intent = Intent(this@MainActivity, AppLockActivity::class.java).apply {
                            putExtra(AppLockActivity.EXTRA_PACKAGE_NAME, packageName)
                        }
                        startActivity(intent)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }
}
