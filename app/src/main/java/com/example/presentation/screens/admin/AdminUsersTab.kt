package com.example.presentation.screens.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.remote.AppFeatureFlags
import com.example.data.remote.CloudControlRepository
import com.example.data.remote.UserAccount
import com.example.ui.theme.AppSemanticColors
import com.example.ui.theme.BrandCoral
import com.example.ui.theme.BrandEmerald
import com.example.ui.theme.BrandIndigo
import com.example.util.AdminAuthManager
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun AdminUsersTab(
    users: List<UserAccount>,
    repository: CloudControlRepository,
    onToggleBlock: (UserAccount, Boolean, String) -> Unit,
    onUpdateFeatureLocks: (UserAccount, List<String>) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf("ALL") } // ALL, ACTIVE, BLOCKED
    var selectedUserUid by remember { mutableStateOf<String?>(null) }

    val filteredUsers = remember(users, searchQuery, filterMode) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        users.filter { user ->
            val matchesFilter = when (filterMode) {
                "ACTIVE" -> !user.isBlocked()
                "BLOCKED" -> user.isBlocked()
                else -> true
            }
            val matchesQuery = q.isBlank() ||
                user.email.lowercase(Locale.ROOT).contains(q) ||
                user.displayName.lowercase(Locale.ROOT).contains(q) ||
                user.deviceSummary().lowercase(Locale.ROOT).contains(q) ||
                user.shopName.lowercase(Locale.ROOT).contains(q)
            matchesFilter && matchesQuery
        }
    }

    val selectedUser = remember(users, selectedUserUid) {
        users.firstOrNull { it.uid == selectedUserUid }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_user_search_input"),
                placeholder = { Text("Search email, name, shop or device...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ALL" to "All (${users.size})", "ACTIVE" to "Active", "BLOCKED" to "Blocked").forEach { (key, label) ->
                    FilterChip(
                        selected = filterMode == key,
                        onClick = { filterMode = key },
                        label = { Text(label, fontWeight = FontWeight.SemiBold) }
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (filteredUsers.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Text(
                            text = "No matching users found yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                }
            } else {
                items(filteredUsers, key = { it.uid }) { user ->
                    AdminUserRow(
                        user = user,
                        onClick = { selectedUserUid = user.uid }
                    )
                }
            }
        }
    }

    if (selectedUser != null) {
        AdminUserDetailSheet(
            user = selectedUser,
            repository = repository,
            onDismiss = { selectedUserUid = null },
            onToggleBlock = { blocked, reason ->
                onToggleBlock(selectedUser, blocked, reason)
            },
            onUpdateFeatureLocks = { locked ->
                onUpdateFeatureLocks(selectedUser, locked)
            }
        )
    }
}

@Composable
private fun AdminUserRow(
    user: UserAccount,
    onClick: () -> Unit
) {
    val isBlocked = user.isBlocked()
    val timeFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }
    val lastSeen = user.lastSeenAt?.toDate()?.let { timeFmt.format(it) } ?: "Recently"
    val initial = (user.displayName.ifBlank { user.email }).firstOrNull()?.uppercaseChar()?.toString() ?: "U"

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .testTag("admin_user_row_${user.uid}"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (isBlocked) BrandCoral.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
        )
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        if (isBlocked) BrandCoral.copy(alpha = 0.14f)
                        else BrandIndigo.copy(alpha = 0.14f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initial,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (isBlocked) AppSemanticColors.coralText else AppSemanticColors.indigoText
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = user.displayName.ifBlank { user.email },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (user.lockedFeatures.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Has locked features",
                            tint = AppSemanticColors.amberText,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Text(
                    text = user.email,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${user.deviceSummary()} • Android ${user.androidVersion} • v${user.appVersionName} (${user.appVersionCode})",
                    style = MaterialTheme.typography.labelSmall,
                    color = AppSemanticColors.indigoText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${user.loginCount} opens • Last: $lastSeen",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Surface(
                shape = RoundedCornerShape(50),
                color = (if (isBlocked) BrandCoral else BrandEmerald).copy(alpha = 0.14f)
            ) {
                Text(
                    text = if (isBlocked) "BLOCKED" else "ACTIVE",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (isBlocked) AppSemanticColors.coralText else AppSemanticColors.emeraldText,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AdminUserDetailSheet(
    user: UserAccount,
    repository: CloudControlRepository,
    onDismiss: () -> Unit,
    onToggleBlock: (Boolean, String) -> Unit,
    onUpdateFeatureLocks: (List<String>) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sessions by repository.observeUserSessions(user.uid).collectAsStateWithLifecycle(initialValue = emptyList())
    val timeFmt = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()) }

    val isOwnerAdmin = user.email.equals(AdminAuthManager.ADMIN_EMAIL, ignoreCase = true)
    var reasonNote by remember(user.uid, user.blockedReason) {
        mutableStateOf(user.blockedReason.orEmpty())
    }
    var pendingLocks by remember(user.uid, user.lockedFeatures) {
        mutableStateOf(user.lockedFeatures.toSet())
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = user.displayName.ifBlank { "User Account" },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = user.email,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Device Details Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.PhoneAndroid, contentDescription = null, modifier = Modifier.size(16.dp), tint = AppSemanticColors.indigoText)
                        Text("Device & Build Specs", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                    DetailLine("Device", "${user.deviceBrand} • ${user.deviceSummary()}")
                    DetailLine("Android", "v${user.androidVersion} (SDK ${user.sdkInt})")
                    DetailLine("App Build", "v${user.appVersionName} (code ${user.appVersionCode})")
                    DetailLine("Shop Name", user.shopName.ifBlank { "Not set" })
                    DetailLine("Locale", user.locale.ifBlank { "en-IN" })
                    DetailLine("Total Opens", "${user.loginCount}")
                    DetailLine("First Seen", user.createdAt?.toDate()?.let { timeFmt.format(it) } ?: "—")
                    DetailLine("Last Seen", user.lastSeenAt?.toDate()?.let { timeFmt.format(it) } ?: "—")
                }
            }

            // Access Control (Block / Unblock)
            if (!isOwnerAdmin) {
                HorizontalDivider()
                Text(
                    text = "Access Control (Stealth)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold
                )
                OutlinedTextField(
                    value = reasonNote,
                    onValueChange = { reasonNote = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Internal note (never shown to user)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
                Button(
                    onClick = { onToggleBlock(!user.isBlocked(), reasonNote) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("admin_toggle_block_btn"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (user.isBlocked()) BrandEmerald else BrandCoral
                    )
                ) {
                    Icon(
                        imageVector = if (user.isBlocked()) Icons.Default.CheckCircle else Icons.Default.Block,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (user.isBlocked()) "Restore User Access" else "Block User From App",
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            // Future-Ready Per-User Feature Locks
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Per-User Feature Locks (Future-Ready)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Select features to lock specifically for this user account. Locks are stored securely in Firestore.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AppFeatureFlags.all.forEach { flag ->
                        val isLocked = pendingLocks.contains(flag.key)
                        FilterChip(
                            selected = isLocked,
                            onClick = {
                                pendingLocks = if (isLocked) pendingLocks - flag.key else pendingLocks + flag.key
                            },
                            label = {
                                Text(
                                    text = if (isLocked) "Locked: ${flag.label}" else flag.label,
                                    fontWeight = if (isLocked) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            leadingIcon = if (isLocked) {
                                { Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(14.dp)) }
                            } else null
                        )
                    }
                }
                if (pendingLocks != user.lockedFeatures.toSet()) {
                    Button(
                        onClick = { onUpdateFeatureLocks(pendingLocks.toList().sorted()) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("admin_save_feature_locks_btn"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Save Feature Locks", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Session History
            HorizontalDivider()
            Text(
                text = "Recent Login & Open Logs (${sessions.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold
            )
            if (sessions.isEmpty()) {
                Text(
                    text = "No session logs recorded yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                sessions.take(15).forEach { log ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = log.eventType,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${log.deviceSummary} • v${log.appVersionName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = log.createdAt?.toDate()?.let { timeFmt.format(it) } ?: "Now",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
