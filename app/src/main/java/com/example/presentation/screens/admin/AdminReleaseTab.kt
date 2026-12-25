package com.example.presentation.screens.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Publish
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.remote.AppReleaseConfig
import com.example.ui.components.ThreeDTactileCard
import com.example.ui.theme.AppSemanticColors
import com.example.ui.theme.BrandCoral
import com.example.ui.theme.BrandEmerald
import com.example.ui.theme.BrandIndigo

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminReleaseTab(
    currentConfig: AppReleaseConfig,
    onSaveConfig: (AppReleaseConfig) -> Unit
) {
    var latestVersionCode by remember(currentConfig) { mutableStateOf(currentConfig.latestVersionCode.toString()) }
    var latestVersionName by remember(currentConfig) { mutableStateOf(currentConfig.latestVersionName) }
    var minSupportedCode by remember(currentConfig) { mutableStateOf(currentConfig.minSupportedVersionCode.toString()) }
    var forceUpdateEnabled by remember(currentConfig) { mutableStateOf(currentConfig.forceUpdateEnabled) }
    var appEnabled by remember(currentConfig) { mutableStateOf(currentConfig.appEnabled) }
    var discontinuedVersions by remember(currentConfig) { mutableStateOf(currentConfig.discontinuedVersions.sorted()) }
    var newDiscontinuedInput by remember { mutableStateOf("") }
    var updateTitle by remember(currentConfig) { mutableStateOf(currentConfig.updateTitle) }
    var updateMessage by remember(currentConfig) { mutableStateOf(currentConfig.updateMessage) }
    var shareUrl by remember(currentConfig) { mutableStateOf(currentConfig.shareUrl) }
    var apkDownloadUrl by remember(currentConfig) { mutableStateOf(currentConfig.apkDownloadUrl) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Global Kill Switch & Force Update Toggles
        item {
            ThreeDTactileCard(
                containerColor = MaterialTheme.colorScheme.surface,
                depthColor = if (!appEnabled) BrandCoral.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline,
                borderColor = if (!appEnabled) BrandCoral.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline,
                cornerRadius = 22.dp,
                depthDp = 2.dp
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Global Access Switch",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("App Enabled for All Users", fontWeight = FontWeight.Bold)
                            Text(
                                text = if (appEnabled) "Users can open normally" else "Non-admin users see Maintenance screen",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (appEnabled) AppSemanticColors.emeraldText else AppSemanticColors.coralText
                            )
                        }
                        Switch(
                            checked = appEnabled,
                            onCheckedChange = { appEnabled = it },
                            modifier = Modifier.testTag("admin_app_enabled_switch"),
                            colors = SwitchDefaults.colors(checkedTrackColor = BrandEmerald)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Force Update Older Versions", fontWeight = FontWeight.Bold)
                            Text(
                                text = "Hard-blocks builds below Latest Version Code",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = forceUpdateEnabled,
                            onCheckedChange = { forceUpdateEnabled = it },
                            modifier = Modifier.testTag("admin_force_update_switch"),
                            colors = SwitchDefaults.colors(checkedTrackColor = BrandIndigo)
                        )
                    }
                }
            }
        }

        // Version Numbers
        item {
            ThreeDTactileCard(
                containerColor = MaterialTheme.colorScheme.surface,
                depthColor = MaterialTheme.colorScheme.outline,
                cornerRadius = 22.dp,
                depthDp = 2.dp
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Version Enforcement",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold
                        )
                        OutlinedButton(
                            onClick = {
                                latestVersionCode = BuildConfig.VERSION_CODE.toString()
                                latestVersionName = BuildConfig.VERSION_NAME
                                minSupportedCode = BuildConfig.VERSION_CODE.toString()
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Use v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = latestVersionCode,
                            onValueChange = { latestVersionCode = it.filter(Char::isDigit) },
                            modifier = Modifier.weight(1f),
                            label = { Text("Latest Code") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp)
                        )
                        OutlinedTextField(
                            value = latestVersionName,
                            onValueChange = { latestVersionName = it },
                            modifier = Modifier.weight(1f),
                            label = { Text("Latest Name") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp)
                        )
                    }
                    OutlinedTextField(
                        value = minSupportedCode,
                        onValueChange = { minSupportedCode = it.filter(Char::isDigit) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Minimum Supported Build Code") },
                        supportingText = { Text("Any build strictly below this is hard-blocked until updated.") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                }
            }
        }

        // Discontinued Versions List
        item {
            ThreeDTactileCard(
                containerColor = MaterialTheme.colorScheme.surface,
                depthColor = MaterialTheme.colorScheme.outline,
                cornerRadius = 22.dp,
                depthDp = 2.dp
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Discontinued Build Codes",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "Totally disable specific older build codes so users cannot open them.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newDiscontinuedInput,
                            onValueChange = { newDiscontinuedInput = it.filter(Char::isDigit) },
                            modifier = Modifier.weight(1f),
                            label = { Text("Build code (e.g. 12)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp)
                        )
                        Button(
                            onClick = {
                                val code = newDiscontinuedInput.toIntOrNull()
                                if (code != null && code > 0 && !discontinuedVersions.contains(code)) {
                                    discontinuedVersions = (discontinuedVersions + code).sorted()
                                    newDiscontinuedInput = ""
                                }
                            },
                            modifier = Modifier.height(52.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Add discontinued build")
                        }
                    }
                    if (discontinuedVersions.isEmpty()) {
                        Text(
                            text = "No builds discontinued yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            discontinuedVersions.forEach { code ->
                                InputChip(
                                    selected = true,
                                    onClick = { discontinuedVersions = discontinuedVersions - code },
                                    label = { Text("Build $code", fontWeight = FontWeight.Bold) },
                                    trailingIcon = {
                                        Icon(Icons.Default.Close, contentDescription = "Remove build $code", modifier = Modifier.size(16.dp))
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Update Copy & Share Links
        item {
            ThreeDTactileCard(
                containerColor = MaterialTheme.colorScheme.surface,
                depthColor = MaterialTheme.colorScheme.outline,
                cornerRadius = 22.dp,
                depthDp = 2.dp
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Update Message & Share URLs",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold
                    )
                    OutlinedTextField(
                        value = updateTitle,
                        onValueChange = { updateTitle = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Update Dialog Title") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                    OutlinedTextField(
                        value = updateMessage,
                        onValueChange = { updateMessage = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Update / Maintenance Message") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(14.dp)
                    )
                    OutlinedTextField(
                        value = shareUrl,
                        onValueChange = { shareUrl = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Public Share Link URL") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                    OutlinedTextField(
                        value = apkDownloadUrl,
                        onValueChange = { apkDownloadUrl = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Direct APK Download URL (optional)") },
                        placeholder = { Text("https://.../app-release.apk") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                }
            }
        }

        item {
            Button(
                onClick = {
                    val updated = AppReleaseConfig(
                        latestVersionCode = latestVersionCode.toIntOrNull()?.coerceIn(1, 100000) ?: BuildConfig.VERSION_CODE,
                        latestVersionName = latestVersionName.trim().ifBlank { BuildConfig.VERSION_NAME },
                        minSupportedVersionCode = minSupportedCode.toIntOrNull()?.coerceIn(0, 100000) ?: 1,
                        forceUpdateEnabled = forceUpdateEnabled,
                        appEnabled = appEnabled,
                        discontinuedVersions = discontinuedVersions,
                        updateTitle = updateTitle.trim().ifBlank { "Update Required" },
                        updateMessage = updateMessage.trim(),
                        shareUrl = shareUrl.trim(),
                        apkDownloadUrl = apkDownloadUrl.trim()
                    )
                    onSaveConfig(updated)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("admin_publish_config_btn"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BrandIndigo)
            ) {
                Icon(Icons.Default.Publish, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Publish Control Config", fontWeight = FontWeight.Bold, color = Color.White)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
