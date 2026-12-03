package com.example.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.CachedServerLogEntity
import com.example.data.local.PendingSmsEntity
import com.example.sms.InboxSyncWindow
import com.example.ui.CompanionUiState
import com.example.ui.DashboardLogTab
import com.example.ui.components.SmsTimeFormatter
import com.example.ui.theme.MonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    state: CompanionUiState,
    onRefreshDashboard: () -> Unit,
    onRequestSmsPermissions: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onSelectLogTab: (DashboardLogTab) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectInboxWindow: (InboxSyncWindow) -> Unit,
    onSyncInboxNow: () -> Unit,
    onFlushPendingQueue: () -> Unit,
    onDeletePendingItem: (Long) -> Unit,
    onClearServerLogs: (clearStored: Boolean, clearUsed: Boolean, clearError: Boolean) -> Unit,
    onOpenChannelsTab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showClearLogsDialog by remember { mutableStateOf(false) }

    val query = state.searchQuery.trim()
    val filteredPending = remember(state.pendingQueue, query) {
        if (query.isEmpty()) state.pendingQueue
        else state.pendingQueue.filter {
            it.sender.contains(query, ignoreCase = true) ||
                it.message.contains(query, ignoreCase = true)
        }
    }
    val filteredStored = remember(state.storedLogs, query) {
        if (query.isEmpty()) state.storedLogs
        else state.storedLogs.filter {
            it.sender.contains(query, ignoreCase = true) ||
                it.message.contains(query, ignoreCase = true) ||
                it.timestamp.contains(query, ignoreCase = true)
        }
    }
    val filteredUsed = remember(state.usedLogs, query) {
        if (query.isEmpty()) state.usedLogs
        else state.usedLogs.filter {
            it.sender.contains(query, ignoreCase = true) ||
                it.message.contains(query, ignoreCase = true) ||
                it.timestamp.contains(query, ignoreCase = true)
        }
    }
    val filteredErrors = remember(state.errorLogs, query) {
        if (query.isEmpty()) state.errorLogs
        else state.errorLogs.filter {
            it.sender.contains(query, ignoreCase = true) ||
                it.message.contains(query, ignoreCase = true) ||
                it.reason.contains(query, ignoreCase = true)
        }
    }

    PullToRefreshBox(
        isRefreshing = state.isRefreshingDashboard,
        onRefresh = onRefreshDashboard,
        modifier = modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("dashboard_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "org_header") {
                OrganizationHeaderCard(
                    state = state,
                    onRefresh = onRefreshDashboard,
                    onOpenChannels = onOpenChannelsTab,
                )
            }

            if (state.cooldownSecondsRemaining > 0L) {
                item(key = "cooldown_banner") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dashboard_cooldown_banner"),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.HourglassTop,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = "Server rate limit active. Automatic retries paused for ${state.cooldownSecondsRemaining}s.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }

            if (!state.permissions.hasCoreSmsPermissions) {
                item(key = "sms_permission_banner") {
                    ReadinessBannerCard(
                        icon = Icons.Rounded.Security,
                        title = "Grant Phone SMS Permissions",
                        body = "Allow Receive SMS & Read SMS so this companion device can capture and sync filtered SMS alerts.",
                        actionLabel = "Grant Access",
                        onAction = onRequestSmsPermissions,
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        testTag = "dashboard_grant_sms_button",
                    )
                }
            } else if (!state.permissions.isBatteryUnrestricted) {
                item(key = "battery_banner") {
                    ReadinessBannerCard(
                        icon = Icons.Rounded.BatteryChargingFull,
                        title = "Enable 24/7 Background Reliability",
                        body = "Disable Battery Optimization so Android never pauses incoming SMS syncing overnight.",
                        actionLabel = "Disable Optimizer",
                        onAction = onRequestBatteryExemption,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        testTag = "dashboard_battery_button",
                    )
                }
            }

            item(key = "summary_stats") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SummaryStatCard(
                        label = "Stored",
                        count = state.analytics.storedCount,
                        accent = MaterialTheme.colorScheme.primary,
                        icon = Icons.Rounded.Inventory2,
                        selected = state.selectedLogTab == DashboardLogTab.STORED,
                        onClick = { onSelectLogTab(DashboardLogTab.STORED) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("stat_card_stored"),
                    )
                    SummaryStatCard(
                        label = "Used",
                        count = state.analytics.usedCount,
                        accent = MaterialTheme.colorScheme.secondary,
                        icon = Icons.Rounded.CheckCircle,
                        selected = state.selectedLogTab == DashboardLogTab.USED,
                        onClick = { onSelectLogTab(DashboardLogTab.USED) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("stat_card_used"),
                    )
                    SummaryStatCard(
                        label = "Errors",
                        count = state.analytics.errorCount,
                        accent = MaterialTheme.colorScheme.error,
                        icon = Icons.Rounded.ErrorOutline,
                        selected = state.selectedLogTab == DashboardLogTab.ERRORS,
                        onClick = { onSelectLogTab(DashboardLogTab.ERRORS) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("stat_card_errors"),
                    )
                }
            }

            item(key = "inbox_sync_card") {
                InboxSyncCard(
                    selectedWindow = state.selectedInboxWindow,
                    isSyncingInbox = state.isSyncingInbox,
                    isFlushingQueue = state.isFlushingQueue,
                    pendingCount = state.pendingQueue.size,
                    enabledChannelCount = state.prefs.enabledChannelCount,
                    cooldownActive = state.cooldownSecondsRemaining > 0L,
                    onSelectWindow = onSelectInboxWindow,
                    onSyncInboxNow = onSyncInboxNow,
                    onFlushQueue = onFlushPendingQueue,
                )
            }

            item(key = "log_tabs") {
                DashboardTabBar(
                    selectedTab = state.selectedLogTab,
                    pendingCount = state.analytics.pendingCount,
                    storedCount = state.analytics.storedCount,
                    usedCount = state.analytics.usedCount,
                    errorCount = state.analytics.errorCount,
                    onSelectTab = onSelectLogTab,
                )
            }

            item(key = "search_and_clear") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.search_logs_placeholder),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (state.searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { onSearchQueryChange("") },
                                    modifier = Modifier.minimumInteractiveComponentSize(),
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dashboard_search_input"),
                    )

                    FilledTonalButton(
                        onClick = { showClearLogsDialog = true },
                        enabled = !state.isClearingLogs && state.cooldownSecondsRemaining == 0L,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("dashboard_clear_logs_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = stringResource(R.string.action_clear_logs),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            when (state.selectedLogTab) {
                DashboardLogTab.PENDING -> {
                    if (filteredPending.isEmpty()) {
                        item(key = "empty_pending") {
                            EmptyLogsCard(
                                title = "Pending Queue Empty",
                                body = "All captured SMS alerts have been synced to the server. Offline or retryable messages appear here.",
                            )
                        }
                    } else {
                        items(filteredPending, key = { "pending_${it.id}" }) { item ->
                            PendingQueueCard(
                                item = item,
                                onDelete = { onDeletePendingItem(item.id) },
                            )
                        }
                    }
                }

                DashboardLogTab.STORED -> {
                    if (filteredStored.isEmpty()) {
                        item(key = "empty_stored") {
                            EmptyLogsCard(
                                title = "No Stored Logs",
                                body = "Synced SMS alerts waiting in Stored on your dashboard will appear here.",
                            )
                        }
                    } else {
                        items(filteredStored, key = { it.compositeId }) { log ->
                            ServerLogCard(log = log, accent = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                DashboardLogTab.USED -> {
                    if (filteredUsed.isEmpty()) {
                        item(key = "empty_used") {
                            EmptyLogsCard(
                                title = "No Used Logs",
                                body = "Verified and processed SMS alert logs from the server will appear here.",
                            )
                        }
                    } else {
                        items(filteredUsed, key = { it.compositeId }) { log ->
                            ServerLogCard(log = log, accent = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }

                DashboardLogTab.ERRORS -> {
                    if (filteredErrors.isEmpty()) {
                        item(key = "empty_errors") {
                            EmptyLogsCard(
                                title = "No Error Logs",
                                body = "Server-reported SMS parsing or verification errors will appear here with their reason.",
                            )
                        }
                    } else {
                        items(filteredErrors, key = { it.compositeId }) { log ->
                            ServerLogCard(log = log, accent = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }

    if (showClearLogsDialog) {
        ClearServerLogsDialog(
            storedCount = state.analytics.storedCount,
            usedCount = state.analytics.usedCount,
            errorCount = state.analytics.errorCount,
            onDismiss = { showClearLogsDialog = false },
            onConfirm = { clearStored, clearUsed, clearError ->
                showClearLogsDialog = false
                onClearServerLogs(clearStored, clearUsed, clearError)
            },
        )
    }
}

@Composable
private fun OrganizationHeaderCard(
    state: CompanionUiState,
    onRefresh: () -> Unit,
    onOpenChannels: () -> Unit,
) {
    val isLiveReady = state.permissions.hasCoreSmsPermissions && state.prefs.enabledChannelCount > 0
    val pulseTransition = rememberInfiniteTransition(label = "sync_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(950), RepeatMode.Reverse),
        label = "pulse_alpha",
    )

    val containerBg = Color(0xFF0D213B)
    val cobaltGlow = Color(0xFF2563EB).copy(alpha = 0.44f)
    val emeraldGlow = Color(0xFF10B981).copy(alpha = 0.28f)

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = containerBg,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(cobaltGlow, Color.Transparent),
                        center = Offset(size.width * 0.9f, size.height * 0.12f),
                        radius = size.width * 0.85f,
                    ),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(emeraldGlow, Color.Transparent),
                        center = Offset(size.width * 0.1f, size.height * 0.92f),
                        radius = size.width * 0.7f,
                    ),
                )
            },
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = Color.White.copy(alpha = 0.12f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        val dotColor = when {
                            state.cooldownSecondsRemaining > 0L -> Color(0xFFF87171)
                            isLiveReady -> Color(0xFF34D399).copy(alpha = pulseAlpha)
                            else -> Color(0xFFFBBF24)
                        }
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                        Text(
                            text = when {
                                state.cooldownSecondsRemaining > 0L -> "Cooldown ${state.cooldownSecondsRemaining}s"
                                isLiveReady -> "Connected · Live Sync Active"
                                !state.permissions.hasCoreSmsPermissions -> "SMS Permissions Needed"
                                else -> "Connected · Enable Channels"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                    }
                }

                IconButton(
                    onClick = onRefresh,
                    enabled = !state.isRefreshingDashboard,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("dashboard_refresh_button"),
                ) {
                    if (state.isRefreshingDashboard) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = Color.White,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh account logs",
                            tint = Color.White,
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = state.prefs.orgFullName.ifBlank { "Paired Companion Dashboard" },
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (state.prefs.orgEmail.isNotBlank()) {
                    Text(
                        text = state.prefs.orgEmail,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFCBD5E1),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    onClick = onOpenChannels,
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White.copy(alpha = 0.10f),
                    modifier = Modifier.weight(1f),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(
                            text = "${state.prefs.enabledChannelCount}/${state.prefs.channels.size}",
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = MonoFontFamily,
                            color = Color(0xFF34D399),
                        )
                        Text(
                            text = "ACTIVE CHANNELS",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFCBD5E1),
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White.copy(alpha = 0.10f),
                    modifier = Modifier.weight(1f),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(
                            text = if (state.prefs.lastSyncTimestamp > 0L) {
                                SmsTimeFormatter.formatCompact(state.prefs.lastSyncTimestamp)
                            } else {
                                "Not synced"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = MonoFontFamily,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "LAST SYNC",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFCBD5E1),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadinessBannerCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    actionLabel: String,
    onAction: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    testTag: String,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = contentColor)
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = contentColor,
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor.copy(alpha = 0.9f),
            )
            Button(
                onClick = onAction,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag(testTag),
            ) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun SummaryStatCard(
    label: String,
    count: Int,
    accent: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = if (selected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
        tonalElevation = if (selected) 0.dp else 1.dp,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.headlineSmall,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun InboxSyncCard(
    selectedWindow: InboxSyncWindow,
    isSyncingInbox: Boolean,
    isFlushingQueue: Boolean,
    pendingCount: Int,
    enabledChannelCount: Int,
    cooldownActive: Boolean,
    onSelectWindow: (InboxSyncWindow) -> Unit,
    onSyncInboxNow: () -> Unit,
    onFlushQueue: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Inbox Catch-Up Sync",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Reads matching SMS from your inbox for $enabledChannelCount active channel(s).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                InboxSyncWindow.entries.forEach { window ->
                    FilterChip(
                        selected = selectedWindow == window,
                        onClick = { onSelectWindow(window) },
                        label = { Text(window.label) },
                        modifier = Modifier.testTag("inbox_window_${window.name.lowercase()}"),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onSyncInboxNow,
                    enabled = !isSyncingInbox && !cooldownActive,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("sync_inbox_now_button"),
                ) {
                    if (isSyncingInbox) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Syncing…")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_sync_inbox))
                    }
                }

                if (pendingCount > 0) {
                    FilledTonalButton(
                        onClick = onFlushQueue,
                        enabled = !isFlushingQueue && !cooldownActive,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("flush_pending_button"),
                    ) {
                        if (isFlushingQueue) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.CloudUpload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Send ($pendingCount)")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardTabBar(
    selectedTab: DashboardLogTab,
    pendingCount: Int,
    storedCount: Int,
    usedCount: Int,
    errorCount: Int,
    onSelectTab: (DashboardLogTab) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DashboardLogTab.entries.forEach { tab ->
                val selected = tab == selectedTab
                val count = when (tab) {
                    DashboardLogTab.PENDING -> pendingCount
                    DashboardLogTab.STORED -> storedCount
                    DashboardLogTab.USED -> usedCount
                    DashboardLogTab.ERRORS -> errorCount
                }
                val accent = when (tab) {
                    DashboardLogTab.PENDING -> MaterialTheme.colorScheme.tertiary
                    DashboardLogTab.STORED -> MaterialTheme.colorScheme.primary
                    DashboardLogTab.USED -> MaterialTheme.colorScheme.secondary
                    DashboardLogTab.ERRORS -> MaterialTheme.colorScheme.error
                }
                Surface(
                    onClick = { onSelectTab(tab) },
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) accent.copy(alpha = 0.16f) else Color.Transparent,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag(tab.tag),
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = count.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingQueueCard(
    item: PendingSmsEntity,
    onDelete: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.tertiary
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pending_sms_card_${item.id}"),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(120.dp)
                    .background(accent),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.sender,
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = SmsTimeFormatter.formatCompact(item.receivedAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (item.simSlot.isNotBlank()) {
                            SimChip(simSlot = item.simSlot)
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Remove from pending queue",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                Text(
                    text = item.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = accent.copy(alpha = 0.14f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = if (item.retryCount > 0) "Retry #${item.retryCount}" else "Queued",
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                            )
                        }
                    }
                    if (!item.lastError.isNullOrBlank()) {
                        Text(
                            text = item.lastError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerLogCard(
    log: CachedServerLogEntity,
    accent: Color,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("server_log_card_${log.compositeId}"),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(116.dp)
                    .background(accent),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = log.sender.ifBlank { "Unknown Sender" },
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (log.timestamp.isNotBlank()) {
                            Text(
                                text = log.timestamp,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (log.simSlot.isNotBlank()) {
                        SimChip(simSlot = log.simSlot)
                    }
                }

                Text(
                    text = log.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                )

                val showReason = log.reason.isNotBlank() && log.reason != "--"
                if (showReason) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                    ) {
                        Text(
                            text = "Reason: ${log.reason}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SimChip(simSlot: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.SimCard,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = "SIM $simSlot",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = MonoFontFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyLogsCard(
    title: String,
    body: String,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ClearServerLogsDialog(
    storedCount: Int,
    usedCount: Int,
    errorCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (Boolean, Boolean, Boolean) -> Unit,
) {
    var clearStored by remember { mutableStateOf(false) }
    var clearUsed by remember { mutableStateOf(true) }
    var clearError by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_clear_logs)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Select which synced log categories to delete from the server:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LogCheckboxRow(
                    label = "Stored ($storedCount)",
                    checked = clearStored,
                    onCheckedChange = { clearStored = it },
                )
                LogCheckboxRow(
                    label = "Used ($usedCount)",
                    checked = clearUsed,
                    onCheckedChange = { clearUsed = it },
                )
                LogCheckboxRow(
                    label = "Errors ($errorCount)",
                    checked = clearError,
                    onCheckedChange = { clearError = it },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(clearStored, clearUsed, clearError) },
                enabled = clearStored || clearUsed || clearError,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier.testTag("confirm_clear_server_logs_button"),
            ) {
                Text("Clear Logs")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun LogCheckboxRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
    }
}
