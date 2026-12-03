package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.data.local.ThemeMode
import com.example.sms.BatteryOptimizationHelper
import com.example.ui.screens.AnalyticsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.FilterSettingsScreen
import com.example.ui.screens.OrdersScreen
import com.example.ui.screens.PairingScreen
import com.example.ui.screens.QrScannerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TermsAcceptanceScreen
import com.example.ui.theme.SmsVaultTheme

private object CompanionRoutes {
    const val ROUTE_PAIRING = "pairing"
    const val ROUTE_QR_SCANNER = "qr_scanner"
    const val ROUTE_MAIN = "main"
}

private enum class MainTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String,
) {
    HOME(R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home, "nav_tab_home"),
    ORDERS(R.string.nav_orders, Icons.Rounded.ConfirmationNumber, Icons.Outlined.ConfirmationNumber, "nav_tab_orders"),
    CHANNELS(R.string.nav_channels, Icons.Rounded.FilterAlt, Icons.Outlined.FilterAlt, "nav_tab_channels"),
    ANALYTICS(R.string.nav_analytics, Icons.Rounded.BarChart, Icons.Outlined.BarChart, "nav_tab_analytics"),
    SETTINGS(R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_tab_settings"),
}

@Composable
fun CompanionAppRoot(
    openOrdersPendingSignal: Int = 0,
    viewModel: CompanionViewModel = viewModel(),
    ordersViewModel: OrdersViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    val useDarkTheme = when (state.prefs.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    SmsVaultTheme(darkTheme = useDarkTheme) {
        if (!state.preferencesLoaded) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
            ) {}
        } else if (!state.prefs.termsAccepted) {
            val context = LocalContext.current
            TermsAcceptanceScreen(
                onAccept = { viewModel.acceptTerms() },
                onDecline = { context.findActivity()?.finish() },
            )
        } else {
            CompanionNavHost(
                state = state,
                viewModel = viewModel,
                ordersViewModel = ordersViewModel,
                openOrdersPendingSignal = openOrdersPendingSignal,
            )
        }
    }
}

@Composable
private fun CompanionNavHost(
    state: CompanionUiState,
    viewModel: CompanionViewModel,
    ordersViewModel: OrdersViewModel,
    openOrdersPendingSignal: Int,
) {
    val navController = rememberNavController()
    var scannedQrCode by rememberSaveable { mutableStateOf<String?>(null) }

    val startDestination = if (state.prefs.isPaired) {
        CompanionRoutes.ROUTE_MAIN
    } else {
        CompanionRoutes.ROUTE_PAIRING
    }

    LaunchedEffect(state.prefs.isPaired) {
        val currentRoute = navController.currentDestination?.route
        if (state.prefs.isPaired && currentRoute != CompanionRoutes.ROUTE_MAIN) {
            navController.navigate(CompanionRoutes.ROUTE_MAIN) {
                popUpTo(0) { inclusive = true }
            }
        } else if (!state.prefs.isPaired && currentRoute == CompanionRoutes.ROUTE_MAIN) {
            navController.navigate(CompanionRoutes.ROUTE_PAIRING) {
                popUpTo(0) { inclusive = true }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
    ) {
        composable(CompanionRoutes.ROUTE_PAIRING) {
            PairingScreen(
                scannedPairingCode = scannedQrCode,
                isPairing = state.isPairing,
                pairingAlert = state.pairingAlert,
                cooldownSecondsRemaining = state.cooldownSecondsRemaining,
                onConsumeScannedCode = { scannedQrCode = null },
                onOpenQrScanner = { navController.navigate(CompanionRoutes.ROUTE_QR_SCANNER) },
                onSubmitPairing = { code, name ->
                    viewModel.pairDevice(code, name)
                },
            )
        }

        composable(CompanionRoutes.ROUTE_QR_SCANNER) {
            QrScannerScreen(
                onCodeScanned = { extractedCode ->
                    scannedQrCode = extractedCode
                    navController.popBackStack()
                },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable(CompanionRoutes.ROUTE_MAIN) {
            CompanionMainShell(
                state = state,
                viewModel = viewModel,
                ordersViewModel = ordersViewModel,
                openOrdersPendingSignal = openOrdersPendingSignal,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompanionMainShell(
    state: CompanionUiState,
    viewModel: CompanionViewModel,
    ordersViewModel: OrdersViewModel,
    openOrdersPendingSignal: Int,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val ordersState by ordersViewModel.uiState.collectAsStateWithLifecycle()

    var activeTab by rememberSaveable { mutableStateOf(MainTab.HOME) }
    var showBatteryDialog by remember { mutableStateOf(false) }

    LaunchedEffect(openOrdersPendingSignal) {
        if (openOrdersPendingSignal > 0) {
            activeTab = MainTab.ORDERS
            ordersViewModel.openPendingOrders()
        }
    }

    BackHandler(enabled = activeTab != MainTab.HOME) {
        activeTab = MainTab.HOME
    }

    val smsPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val receiveOk = results[Manifest.permission.RECEIVE_SMS] == true
        val readOk = results[Manifest.permission.READ_SMS] == true
        viewModel.refreshPermissions()
        if (receiveOk && readOk) {
            viewModel.showMessage("SMS permissions granted.")
            if (!BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)) {
                showBatteryDialog = true
            }
        } else {
            viewModel.showMessage("Grant Receive SMS and Read SMS permissions to sync alerts.")
        }
    }

    val singlePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.refreshPermissions()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.prefs.isPaired) {
        if (state.prefs.isPaired) {
            viewModel.onPairedHomeLaunched()
        }
    }

    LaunchedEffect(
        state.prefs.isPaired,
        state.permissions.isBatteryUnrestricted,
        state.prefs.batteryPromptSeen,
    ) {
        if (state.prefs.isPaired &&
            !state.permissions.isBatteryUnrestricted &&
            !state.prefs.batteryPromptSeen
        ) {
            showBatteryDialog = true
        }
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeSnackbar()
    }

    LaunchedEffect(ordersState.snackbarMessage) {
        val msg = ordersState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        ordersViewModel.consumeSnackbar()
    }

    val requestCoreSmsPermissions = {
        val list = buildList {
            add(Manifest.permission.RECEIVE_SMS)
            add(Manifest.permission.READ_SMS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        smsPermissionsLauncher.launch(list.toTypedArray())
    }

    val requestBatteryExemption = {
        viewModel.markBatteryPromptSeen()
        val launched = BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(context)
        if (!launched) {
            viewModel.showMessage("Open App Settings > Battery and set SMS Vault to Unrestricted.")
        }
    }

    val needsSettingsAttention = !state.permissions.hasCoreSmsPermissions || !state.permissions.isBatteryUnrestricted
    val pendingOrdersBadgeCount = maxOf(ordersState.pendingCount, state.prefs.pendingTicketsCount)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (activeTab == MainTab.HOME) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_brand_logo),
                                    contentDescription = "App logo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                )
                            }
                            Text(
                                text = when (activeTab) {
                                    MainTab.HOME -> stringResource(R.string.app_name)
                                    MainTab.ORDERS -> "Ticket Orders"
                                    MainTab.CHANNELS -> "Sender Channels"
                                    MainTab.ANALYTICS -> "Analytics"
                                    MainTab.SETTINGS -> "Settings"
                                },
                                style = MaterialTheme.typography.headlineSmall,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    MainTabIcon(
                                        tab = tab,
                                        selected = selected,
                                        pendingOrdersCount = pendingOrdersBadgeCount,
                                        enabledChannelCount = state.prefs.enabledChannelCount,
                                        needsSettingsAttention = needsSettingsAttention,
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.tag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        Spacer(modifier = Modifier.weight(0.15f))
                        MainTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    MainTabIcon(
                                        tab = tab,
                                        selected = selected,
                                        pendingOrdersCount = pendingOrdersBadgeCount,
                                        enabledChannelCount = state.prefs.enabledChannelCount,
                                        needsSettingsAttention = needsSettingsAttention,
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.tag),
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    val contentModifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)

                    when (activeTab) {
                        MainTab.HOME -> DashboardScreen(
                            state = state,
                            onRefreshDashboard = { viewModel.refreshAllRemoteData() },
                            onRequestSmsPermissions = requestCoreSmsPermissions,
                            onRequestBatteryExemption = requestBatteryExemption,
                            onSelectLogTab = viewModel::selectLogTab,
                            onSearchQueryChange = viewModel::updateSearchQuery,
                            onSelectInboxWindow = viewModel::selectInboxWindow,
                            onSyncInboxNow = viewModel::syncInboxNow,
                            onFlushPendingQueue = viewModel::flushPendingQueue,
                            onDeletePendingItem = viewModel::deletePendingItem,
                            onClearServerLogs = viewModel::clearServerLogs,
                            onOpenChannelsTab = { activeTab = MainTab.CHANNELS },
                            modifier = contentModifier,
                        )

                        MainTab.ORDERS -> OrdersScreen(
                            state = ordersState,
                            cooldownSecondsRemaining = state.cooldownSecondsRemaining,
                            onEnsureLoaded = ordersViewModel::ensureLoaded,
                            onSelectTab = ordersViewModel::selectTab,
                            onRefresh = ordersViewModel::refreshOrders,
                            onSearchQueryChange = ordersViewModel::updateSearchQuery,
                            onReviewOrder = ordersViewModel::reviewOrder,
                            modifier = contentModifier,
                        )

                        MainTab.CHANNELS -> FilterSettingsScreen(
                            state = state,
                            onRefreshChannels = viewModel::refreshChannels,
                            onToggleChannel = viewModel::toggleChannel,
                            onEnableAll = { viewModel.setAllChannelsEnabled(true) },
                            onDisableAll = { viewModel.setAllChannelsEnabled(false) },
                            modifier = contentModifier,
                        )

                        MainTab.ANALYTICS -> AnalyticsScreen(
                            analytics = state.analytics,
                            enabledChannelCount = state.prefs.enabledChannelCount,
                            totalChannelCount = state.prefs.channels.size,
                            onOpenTabInHome = { tab ->
                                viewModel.selectLogTab(tab)
                                activeTab = MainTab.HOME
                            },
                            modifier = contentModifier,
                        )

                        MainTab.SETTINGS -> SettingsScreen(
                            state = state,
                            onRequestSmsPermissions = requestCoreSmsPermissions,
                            onRequestCameraPermission = {
                                singlePermissionLauncher.launch(Manifest.permission.CAMERA)
                            },
                            onRequestNotificationPermission = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    singlePermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            onRequestPhoneStatePermission = {
                                singlePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
                            },
                            onRequestBatteryExemption = requestBatteryExemption,
                            onToggleBackgroundService = viewModel::setBackgroundServiceEnabled,
                            onSelectThemeMode = viewModel::setThemeMode,
                            onOpenAppSettings = { openAppSettings(context) },
                            onUnpairDevice = {
                                ordersViewModel.resetOnUnpair()
                                viewModel.unpairDevice()
                            },
                            modifier = contentModifier,
                        )
                    }
                }
            }
        }
    }

    if (showBatteryDialog && !state.permissions.isBatteryUnrestricted) {
        AlertDialog(
            onDismissRequest = {
                viewModel.markBatteryPromptSeen()
                showBatteryDialog = false
            },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.BatteryChargingFull,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                )
            },
            title = { Text("Allow 24/7 Background Syncing") },
            text = {
                Text("This companion app needs to run 24/7 in the background to capture and sync incoming SMS alerts without delay. Please allow Unrestricted Battery (disable Battery Optimization).")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBatteryDialog = false
                        requestBatteryExemption()
                    },
                    modifier = Modifier.testTag("battery_dialog_allow_button"),
                ) {
                    Text("Disable Optimizer")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        viewModel.markBatteryPromptSeen()
                        showBatteryDialog = false
                    },
                    modifier = Modifier.testTag("battery_dialog_later_button"),
                ) {
                    Text("Later")
                }
            },
        )
    }
}

@Composable
private fun MainTabIcon(
    tab: MainTab,
    selected: Boolean,
    pendingOrdersCount: Int,
    enabledChannelCount: Int,
    needsSettingsAttention: Boolean,
) {
    val icon = if (selected) tab.selectedIcon else tab.unselectedIcon
    when {
        tab == MainTab.ORDERS && pendingOrdersCount > 0 -> {
            BadgedBox(badge = { Badge { Text(pendingOrdersCount.coerceAtMost(99).toString()) } }) {
                Icon(imageVector = icon, contentDescription = null)
            }
        }
        tab == MainTab.CHANNELS && enabledChannelCount > 0 -> {
            BadgedBox(badge = { Badge { Text(enabledChannelCount.toString()) } }) {
                Icon(imageVector = icon, contentDescription = null)
            }
        }
        tab == MainTab.SETTINGS && needsSettingsAttention -> {
            BadgedBox(badge = { Badge() }) {
                Icon(imageVector = icon, contentDescription = null)
            }
        }
        else -> {
            Icon(imageVector = icon, contentDescription = null)
        }
    }
}

private fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    )
    context.startActivity(intent)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
