package com.example.presentation.screens.kiosk

import android.app.Activity
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.BatteryManager
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.domain.model.AnnouncementStatus
import com.example.presentation.screens.home.AudioEqualizerWave
import com.example.presentation.screens.home.HomeViewModel
import com.example.ui.theme.LocalIsDarkTheme
import com.example.util.AnnouncementHelper
import com.example.util.BluetoothHelper
import com.example.util.QrCodeGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Pure Monochrome Pitch-Black AMOLED Palette (0x000000 keeps OLED/AMOLED subpixels completely OFF)
private val AmoledBlack = Color(0xFF000000)
private val AmoledHairline = Color(0xFF1F1F23)
private val AmoledBorderActive = Color(0xFF3F3F46)
private val AmoledTextPrimary = Color(0xFFF4F4F5)
private val AmoledTextMuted = Color(0xFF71717A)
private val AmoledTextSubtle = Color(0xFF52525B)
private val AmoledLiveDot = Color(0xFF22C55E) // Single tiny status dot for instant live readability

private enum class KioskCenterMode {
    LATEST_PAYMENT,
    QR_COUNTER
}

private enum class KioskSpeechAction {
    IDLE,
    REPLAYING_PAYMENT,
    SPEAKING_SUMMARY
}

private enum class KioskBatteryNoticeState {
    PENDING_SETTINGS,
    VISIBLE,
    DISMISSED
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KioskScreen(
    onExit: () -> Unit,
    viewModel: HomeViewModel = viewModel()
) {
    val context = LocalContext.current
    val view = LocalView.current
    val isAppDarkTheme = LocalIsDarkTheme.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var speechAction by remember { mutableStateOf(KioskSpeechAction.IDLE) }
    var centerMode by remember { mutableStateOf(KioskCenterMode.LATEST_PAYMENT) }
    var showScannerDialog by remember { mutableStateOf(false) }
    var ecoDimEnabled by remember { mutableStateOf(false) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var currentTime by remember { mutableStateOf("") }
    var isBtConnected by remember { mutableStateOf(BluetoothHelper.isBluetoothAudioConnected(context)) }
    var batteryPercent by remember { mutableIntStateOf(-1) }
    var isCharging by remember { mutableStateOf(false) }
    var pixelShiftStep by remember { mutableIntStateOf(0) }
    val isSpeaking = speechAction != KioskSpeechAction.IDLE

    // Subtle 0-3dp OLED burn-in protection shift pattern
    val shiftX = when (pixelShiftStep % 4) { 1 -> 2.dp; 2 -> 0.dp; 3 -> (-2).dp; else -> 0.dp }
    val shiftY = when (pixelShiftStep % 4) { 1 -> 1.dp; 2 -> 2.dp; 3 -> 1.dp; else -> 0.dp }

    // Keep screen awake AND enforce light-on-black system bar icons while in AMOLED Kiosk mode
    DisposableEffect(view, isAppDarkTheme) {
        val window = (context as? Activity)?.window
        val originalBrightness = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val insetsController = if (window != null && !view.isInEditMode) {
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        } else null

        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window?.let { w ->
                val attrs = w.attributes
                attrs.screenBrightness = originalBrightness
                w.attributes = attrs
            }
            insetsController?.apply {
                isAppearanceLightStatusBars = !isAppDarkTheme
                isAppearanceLightNavigationBars = !isAppDarkTheme
            }
        }
    }

    // Apply Eco Dim brightness cleanly (lowers screen power while keeping audio active)
    LaunchedEffect(ecoDimEnabled) {
        val window = (context as? Activity)?.window ?: return@LaunchedEffect
        val attrs = window.attributes
        attrs.screenBrightness = if (ecoDimEnabled) 0.14f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = attrs
    }

    // Live clock, battery %, Bluetooth status, and subtle OLED pixel-shift ticker
    LaunchedEffect(Unit) {
        val timeFormat = SimpleDateFormat("hh:mm:ss a • EEE, dd MMM", Locale.getDefault())
        var tick = 0
        while (true) {
            currentTime = timeFormat.format(Date())
            if (tick % 3 == 0) {
                isBtConnected = BluetoothHelper.isBluetoothAudioConnected(context)
            }
            if (tick % 15 == 0) {
                val batteryStatus = runCatching {
                    context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                }.getOrNull()
                if (batteryStatus != null) {
                    val level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    if (level >= 0 && scale > 0) {
                        batteryPercent = (level * 100) / scale
                    }
                    val status = batteryStatus.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL
                }
            }
            if (tick % 60 == 0 && tick > 0) {
                pixelShiftStep = (pixelShiftStep + 1) % 4
            }
            tick++
            delay(1000)
        }
    }

    // QR bitmap generation
    LaunchedEffect(uiState.appSettings.shopUpiId, uiState.appSettings.shopName) {
        val upiId = uiState.appSettings.shopUpiId
        if (upiId.isNotBlank()) {
            val url = QrCodeGenerator.generateUpiUrl(upiId, uiState.appSettings.shopName)
            withContext(Dispatchers.Default) {
                qrBitmap = QrCodeGenerator.createQrBitmap(url, 460)
            }
        } else {
            qrBitmap = null
            centerMode = KioskCenterMode.LATEST_PAYMENT
        }
    }

    val latestTx = uiState.recentTransactions.firstOrNull { it.status == AnnouncementStatus.ANNOUNCED.name }
    val batteryNoticeState = when {
        !uiState.isLoaded -> KioskBatteryNoticeState.PENDING_SETTINGS
        !uiState.appSettings.hasSeenKioskBatteryNotice -> KioskBatteryNoticeState.VISIBLE
        else -> KioskBatteryNoticeState.DISMISSED
    }

    if (batteryNoticeState == KioskBatteryNoticeState.VISIBLE) {
        KioskBatteryNoticeDialog(
            onDismiss = { viewModel.markKioskBatteryNoticeSeen() }
        )
    }

    if (showScannerDialog) {
        KioskQrScannerDialog(
            onDismiss = { showScannerDialog = false }
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = AmoledBlack,
        topBar = {
            Column(modifier = Modifier.background(AmoledBlack)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = AmoledBlack,
                        titleContentColor = AmoledTextPrimary,
                        navigationIconContentColor = AmoledTextPrimary,
                        actionIconContentColor = AmoledTextPrimary
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = onExit,
                            modifier = Modifier.testTag("kiosk_exit_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Exit Kiosk")
                        }
                    },
                    title = {
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(AmoledLiveDot)
                                )
                                Text(
                                    text = "Kiosk Stand",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = AmoledTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "PITCH-BLACK OLED",
                                color = AmoledTextSubtle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.8.sp
                            )
                        }
                    },
                    actions = {
                        // Eco Dim Toggle (saves even more battery on long shifts)
                        IconButton(
                            onClick = { ecoDimEnabled = !ecoDimEnabled },
                            modifier = Modifier.testTag("kiosk_eco_dim_btn")
                        ) {
                            Icon(
                                imageVector = if (ecoDimEnabled) Icons.Default.BrightnessLow else Icons.Default.BrightnessMedium,
                                contentDescription = if (ecoDimEnabled) "Disable eco dim" else "Enable eco dim",
                                tint = if (ecoDimEnabled) AmoledTextMuted else AmoledTextPrimary
                            )
                        }

                        // Built-in QR Scanner shortcut in top bar
                        IconButton(
                            onClick = { showScannerDialog = true },
                            modifier = Modifier.testTag("kiosk_top_scan_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.QrCodeScanner,
                                contentDescription = "Scan QR code",
                                tint = AmoledTextPrimary
                            )
                        }

                        // Show Shop QR toggle when merchant UPI ID is configured
                        if (uiState.appSettings.shopUpiId.isNotBlank()) {
                            IconButton(
                                onClick = {
                                    centerMode = if (centerMode == KioskCenterMode.QR_COUNTER) {
                                        KioskCenterMode.LATEST_PAYMENT
                                    } else {
                                        KioskCenterMode.QR_COUNTER
                                    }
                                },
                                modifier = Modifier.testTag("kiosk_qr_toggle_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.QrCode,
                                    contentDescription = if (centerMode == KioskCenterMode.QR_COUNTER) "Show Latest Payment" else "Show Shop QR",
                                    tint = if (centerMode == KioskCenterMode.QR_COUNTER) AmoledTextPrimary else AmoledTextMuted
                                )
                            }
                        }
                    }
                )
                HorizontalDivider(thickness = 1.dp, color = AmoledHairline)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AmoledBlack)
                .padding(padding)
                .offset(x = shiftX, y = shiftY)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Minimal Monochrome Status Strip: Shop + Audio + Battery %
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = AmoledBlack,
                        border = BorderStroke(1.dp, AmoledHairline)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Storefront,
                                contentDescription = null,
                                tint = AmoledTextMuted,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = uiState.appSettings.shopName.ifBlank { "My Shop" },
                                color = AmoledTextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = AmoledBlack,
                        border = BorderStroke(1.dp, AmoledHairline)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (isBtConnected) Icons.Default.Bluetooth else Icons.Default.BluetoothDisabled,
                                contentDescription = if (isBtConnected) "Bluetooth speaker connected" else "Phone speaker active",
                                tint = if (isBtConnected) AmoledTextPrimary else AmoledTextMuted,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (isBtConnected) "BT" else "Speaker",
                                color = if (isBtConnected) AmoledTextPrimary else AmoledTextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    if (batteryPercent >= 0) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = AmoledBlack,
                            border = BorderStroke(1.dp, AmoledHairline)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = if (isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
                                    contentDescription = if (isCharging) "Battery charging" else "Battery level",
                                    tint = AmoledTextMuted,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "$batteryPercent%",
                                    color = AmoledTextMuted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }

                Text(
                    text = currentTime,
                    color = AmoledTextSubtle,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Monospace
                )
            }

            Spacer(Modifier.height(12.dp))

            // Center Display: Pure Pitch-Black Monochrome Payment Hero or Compact Shop QR
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = centerMode == KioskCenterMode.QR_COUNTER && qrBitmap != null,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("kiosk_qr_card"),
                        shape = RoundedCornerShape(26.dp),
                        color = AmoledBlack,
                        border = BorderStroke(1.dp, AmoledHairline)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = uiState.appSettings.shopName.ifBlank { "My Shop" },
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleLarge,
                                color = AmoledTextPrimary
                            )
                            Text(
                                text = uiState.appSettings.shopUpiId,
                                color = AmoledTextMuted,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(Modifier.height(4.dp))
                            // Tight quiet-zone ONLY around the QR code so ~85% of pixels stay #000000
                            qrBitmap?.let { bmp ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color.White)
                                        .padding(8.dp)
                                ) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "UPI QR Code",
                                        modifier = Modifier.size(196.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Scan with PhonePe, GPay, Paytm, BHIM",
                                color = AmoledTextMuted,
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = centerMode == KioskCenterMode.LATEST_PAYMENT,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("kiosk_payment_card"),
                        shape = RoundedCornerShape(28.dp),
                        color = AmoledBlack,
                        border = BorderStroke(1.dp, AmoledHairline)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (latestTx != null) AmoledLiveDot else AmoledTextSubtle)
                                )
                                Text(
                                    text = "LATEST PAYMENT RECEIVED",
                                    color = AmoledTextMuted,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 11.sp,
                                    letterSpacing = 1.4.sp
                                )
                                if (isSpeaking) {
                                    AudioEqualizerWave(isPlaying = true, tintColor = AmoledTextPrimary)
                                }
                            }

                            if (latestTx != null) {
                                Text(
                                    text = "₹${String.format(Locale.US, "%,.2f", latestTx.amount)}",
                                    color = AmoledTextPrimary,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 54.sp,
                                    fontFamily = FontFamily.SansSerif
                                )

                                latestTx.payerName?.takeIf { it.isNotBlank() }?.let { name ->
                                    Text(
                                        text = name,
                                        color = AmoledTextMuted,
                                        fontWeight = FontWeight.SemiBold,
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = latestTx.sourceAppName,
                                        color = AmoledTextSubtle,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    latestTx.refId?.takeIf { it.isNotBlank() }?.let { ref ->
                                        Text(
                                            text = "•",
                                            color = AmoledTextSubtle,
                                            fontSize = 12.sp
                                        )
                                        Text(
                                            text = "UTR $ref",
                                            color = AmoledTextSubtle,
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = "₹0.00",
                                    color = Color(0xFF27272A),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 50.sp
                                )
                                Text(
                                    text = "Waiting for incoming payment",
                                    color = AmoledTextMuted,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    text = "Pixels kept #000000 pitch-black to save battery",
                                    color = AmoledTextSubtle,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Bottom Section: Pure Monochrome Summary Bar + Action Buttons (Replay, Report, Scan QR)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = AmoledBlack,
                    border = BorderStroke(1.dp, AmoledHairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "TODAY'S TOTAL",
                                color = AmoledTextSubtle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            )
                            Text(
                                text = "₹${String.format(Locale.US, "%,.2f", uiState.todayTotalAmount)}",
                                color = AmoledTextPrimary,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = AmoledBlack,
                            border = BorderStroke(1.dp, AmoledHairline)
                        ) {
                            Text(
                                text = "${uiState.todayTransactionCount} Payments",
                                color = AmoledTextMuted,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                // Pure Pitch-Black Outlined Action Buttons (Replay • Day Report • Scan)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val replayEnabled = latestTx != null && !isSpeaking
                    OutlinedButton(
                        onClick = {
                            if (latestTx != null && speechAction == KioskSpeechAction.IDLE) {
                                scope.launch {
                                    speechAction = KioskSpeechAction.REPLAYING_PAYMENT
                                    try {
                                        AnnouncementHelper.replayTransaction(context, latestTx)
                                    } finally {
                                        speechAction = KioskSpeechAction.IDLE
                                    }
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("kiosk_replay_btn"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (replayEnabled) AmoledBorderActive else AmoledHairline
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = AmoledBlack,
                            contentColor = AmoledTextPrimary,
                            disabledContainerColor = AmoledBlack,
                            disabledContentColor = AmoledTextSubtle
                        ),
                        enabled = replayEnabled
                    ) {
                        Icon(
                            Icons.Default.Replay,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "Replay",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            if (speechAction == KioskSpeechAction.IDLE) {
                                scope.launch {
                                    speechAction = KioskSpeechAction.SPEAKING_SUMMARY
                                    try {
                                        AnnouncementHelper.announceDaySummary(
                                            context,
                                            uiState.todayTransactionCount,
                                            uiState.todayTotalAmount
                                        )
                                    } finally {
                                        speechAction = KioskSpeechAction.IDLE
                                    }
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("kiosk_day_report_btn"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (!isSpeaking) AmoledBorderActive else AmoledHairline
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = AmoledBlack,
                            contentColor = AmoledTextPrimary,
                            disabledContainerColor = AmoledBlack,
                            disabledContentColor = AmoledTextSubtle
                        ),
                        enabled = !isSpeaking
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "Report",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = { showScannerDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("kiosk_scan_qr_btn"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, AmoledBorderActive),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = AmoledBlack,
                            contentColor = AmoledTextPrimary
                        )
                    ) {
                        Icon(
                            Icons.Default.QrCodeScanner,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "Scan",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KioskBatteryNoticeDialog(
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("kiosk_battery_warning_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = AmoledBlack,
            border = BorderStroke(1.dp, AmoledBorderActive)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .border(1.dp, AmoledBorderActive, CircleShape)
                        .background(AmoledBlack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.BatteryChargingFull,
                        contentDescription = null,
                        tint = AmoledTextPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Text(
                    text = "Pitch-Black AMOLED Mode",
                    color = AmoledTextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "Kiosk Stand uses pure #000000 monochrome pixels so AMOLED/OLED screens turn off unused pixels and save maximum battery.",
                    color = AmoledTextMuted,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AmoledBlack,
                    border = BorderStroke(1.dp, AmoledHairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Tip: Use the Eco Dim button at the top bar during long shifts, or plug in a charger on LCD phones.",
                        color = AmoledTextMuted,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("kiosk_battery_warning_confirm_btn"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, AmoledTextPrimary),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = AmoledBlack,
                        contentColor = AmoledTextPrimary
                    )
                ) {
                    Text(
                        text = "Got it, Continue",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}
