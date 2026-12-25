package com.example.presentation.screens.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Engineering
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.data.remote.AppReleaseConfig
import com.example.ui.components.Floating3DObjectBox
import com.example.ui.components.ThreeDTactileCard
import com.example.ui.theme.AppSemanticColors
import com.example.ui.theme.BrandAmber
import com.example.ui.theme.BrandCoral
import com.example.ui.theme.BrandIndigo
import com.example.util.AppShareHelper
import com.example.util.update.AppUpdateInfo
import com.example.util.update.AppUpdateManager
import com.example.util.update.UpdateStatus
import kotlinx.coroutines.launch
import java.io.File

/**
 * Neutral account unavailable screen for blocked accounts.
 * Intentionally avoids any mention of bans, kicks, or admin systems.
 */
@Composable
fun AccountUnavailableScreen(
    email: String?,
    onSwitchAccount: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    )
                )
            )
            .statusBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        ThreeDTactileCard(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            depthColor = MaterialTheme.colorScheme.outline,
            cornerRadius = 26.dp,
            depthDp = 4.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(BrandAmber.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CloudOff,
                        contentDescription = "Account verification unavailable",
                        tint = AppSemanticColors.amberText,
                        modifier = Modifier.size(34.dp)
                    )
                }

                Text(
                    text = "Unable to Continue",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "We couldn't verify access for this Google account right now. Please try again later or sign in with another Google account.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 22.sp
                )

                if (!email.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = email,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                Button(
                    onClick = onSwitchAccount,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("switch_account_btn"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Logout,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Switch Google Account", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/**
 * Shown when global maintenance mode (`appEnabled == false`) is toggled from the control panel.
 */
@Composable
fun MaintenanceScreen(
    message: String,
    onSignOut: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        ThreeDTactileCard(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            depthColor = MaterialTheme.colorScheme.outline,
            cornerRadius = 26.dp,
            depthDp = 4.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Floating3DObjectBox(bobDistanceDp = 4f) {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(BrandIndigo.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Engineering,
                            contentDescription = "Scheduled Maintenance",
                            tint = AppSemanticColors.indigoText,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
                Text(
                    text = "Scheduled Maintenance",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = message.ifBlank {
                        "Dasmo SoundBox is undergoing a quick service upgrade. Please check back in a few minutes."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 22.sp
                )
                OutlinedButton(
                    onClick = onSignOut,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("maintenance_sign_out_btn"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Sign Out", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/**
 * Non-dismissible forced update screen when the installed version is discontinued
 * or below the minimum supported version.
 */
@Composable
fun ForceUpdateScreen(
    config: AppReleaseConfig,
    isDiscontinued: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val updateManager = remember { AppUpdateManager.getInstance() }

    var downloadStatus by remember { mutableStateOf<UpdateStatus>(UpdateStatus.Idle) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }

    val directApkUrl = config.apkDownloadUrl.trim()
    val fallbackWebUrl = config.shareUrl.trim().ifBlank { AppShareHelper.DEFAULT_SHARE_URL }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    )
                )
            )
            .statusBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        ThreeDTactileCard(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            depthColor = if (isDiscontinued) BrandCoral.copy(alpha = 0.35f) else BrandIndigo.copy(alpha = 0.3f),
            borderColor = if (isDiscontinued) BrandCoral.copy(alpha = 0.45f) else BrandIndigo.copy(alpha = 0.35f),
            cornerRadius = 28.dp,
            depthDp = 4.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Floating3DObjectBox(bobDistanceDp = 5f) {
                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .clip(CircleShape)
                            .background(
                                if (isDiscontinued) BrandCoral.copy(alpha = 0.14f)
                                else BrandIndigo.copy(alpha = 0.14f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.SystemUpdate,
                            contentDescription = "Update required",
                            tint = if (isDiscontinued) AppSemanticColors.coralText else AppSemanticColors.indigoText,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (isDiscontinued) BrandCoral.copy(alpha = 0.14f) else MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(
                        1.dp,
                        if (isDiscontinued) BrandCoral.copy(alpha = 0.3f) else BrandIndigo.copy(alpha = 0.25f)
                    )
                ) {
                    Text(
                        text = if (isDiscontinued) "VERSION DISCONTINUED" else "UPDATE REQUIRED",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isDiscontinued) AppSemanticColors.coralText else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        letterSpacing = 0.8.sp
                    )
                }

                Text(
                    text = config.updateTitle.ifBlank {
                        if (isDiscontinued) "This Version Is No Longer Supported" else "Update Required"
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = config.updateMessage.ifBlank {
                        "Please install the latest version (v${config.latestVersionName}) to continue using Dasmo SoundBox."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 22.sp
                )

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Installed: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Required: v${config.latestVersionName} (Build ${config.latestVersionCode})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = AppSemanticColors.emeraldText
                        )
                    }
                }

                when (val status = downloadStatus) {
                    is UpdateStatus.Downloading -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LinearProgressIndicator(
                                progress = { status.progressPercent / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            Text(
                                text = "Downloading update… ${status.progressPercent}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    is UpdateStatus.ReadyToInstall -> {
                        Button(
                            onClick = {
                                downloadedApk?.let { updateManager.installApk(context, it) }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("force_update_install_btn"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Install Update Now", fontWeight = FontWeight.Bold)
                        }
                    }

                    is UpdateStatus.Error -> {
                        Text(
                            text = status.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                    }

                    else -> Unit
                }

                if (downloadStatus !is UpdateStatus.Downloading && downloadStatus !is UpdateStatus.ReadyToInstall) {
                    if (directApkUrl.isNotBlank() && directApkUrl.endsWith(".apk", ignoreCase = true)) {
                        Button(
                            onClick = {
                                val info = AppUpdateInfo(
                                    currentVersion = BuildConfig.VERSION_NAME,
                                    currentVersionCode = BuildConfig.VERSION_CODE,
                                    latestVersion = config.latestVersionName,
                                    latestVersionCode = config.latestVersionCode,
                                    releaseTitle = config.updateTitle,
                                    changelog = config.updateMessage,
                                    publishedAt = "",
                                    htmlUrl = fallbackWebUrl,
                                    apkUrl = directApkUrl,
                                    apkName = "DASMO-SoundBox-v${config.latestVersionName}.apk",
                                    apkSizeBytes = 0L
                                )
                                scope.launch {
                                    downloadStatus = UpdateStatus.Downloading(info, 0, 0L, 0L)
                                    try {
                                        val file = updateManager.downloadApk(context, info) { progress ->
                                            downloadStatus = progress
                                        }
                                        downloadedApk = file
                                        downloadStatus = UpdateStatus.ReadyToInstall(info, file)
                                        updateManager.installApk(context, file)
                                    } catch (e: Exception) {
                                        downloadStatus = UpdateStatus.Error(
                                            e.localizedMessage ?: "Download failed. Try opening the link below."
                                        )
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("force_update_download_btn"),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BrandIndigo)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Download & Update APK", fontWeight = FontWeight.Bold)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val target = directApkUrl.ifBlank { fallbackWebUrl }
                            updateManager.openReleaseInBrowser(context, target)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("force_update_open_link_btn"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Get Latest Version", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
