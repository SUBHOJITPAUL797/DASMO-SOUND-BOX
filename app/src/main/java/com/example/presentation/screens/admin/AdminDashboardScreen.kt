package com.example.presentation.screens.admin

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.data.remote.AppReleaseConfig
import com.example.data.remote.CloudControlRepository
import com.example.data.remote.ShareEvent
import com.example.data.remote.ShareMethod
import com.example.data.remote.UserAccount
import com.example.ui.components.ThreeDTactileCard
import com.example.ui.theme.AppSemanticColors
import com.example.ui.theme.BrandAmber
import com.example.ui.theme.BrandCoral
import com.example.ui.theme.BrandEmerald
import com.example.ui.theme.BrandIndigo
import com.example.util.AdminAuthManager
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun AdminDashboardScreen(
    repository: CloudControlRepository,
    onBack: () -> Unit
) {
    val isAdmin = remember { AdminAuthManager.isCurrentUserAdmin() }
    LaunchedEffect(isAdmin) {
        if (!isAdmin) onBack()
    }
    if (!isAdmin) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val users by repository.observeAllUsers().collectAsStateWithLifecycle(initialValue = emptyList())
    val shareEvents by repository.observeShareEvents().collectAsStateWithLifecycle(initialValue = emptyList())
    val releaseConfig by repository.observeReleaseConfig().collectAsStateWithLifecycle(initialValue = null)

    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        "Overview" to Icons.Default.Dashboard,
        "Users (${users.size})" to Icons.Default.Group,
        "Control" to Icons.Default.SystemUpdate
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("admin_back_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(BrandIndigo.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.AdminPanelSettings,
                                contentDescription = null,
                                tint = AppSemanticColors.indigoText,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Command Center",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Owner-only console • ${AdminAuthManager.ADMIN_EMAIL}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }

                    TabRow(
                        selectedTabIndex = selectedTab,
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        tabs.forEachIndexed { index, (label, icon) ->
                            Tab(
                                selected = selectedTab == index,
                                onClick = { selectedTab = index },
                                modifier = Modifier.testTag("admin_tab_$index"),
                                text = {
                                    Text(
                                        text = label,
                                        fontWeight = if (selectedTab == index) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 12.sp,
                                        maxLines = 1
                                    )
                                },
                                icon = {
                                    Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> AdminOverviewTab(
                    users = users,
                    shareEvents = shareEvents,
                    releaseConfig = releaseConfig
                )
                1 -> AdminUsersTab(
                    users = users,
                    repository = repository,
                    onToggleBlock = { user, blocked, reason ->
                        scope.launch {
                            val result = repository.setUserAccessStatus(user.uid, blocked, reason)
                            Toast.makeText(
                                context,
                                if (result.isSuccess) {
                                    if (blocked) "Access restricted for ${user.email}" else "Access restored for ${user.email}"
                                } else {
                                    result.exceptionOrNull()?.message ?: "Update failed"
                                },
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onUpdateFeatureLocks = { user, locked ->
                        scope.launch {
                            val result = repository.updateUserLockedFeatures(user.uid, locked)
                            Toast.makeText(
                                context,
                                if (result.isSuccess) "Feature locks updated" else "Failed to update feature locks",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                )
                2 -> AdminReleaseTab(
                    currentConfig = releaseConfig ?: AppReleaseConfig(),
                    onSaveConfig = { updated ->
                        scope.launch {
                            val result = repository.saveReleaseConfig(updated)
                            Toast.makeText(
                                context,
                                if (result.isSuccess) "Control config published live!" else (result.exceptionOrNull()?.message ?: "Publish failed"),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun AdminOverviewTab(
    users: List<UserAccount>,
    shareEvents: List<ShareEvent>,
    releaseConfig: AppReleaseConfig?
) {
    val activeCount = users.count { !it.isBlocked() }
    val blockedCount = users.count { it.isBlocked() }
    val latestCode = releaseConfig?.latestVersionCode ?: BuildConfig.VERSION_CODE
    val outdatedCount = users.count { it.appVersionCode < latestCode }
    val apkShares = shareEvents.count { it.shareMethod == ShareMethod.APK }
    val linkShares = shareEvents.count { it.shareMethod == ShareMethod.LINK }

    val versionGroups = remember(users) {
        users.groupBy { "v${it.appVersionName.ifBlank { "?" }} (${it.appVersionCode})" }
            .entries
            .sortedByDescending { it.value.size }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    modifier = Modifier.weight(1f),
                    title = "Total Users",
                    value = "${users.size}",
                    subtitle = "$activeCount active",
                    icon = Icons.Default.VerifiedUser,
                    accent = AppSemanticColors.indigoText
                )
                MetricTile(
                    modifier = Modifier.weight(1f),
                    title = "Blocked",
                    value = "$blockedCount",
                    subtitle = if (blockedCount == 0) "None restricted" else "Access paused",
                    icon = Icons.Default.Block,
                    accent = if (blockedCount > 0) AppSemanticColors.coralText else AppSemanticColors.emeraldText
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    modifier = Modifier.weight(1f),
                    title = "Outdated",
                    value = "$outdatedCount",
                    subtitle = "Below build $latestCode",
                    icon = Icons.Default.SystemUpdate,
                    accent = if (outdatedCount > 0) AppSemanticColors.amberText else AppSemanticColors.emeraldText
                )
                MetricTile(
                    modifier = Modifier.weight(1f),
                    title = "Shares",
                    value = "${shareEvents.size}",
                    subtitle = "$linkShares link • $apkShares APK",
                    icon = Icons.Default.Share,
                    accent = BrandEmerald
                )
            }
        }

        item {
            ThreeDTactileCard(
                containerColor = MaterialTheme.colorScheme.surface,
                depthColor = MaterialTheme.colorScheme.outline,
                cornerRadius = 20.dp,
                depthDp = 2.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Live System Status",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold
                    )
                    val appEnabled = releaseConfig?.appEnabled ?: true
                    val forceEnabled = releaseConfig?.forceUpdateEnabled ?: false
                    val discontinued = releaseConfig?.discontinuedVersions.orEmpty()
                    StatusSummaryLine("Global App Access", if (appEnabled) "LIVE" else "MAINTENANCE", if (appEnabled) AppSemanticColors.emeraldText else AppSemanticColors.coralText)
                    StatusSummaryLine("Force Update", if (forceEnabled) "ENABLED" else "OFF", if (forceEnabled) AppSemanticColors.amberText else MaterialTheme.colorScheme.onSurfaceVariant)
                    StatusSummaryLine("Min Supported Build", "${releaseConfig?.minSupportedVersionCode ?: 1}", AppSemanticColors.indigoText)
                    StatusSummaryLine("Discontinued Builds", if (discontinued.isEmpty()) "None" else discontinued.joinToString(", "), if (discontinued.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else AppSemanticColors.coralText)
                }
            }
        }

        if (versionGroups.isNotEmpty()) {
            item {
                ThreeDTactileCard(
                    containerColor = MaterialTheme.colorScheme.surface,
                    depthColor = MaterialTheme.colorScheme.outline,
                    cornerRadius = 20.dp,
                    depthDp = 2.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Installed Version Breakdown",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold
                        )
                        val total = users.size.coerceAtLeast(1)
                        versionGroups.forEach { (versionLabel, list) ->
                            val ratio = list.size.toFloat() / total.toFloat()
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(versionLabel, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                    Text("${list.size} (${(ratio * 100).toInt()}%)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                LinearProgressIndicator(
                                    progress = { ratio },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = BrandIndigo
                                )
                            }
                        }
                    }
                }
            }
        }

        if (shareEvents.isNotEmpty()) {
            item {
                Text(
                    text = "Recent Shares",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(shareEvents.take(15), key = { it.id }) { event ->
                val timeFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }
                val timeText = event.createdAt?.toDate()?.let { timeFmt.format(it) } ?: "Just now"
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = event.email.ifBlank { event.userId },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                text = "v${event.appVersionName} • $timeText",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = (if (event.shareMethod == ShareMethod.APK) BrandEmerald else BrandIndigo).copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = event.shareMethod,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (event.shareMethod == ShareMethod.APK) AppSemanticColors.emeraldText else AppSemanticColors.indigoText,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color
) {
    ThreeDTactileCard(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        depthColor = accent.copy(alpha = 0.25f),
        borderColor = accent.copy(alpha = 0.25f),
        cornerRadius = 20.dp,
        depthDp = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            }
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
            Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StatusSummaryLine(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(0.dp))
        Text(value, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = valueColor)
    }
}
