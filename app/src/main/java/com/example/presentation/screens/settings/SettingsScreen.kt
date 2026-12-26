package com.example.presentation.screens.settings

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.BuildConfig
import com.example.di.AppModule
import com.example.service.SoundBoxForegroundService
import com.example.ui.components.LivePulseBeacon
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.AppSemanticColors
import com.example.util.PermissionHelper
import com.example.util.VoiceEffectMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = viewModel(),
    onNavigateToCustomMessage: () -> Unit,
    onNavigateToAppLock: () -> Unit = {},
    onNavigateToIntruderLogs: () -> Unit = {},
    userEmail: String? = null,
    userDisplayName: String? = null,
    onOpenShareSheet: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onNavigateToAdminPanel: (() -> Unit)? = null
) {
    val settings by viewModel.uiState.collectAsStateWithLifecycle()
    val isSettingsLoaded by viewModel.isSettingsLoaded.collectAsStateWithLifecycle()
    val availableVoices by viewModel.availableVoices.collectAsStateWithLifecycle()
    val installedEngines by viewModel.installedEngines.collectAsStateWithLifecycle()
    val languageVoiceStatus by viewModel.languageVoiceStatus.collectAsStateWithLifecycle()
    val isPlayingPreview by viewModel.isPlayingPreview.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val intruderRepo = AppModule.intruderRepository
    val intruderCount by (intruderRepo?.getLogCount() ?: remember { emptyFlow() })
        .collectAsState(initial = 0)

    var selectedCategory by remember { mutableStateOf<SettingsCategory?>(null) }

    // Return cleanly to the Settings hub when user presses hardware/gesture Back inside a category
    if (selectedCategory != null) {
        BackHandler { selectedCategory = null }
    }

    var testSampleText by remember { mutableStateOf("Paytm par 100 rupees received. Thank you!") }
    var shopNameText by remember { mutableStateOf("") }
    var shopUpiText by remember { mutableStateOf("") }
    var minAmountText by remember { mutableStateOf("") }
    var isProfileLoaded by remember { mutableStateOf(false) }
    var lastSyncedShopName by remember { mutableStateOf<String?>(null) }
    var lastSyncedShopUpi by remember { mutableStateOf<String?>(null) }
    var lastSyncedMinAmount by remember { mutableStateOf<Double?>(null) }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isIgnoringBattery by remember { mutableStateOf(PermissionHelper.isIgnoringBatteryOptimizations(context)) }
    var isServiceRunning by remember { mutableStateOf(SoundBoxForegroundService.isRunning) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isIgnoringBattery = PermissionHelper.isIgnoringBatteryOptimizations(context)
                isServiceRunning = SoundBoxForegroundService.isRunning
                viewModel.loadAvailableVoices()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(isSettingsLoaded, settings.shopName, settings.shopUpiId, settings.minAmountThreshold) {
        if (!isSettingsLoaded) return@LaunchedEffect
        val formattedMin = if (settings.minAmountThreshold > 0) {
            if (settings.minAmountThreshold % 1.0 == 0.0) settings.minAmountThreshold.toInt().toString()
            else settings.minAmountThreshold.toString()
        } else ""

        if (!isProfileLoaded) {
            shopNameText = settings.shopName
            shopUpiText = settings.shopUpiId
            minAmountText = formattedMin
            lastSyncedShopName = settings.shopName
            lastSyncedShopUpi = settings.shopUpiId
            lastSyncedMinAmount = settings.minAmountThreshold
            isProfileLoaded = true
        } else {
            if (shopNameText.trim() == lastSyncedShopName) {
                shopNameText = settings.shopName
            }
            lastSyncedShopName = settings.shopName

            if (shopUpiText.trim() == lastSyncedShopUpi) {
                shopUpiText = settings.shopUpiId
            }
            lastSyncedShopUpi = settings.shopUpiId

            val localMin = minAmountText.toDoubleOrNull() ?: 0.0
            if (localMin == lastSyncedMinAmount) {
                minAmountText = formattedMin
            }
            lastSyncedMinAmount = settings.minAmountThreshold
        }
    }

    // Debounced auto-save for Shop Name & UPI ID so edits never vanish when leaving Settings
    LaunchedEffect(isProfileLoaded, shopNameText, shopUpiText) {
        if (isProfileLoaded) {
            delay(350L)
            val trimmedName = shopNameText.trim()
            val trimmedUpi = shopUpiText.trim()
            val hasNameChange = trimmedName.isNotEmpty() && trimmedName != settings.shopName
            val hasUpiChange = trimmedUpi != settings.shopUpiId
            if (hasNameChange || hasUpiChange) {
                if (hasNameChange) lastSyncedShopName = trimmedName
                if (hasUpiChange) lastSyncedShopUpi = trimmedUpi
                viewModel.flushMerchantProfile(
                    upiId = trimmedUpi,
                    shopName = trimmedName,
                    minAmountThreshold = minAmountText.toDoubleOrNull() ?: settings.minAmountThreshold
                )
            }
        }
    }

    // Debounced persistence for minAmountText without clobbering cursor/decimals
    LaunchedEffect(isProfileLoaded, minAmountText) {
        if (isProfileLoaded) {
            delay(450L)
            val parsed = minAmountText.toDoubleOrNull() ?: 0.0
            if (parsed != settings.minAmountThreshold) {
                lastSyncedMinAmount = parsed
                viewModel.updateMinAmountThreshold(parsed)
            }
        }
    }

    // Flush any unsaved typing immediately if user navigates back before debounce fires
    val latestShopName by rememberUpdatedState(shopNameText)
    val latestShopUpi by rememberUpdatedState(shopUpiText)
    val latestMinAmount by rememberUpdatedState(minAmountText)
    val latestLoaded by rememberUpdatedState(isProfileLoaded)
    val latestSettings by rememberUpdatedState(settings)

    DisposableEffect(Unit) {
        onDispose {
            if (latestLoaded) {
                val trimmedName = latestShopName.trim()
                val trimmedUpi = latestShopUpi.trim()
                val parsedMin = latestMinAmount.toDoubleOrNull() ?: 0.0
                if ((trimmedName.isNotEmpty() && trimmedName != latestSettings.shopName) ||
                    trimmedUpi != latestSettings.shopUpiId ||
                    parsedMin != latestSettings.minAmountThreshold
                ) {
                    viewModel.flushMerchantProfile(
                        upiId = trimmedUpi,
                        shopName = trimmedName,
                        minAmountThreshold = parsedMin
                    )
                }
            }
        }
    }

    val languages = remember {
        listOf(
            "en-IN" to "English (India)",
            "hi-IN" to "Hindi (हिन्दी)",
            "mr-IN" to "Marathi (मराठी)",
            "ta-IN" to "Tamil (தமிழ்)",
            "te-IN" to "Telugu (తెలుగు)",
            "gu-IN" to "Gujarati (ગુજરાતી)",
            "bn-IN" to "Bengali (বাংলা)",
            "kn-IN" to "Kannada (ಕನ್ನಡ)",
            "pa-IN" to "Punjabi (ਪੰਜਾਬੀ)",
            "ml-IN" to "Malayalam (മലയാളം)"
        )
    }

    val currentLangShort = remember(settings.language, languages) {
        languages.find { it.first == settings.language }?.second?.substringBefore(" (") ?: settings.language
    }

    val activeEffectLabel = remember(settings.voiceEffectMode) {
        VoiceEffectMode.fromId(settings.voiceEffectMode).label
    }

    AnimatedContent(
        targetState = selectedCategory,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "settings_navigation"
    ) { activeCat ->
        if (activeCat == null) {
            // CLEAN UBER-STYLE SETTINGS HUB
            Scaffold(
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                containerColor = MaterialTheme.colorScheme.background
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 640.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Crisp Minimal Header
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Settings",
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = "Everything neatly organized. Tap any section to customize.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Compact Live Status Strip
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StatusPillBadge(
                                    text = if (settings.isEnabled) "SoundBox Live" else "Paused",
                                    color = if (settings.isEnabled) AppSemanticColors.emeraldText else MaterialTheme.colorScheme.onSurfaceVariant,
                                    containerColor = if (settings.isEnabled) AppSemanticColors.emeraldText.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant,
                                    leadingIcon = {
                                        LivePulseBeacon(
                                            isActive = settings.isEnabled && isServiceRunning,
                                            activeColor = AppSemanticColors.emeraldText,
                                            size = 6.dp
                                        )
                                    }
                                )
                                StatusPillBadge(
                                    text = currentLangShort,
                                    color = MaterialTheme.colorScheme.primary,
                                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                                )
                                StatusPillBadge(
                                    text = if (settings.emailAlertsEnabled) "Email ON" else "Email OFF",
                                    color = if (settings.emailAlertsEnabled) AppSemanticColors.amberText else MaterialTheme.colorScheme.onSurfaceVariant,
                                    containerColor = if (settings.emailAlertsEnabled) AppSemanticColors.amberText.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant
                                )
                            }
                        }

                        // Grouped Category List Card (Uber-style clean hierarchy)
                        item {
                            Text(
                                text = "CONFIGURATION",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            Spacer(Modifier.height(6.dp))
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                            ) {
                                Column {
                                    SettingsCategory.entries.forEachIndexed { index, category ->
                                        val (accentColor, liveSummary, pillText) = when (category) {
                                            SettingsCategory.SHOP -> Triple(
                                                AppSemanticColors.indigoText,
                                                buildString {
                                                    append(settings.shopName.ifBlank { "My Shop" })
                                                    if (settings.minAmountThreshold > 0) {
                                                        append(" • Min ₹${settings.minAmountThreshold.toInt()}")
                                                    } else if (settings.shopUpiId.isNotBlank()) {
                                                        append(" • QR Ready")
                                                    }
                                                },
                                                "Profile"
                                            )
                                            SettingsCategory.VOICE -> Triple(
                                                AppSemanticColors.emeraldText,
                                                "$activeEffectLabel • $currentLangShort • Instant Speech",
                                                if (settings.chimeEnabled) "Chime ON" else "Voice"
                                            )
                                            SettingsCategory.DETECTION -> {
                                                val channels = buildList {
                                                    if (settings.notificationDetectionEnabled) add("UPI")
                                                    if (settings.smsDetectionEnabled) add("SMS")
                                                    if (settings.emailAlertsEnabled) add("Email")
                                                }.joinToString(" • ").ifEmpty { "All channels paused" }
                                                Triple(
                                                    AppSemanticColors.amberText,
                                                    channels,
                                                    if (settings.notificationDetectionEnabled || settings.smsDetectionEnabled || settings.emailAlertsEnabled) "Active" else "Off"
                                                )
                                            }
                                            SettingsCategory.SECURITY -> Triple(
                                                if (intruderCount > 0) AppSemanticColors.coralText else AppSemanticColors.indigoText,
                                                if (settings.appLockEnabled) "App Lock enabled • ${settings.appLockType}" else "Protect your store app with PIN or Pattern",
                                                if (intruderCount > 0) "$intruderCount Alerts" else if (settings.appLockEnabled) "Protected" else "Off"
                                            )
                                            SettingsCategory.SYSTEM -> {
                                                val themeName = when (settings.theme) {
                                                    "DARK" -> "Black Theme"
                                                    "SYSTEM" -> "Follow System"
                                                    else -> "White Theme"
                                                }
                                                Triple(
                                                    AppSemanticColors.orangeText,
                                                    "$themeName • v${BuildConfig.VERSION_NAME}",
                                                    themeName.substringBefore(" ")
                                                )
                                            }
                                        }

                                        SettingsHubRow(
                                            category = category,
                                            accentColor = accentColor,
                                            summary = liveSummary,
                                            pillText = pillText,
                                            onClick = { selectedCategory = category }
                                        )

                                        if (index < SettingsCategory.entries.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 68.dp, end = 16.dp),
                                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Account & Share Section
                        item {
                            Text(
                                text = "ACCOUNT & SHARING",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            Spacer(Modifier.height(6.dp))
                            AccountAndShareSection(
                                userEmail = userEmail,
                                userDisplayName = userDisplayName,
                                onOpenShareSheet = onOpenShareSheet,
                                onSignOut = onSignOut,
                                onNavigateToAdminPanel = onNavigateToAdminPanel
                            )
                        }

                        // Official DASMO Branding & Ecosystem Products
                        item {
                            DasmoBrandingAndProductsSection()
                        }
                    }
                }
            }
        } else {
            // FOCUSED CATEGORY DETAIL PAGE
            Scaffold(
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    Column {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background
                            ),
                            navigationIcon = {
                                IconButton(
                                    onClick = { selectedCategory = null },
                                    modifier = Modifier.testTag("settings_detail_back_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Back to Settings"
                                    )
                                }
                            },
                            title = {
                                Column {
                                    Text(
                                        text = activeCat.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = activeCat.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 640.dp),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            when (activeCat) {
                                SettingsCategory.SHOP -> {
                                    MerchantSettingsSection(
                                        shopNameText = shopNameText,
                                        onShopNameChange = { shopNameText = it },
                                        shopUpiText = shopUpiText,
                                        onShopUpiChange = { shopUpiText = it },
                                        minAmountText = minAmountText,
                                        onMinAmountChange = { minAmountText = it },
                                        onSave = {
                                            val cleanShop = shopNameText.trim().ifBlank { "My Shop" }
                                            val cleanUpi = shopUpiText.trim()
                                            val amt = minAmountText.toDoubleOrNull() ?: 0.0
                                            shopNameText = cleanShop
                                            shopUpiText = cleanUpi
                                            lastSyncedShopName = cleanShop
                                            lastSyncedShopUpi = cleanUpi
                                            lastSyncedMinAmount = amt
                                            viewModel.updateShopDetails(cleanUpi, cleanShop)
                                            viewModel.updateMinAmountThreshold(amt)
                                            Toast.makeText(context, "Merchant profile saved", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }

                                SettingsCategory.VOICE -> {
                                    VoiceStudioSection(
                                        context = context,
                                        settings = settings,
                                        languages = languages,
                                        availableVoices = availableVoices,
                                        installedEngines = installedEngines,
                                        languageVoiceStatus = languageVoiceStatus,
                                        isPlayingPreview = isPlayingPreview,
                                        testSampleText = testSampleText,
                                        onTestSampleTextChange = { testSampleText = it },
                                        viewModel = viewModel,
                                        onNavigateToCustomMessage = onNavigateToCustomMessage
                                    )
                                }

                                SettingsCategory.DETECTION -> {
                                    DetectionReliabilitySection(
                                        context = context,
                                        settings = settings,
                                        isServiceRunning = isServiceRunning,
                                        isIgnoringBattery = isIgnoringBattery,
                                        onServiceStarted = { isServiceRunning = true },
                                        viewModel = viewModel
                                    )
                                }

                                SettingsCategory.SECURITY -> {
                                    SecurityPrivacySection(
                                        settings = settings,
                                        intruderCount = intruderCount,
                                        onNavigateToAppLock = onNavigateToAppLock,
                                        onNavigateToIntruderLogs = onNavigateToIntruderLogs
                                    )
                                }

                                SettingsCategory.SYSTEM -> {
                                    AppearanceAndUpdateSection(
                                        context = context,
                                        settings = settings,
                                        updateState = updateState,
                                        viewModel = viewModel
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

@Composable
private fun SettingsHubRow(
    category: SettingsCategory,
    accentColor: Color,
    summary: String,
    pillText: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("settings_cat_${category.name.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(accentColor.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = category.icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(20.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = category.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        StatusPillBadge(
            text = pillText,
            color = accentColor,
            containerColor = accentColor.copy(alpha = 0.10f)
        )

        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "Open ${category.title}",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}
