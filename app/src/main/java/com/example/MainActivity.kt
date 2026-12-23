package com.example

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.local.AppThemeMode
import com.example.data.local.DownloadStatus
import com.example.data.whatsapp.WhatsAppSource
import com.example.data.whatsapp.WhatsAppStatusRepository
import com.example.domain.model.SocialPlatform
import com.example.play.PlayAppUpdateManager
import com.example.play.PlayInAppReviewManager
import com.example.ui.ClipboardAutoReader
import com.example.ui.ClipboardProbeResult
import com.example.ui.ClipboardUrlValidator
import com.example.ui.ExtractionUiState
import com.example.ui.LibraryCategory
import com.example.ui.MainUiState
import com.example.ui.MainViewModel
import com.example.player.ExternalVideoIntentResolver
import com.example.player.ExternalVideoResolveResult
import com.example.player.music.ExternalAudioIntentResolver
import com.example.player.music.MusicPlaybackController
import com.example.ui.PreviewMediaTarget
import com.example.ui.WhatsAppStatusViewModel
import com.example.ui.components.ContentBlockedDialog
import com.example.ui.components.DuplicateDownloadDialog
import com.example.ui.components.ExtractionResultBottomSheet
import com.example.ui.components.StorageManagerDialog
import com.example.ui.components.VaultPinDialog
import com.example.ui.components.VideoPreviewDialog
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.navigation.ProvideTransientUiController
import com.example.ui.navigation.TransientUiController
import com.example.ui.music.MusicMiniPlayerBar
import com.example.ui.music.MusicPlayerScreen
import com.example.ui.music.MusicScreenTab
import com.example.ui.screens.AboutVidoxScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.PrivacyPolicyScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WhatsAppStatusScreen
import com.example.ui.security.VaultAuthHelper
import com.example.ui.theme.LightBg
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SafiTheme
import com.example.ui.theme.VidoxIcons
import com.example.ui.theme.VidoxTokens

private const val ROUTE_WHATSAPP_STATUSES = "whatsapp_statuses"
private const val ROUTE_MUSIC_PLAYER = "music_player"
private const val ROUTE_ABOUT_VIDOX = "about_vidox"
private const val ROUTE_PRIVACY_POLICY = "privacy_policy"

private enum class SafiRoute(
    val route: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME("home", VidoxIcons.NavHomeActive, VidoxIcons.NavHomeInactive),
    DOWNLOADS("downloads", VidoxIcons.NavDownloadsActive, VidoxIcons.NavDownloadsInactive),
    LIBRARY("library", VidoxIcons.NavLibraryActive, VidoxIcons.NavLibraryInactive),
    SETTINGS("settings", VidoxIcons.NavSettingsActive, VidoxIcons.NavSettingsInactive)
}

class MainActivity : FragmentActivity() {

    private val viewModel: MainViewModel by viewModels {
        val app = application as SafiApplication
        MainViewModel.Factory(
            repository = app.downloadRepository,
            preferencesRepository = app.preferencesRepository,
            adultDomainDatabase = app.adultDomainDatabase
        )
    }

    private val whatsAppRepository: WhatsAppStatusRepository by lazy {
        WhatsAppStatusRepository(applicationContext)
    }

    private val whatsAppViewModel: WhatsAppStatusViewModel by viewModels {
        val app = application as SafiApplication
        WhatsAppStatusViewModel.Factory(
            repository = whatsAppRepository,
            preferencesRepository = app.preferencesRepository,
            onStatusMessage = { msg -> viewModel.showSnackbarMessage(msg) },
            onStatusSavedSuccessfully = { savedCount ->
                repeat(savedCount) {
                    if (reviewManager.recordSuccessfulActionAndCheckEligibility()) {
                        reviewManager.requestReviewIfEligible(this@MainActivity)
                    }
                }
            }
        )
    }

    private val updateManager: PlayAppUpdateManager by lazy {
        PlayAppUpdateManager(applicationContext)
    }

    private val reviewManager: PlayInAppReviewManager by lazy {
        PlayInAppReviewManager(applicationContext)
    }

    private val clipboardAutoReader = ClipboardAutoReader()
    private var clipboardRetryRunnable: Runnable? = null

    private var isVideoPreviewPipEligible by mutableStateOf(false)
    private var isInPipModeState by mutableStateOf(false)
    private var pendingOpenMusicPlayer by mutableStateOf(false)
    private var pendingMusicInitialTab by mutableStateOf(MusicScreenTab.NOW_PLAYING)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        updateManager.registerListener()
        (application as SafiApplication).adMobManager.initialize()
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val lifecycleOwner = LocalLifecycleOwner.current
            val systemDark = isSystemInDarkTheme()
            val isDark = when (uiState.preferences.themeMode) {
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
                AppThemeMode.SYSTEM -> systemDark
            }

            LaunchedEffect(isDark) {
                val scrim = if (isDark) ObsidianBg.toArgb() else LightBg.toArgb()
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) SystemBarStyle.dark(scrim) else SystemBarStyle.light(scrim, scrim),
                    navigationBarStyle = if (isDark) SystemBarStyle.dark(scrim) else SystemBarStyle.light(scrim, scrim)
                )
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME && hasWindowFocus()) {
                        checkClipboardAuto()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            SafiTheme(
                themeMode = uiState.preferences.themeMode,
                language = uiState.preferences.language
            ) {
                val app = application as SafiApplication
                SafiMainApp(
                    activity = this@MainActivity,
                    viewModel = viewModel,
                    whatsAppViewModel = whatsAppViewModel,
                    musicController = app.musicPlaybackController,
                    musicRepository = app.musicLibraryRepository,
                    updateManager = updateManager,
                    reviewManager = reviewManager,
                    uiState = uiState,
                    isInPipMode = isInPipModeState,
                    openMusicRequest = pendingOpenMusicPlayer,
                    musicInitialTab = pendingMusicInitialTab,
                    onMusicRequestConsumed = { pendingOpenMusicPlayer = false },
                    onPipEligibilityChanged = { isVideoPreviewPipEligible = it }
                )
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) checkClipboardAuto()
    }

    override fun onPause() {
        cancelPendingClipboardRetry()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !isInPipModeState) {
            viewModel.lockVault()
        }
    }

    override fun onDestroy() {
        cancelPendingClipboardRetry()
        updateManager.unregisterListener()
        if (isFinishing) {
            val app = application as SafiApplication
            app.adMobManager.clearAll()
            app.musicPlaybackController.releaseController()
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            isVideoPreviewPipEligible &&
            true // PiP is always enabled by default on compatible devices
        ) {
            try {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            } catch (_: Exception) {
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipModeState = isInPictureInPictureMode
    }

    private fun checkClipboardAuto(retryCount: Int = 0) {
        cancelPendingClipboardRetry()
        when (val result = clipboardAutoReader.probe(this)) {
            is ClipboardProbeResult.CandidateText -> {
                viewModel.onClipboardTextChecked(result.text, forcePaste = false)
            }
            ClipboardProbeResult.ClassificationPending -> {
                if (retryCount < MAX_CLIPBOARD_CLASSIFICATION_RETRIES) {
                    val runnable = Runnable {
                        if (hasWindowFocus() && !isFinishing && !isDestroyed) {
                            checkClipboardAuto(retryCount + 1)
                        }
                    }
                    clipboardRetryRunnable = runnable
                    window?.decorView?.postDelayed(runnable, CLIPBOARD_RETRY_DELAY_MS)
                }
            }
            ClipboardProbeResult.Empty,
            ClipboardProbeResult.Unchanged,
            ClipboardProbeResult.NonUrlSkipped -> Unit
        }
    }

    private fun cancelPendingClipboardRetry() {
        clipboardRetryRunnable?.let { window?.decorView?.removeCallbacks(it) }
        clipboardRetryRunnable = null
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrBlank()) {
                viewModel.onShareIntentUrl(sharedText)
            }
            return
        }
        val resolvedAudio = ExternalAudioIntentResolver.resolve(this, intent)
        if (resolvedAudio != null) {
            val app = application as SafiApplication
            app.musicPlaybackController.playExternalAudio(resolvedAudio.toMusicTrack())
            pendingMusicInitialTab = MusicScreenTab.NOW_PLAYING
            pendingOpenMusicPlayer = true
            return
        }
        when (val resolved = ExternalVideoIntentResolver.resolve(this, intent)) {
            is ExternalVideoResolveResult.Success -> {
                val req = resolved.request
                viewModel.openExternalVideo(
                    uriString = req.uri.toString(),
                    title = req.title,
                    mimeType = req.mimeType,
                    hasPersistablePermission = req.hasPersistablePermission
                )
            }
            is ExternalVideoResolveResult.Error -> {
                val isArabic = viewModel.uiState.value.preferences.language.isArabic
                val msg = ExternalVideoIntentResolver.localizedErrorMessage(resolved.reason, isArabic)
                viewModel.showSnackbarMessage(msg)
            }
            ExternalVideoResolveResult.Ignored -> Unit
        }
    }

    companion object {
        private const val MAX_CLIPBOARD_CLASSIFICATION_RETRIES = 3
        private const val CLIPBOARD_RETRY_DELAY_MS = 350L
    }
}

@Composable
private fun SafiMainApp(
    activity: FragmentActivity,
    viewModel: MainViewModel,
    whatsAppViewModel: WhatsAppStatusViewModel,
    musicController: MusicPlaybackController,
    musicRepository: com.example.data.music.MusicLibraryRepository,
    updateManager: PlayAppUpdateManager,
    reviewManager: PlayInAppReviewManager,
    uiState: MainUiState,
    isInPipMode: Boolean,
    openMusicRequest: Boolean,
    musicInitialTab: MusicScreenTab,
    onMusicRequestConsumed: () -> Unit,
    onPipEligibilityChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val isAppArabic = strings.isArabic
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: SafiRoute.HOME.route
    val transientUiController = remember { TransientUiController() }
    val latestIsInPipMode by rememberUpdatedState(isInPipMode)
    val snackbarHostState = remember { SnackbarHostState() }
    val whatsAppState by whatsAppViewModel.state.collectAsStateWithLifecycle()
    val musicState by musicController.state.collectAsStateWithLifecycle()
    val musicSpectrum by musicController.spectrum.collectAsStateWithLifecycle()
    val updateState by updateManager.state.collectAsStateWithLifecycle()

    fun navigateToSubRoute(route: String) {
        navController.navigate(route) {
            launchSingleTop = true
        }
    }

    LaunchedEffect(openMusicRequest) {
        if (openMusicRequest) {
            navigateToSubRoute(ROUTE_MUSIC_PLAYER)
            onMusicRequestConsumed()
        }
    }

    val musicFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            musicController.addMusicFolder(treeUri)
        }
    }

    val musicFilesPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            musicController.addMusicFiles(uris)
        }
    }

    val musicAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        musicController.onAudioPermissionResult(granted)
    }

    var showStorageDialog by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    var isSettingNewPin by remember { mutableStateOf(false) }
    var pinErrorText by remember { mutableStateOf<String?>(null) }
    var pendingWhatsAppSource by remember { mutableStateOf<WhatsAppSource?>(null) }
    var knownCompletedIds by remember { mutableStateOf<Set<Long>?>(null) }

    // Centralized automatic dismissal of transient UI overlays whenever the destination changes.
    // Preserves ongoing music playback, active downloads, and active PiP video preview.
    LaunchedEffect(currentRoute) {
        val previousRoute = transientUiController.activeRoute.value
        val routeChanged = transientUiController.onDestinationChanged(currentRoute)
        if (routeChanged) {
            showStorageDialog = false
            showPinDialog = false
            pinErrorText = null
            if (previousRoute == ROUTE_WHATSAPP_STATUSES) {
                whatsAppViewModel.clearSelection()
            }
            val preserveExtraction = transientUiController.consumePreserveExtractionPopup(currentRoute)
            viewModel.dismissTransientOverlaysForNavigation(
                preservePreview = latestIsInPipMode,
                preserveExtractionPopup = preserveExtraction
            )
        }
    }

    val updateFlowLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        updateManager.onUpdateFlowResult(result.resultCode)
    }

    val whatsAppTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val source = pendingWhatsAppSource ?: whatsAppState.selectedSource
        val treeUri = result.data?.data
        if (treeUri != null) {
            whatsAppViewModel.onFolderTreeSelected(source, treeUri)
        }
        pendingWhatsAppSource = null
    }

    val whatsAppLegacyReadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        whatsAppViewModel.refresh()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        updateManager.checkForUpdate(launcher = updateFlowLauncher)
    }
    DisposableEffect(lifecycleOwner, musicController) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                updateManager.resumeUpdateIfNeeded(launcher = updateFlowLauncher)
                musicController.syncAudioPermissionState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(updateState.isUpdateDownloaded) {
        if (updateState.isUpdateDownloaded) {
            val result = snackbarHostState.showSnackbar(
                message = if (strings.isArabic) {
                    "تم تحميل التحديث الجديد. أعد التشغيل للتثبيت."
                } else {
                    "Update downloaded. Restart to install."
                },
                actionLabel = if (strings.isArabic) "إعادة تشغيل" else "Restart",
                duration = SnackbarDuration.Indefinite
            )
            if (result == SnackbarResult.ActionPerformed) {
                updateManager.completeFlexibleUpdate()
            } else {
                updateManager.dismissDownloadedPrompt()
            }
        }
    }

    // Track newly completed downloads for Google Play In-App Review eligibility (ignore initial load)
    LaunchedEffect(uiState.records) {
        val completedIds = uiState.records
            .asSequence()
            .filter { it.downloadStatus == DownloadStatus.COMPLETED && !it.isTrashed }
            .map { it.id }
            .toSet()
        val previous = knownCompletedIds
        if (previous != null) {
            val newlyCompletedCount = (completedIds - previous).size
            if (newlyCompletedCount > 0) {
                var eligible = false
                repeat(newlyCompletedCount) {
                    if (reviewManager.recordSuccessfulActionAndCheckEligibility()) {
                        eligible = true
                    }
                }
                if (eligible) {
                    reviewManager.requestReviewIfEligible(activity)
                }
            }
        }
        knownCompletedIds = completedIds
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    var pendingDownloadAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val legacyStoragePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Execute download regardless of grant/deny (DownloadStorageHelper safely falls back if denied)
        pendingDownloadAction?.invoke()
        pendingDownloadAction = null
    }

    fun ensureNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            true // Download notifications are always enabled by default
        ) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun runWithDownloadPermissions(action: () -> Unit) {
        ensureNotificationPermissionIfNeeded()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val hasStorage = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasStorage) {
                pendingDownloadAction = action
                legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                return
            }
        }
        action()
    }

    LaunchedEffect(uiState.snackbarMessage, uiState.detectedClipboardLink) {
        val msg = uiState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            val hasClipboardLink = uiState.detectedClipboardLink != null &&
                (msg.contains("حافظة") || msg.contains("clipboard", ignoreCase = true))
            val result = snackbarHostState.showSnackbar(
                message = msg,
                actionLabel = if (hasClipboardLink) strings.extract else null,
                duration = if (hasClipboardLink) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed && hasClipboardLink) {
                if (currentRoute != SafiRoute.HOME.route) {
                    transientUiController.preserveExtractionPopupForRoute(SafiRoute.HOME.route)
                    navController.navigate(SafiRoute.HOME.route) {
                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
                viewModel.acceptDetectedClipboardLink()
            }
            viewModel.consumeSnackbar()
        }
    }

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun labelForRoute(dest: SafiRoute): String = when (dest) {
        SafiRoute.HOME -> strings.navHome
        SafiRoute.DOWNLOADS -> strings.navDownloads
        SafiRoute.LIBRARY -> strings.navLibrary
        SafiRoute.SETTINGS -> strings.navSettings
    }

    fun triggerVaultAuth() {
        val hasPin = !uiState.preferences.vaultPinHash.isNullOrBlank()
        if (!hasPin) {
            isSettingNewPin = true
            pinErrorText = null
            showPinDialog = true
            return
        }
        if (uiState.preferences.biometricEnabled && VaultAuthHelper.canUseBiometric(activity)) {
            VaultAuthHelper.authenticate(
                activity = activity,
                title = strings.privateVaultTab,
                subtitle = if (strings.isArabic) "تحقق لفتح المجلد الخاص" else "Authenticate to unlock Private Vault",
                negativeText = if (strings.isArabic) "استخدام رمز PIN" else "Use PIN",
                onSuccess = { viewModel.unlockVault() },
                onUsePinFallback = {
                    isSettingNewPin = false
                    pinErrorText = null
                    showPinDialog = true
                }
            )
        } else {
            isSettingNewPin = false
            pinErrorText = null
            showPinDialog = true
        }
    }

    ProvideTransientUiController(transientUiController) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = {
                    SnackbarHost(hostState = snackbarHostState) { data ->
                        Snackbar(
                            snackbarData = data,
                            shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            actionColor = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                bottomBar = {
                    if (!useRail && !isInPipMode) {
                        Column {
                            if (musicState.currentTrack != null && currentRoute != ROUTE_MUSIC_PLAYER) {
                                MusicMiniPlayerBar(
                                    state = musicState,
                                    repository = musicRepository,
                                    onOpenPlayer = {
                                        navigateToSubRoute(ROUTE_MUSIC_PLAYER)
                                    },
                                    onTogglePlayPause = musicController::togglePlayPause,
                                    onSkipNext = musicController::skipNext,
                                    onClose = musicController::stopAndClear,
                                    spectrum = musicSpectrum
                                )
                            }
                        HorizontalDivider(
                            thickness = VidoxTokens.HairlineBorder,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            tonalElevation = 0.dp
                        ) {
                            val itemColors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f),
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            SafiRoute.entries.forEach { dest ->
                                val selected = currentRoute == dest.route
                                val label = labelForRoute(dest)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest.route) },
                                    modifier = Modifier.testTag("nav_${dest.route}"),
                                    colors = itemColors,
                                    icon = {
                                        NavTabIcon(dest = dest, label = label, selected = selected, activeCount = uiState.activeDownloads.size)
                                    },
                                    label = {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (useRail && !isInPipMode) {
                    val railColors = NavigationRailItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f),
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        SafiRoute.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val label = labelForRoute(dest)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                modifier = Modifier.testTag("rail_${dest.route}"),
                                colors = railColors,
                                icon = {
                                    NavTabIcon(dest = dest, label = label, selected = selected, activeCount = uiState.activeDownloads.size)
                                },
                                label = {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                    VerticalDivider(
                        modifier = Modifier.fillMaxHeight(),
                        thickness = VidoxTokens.HairlineBorder,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
                    )
                }

                NavHost(
                    navController = navController,
                    startDestination = SafiRoute.HOME.route,
                    modifier = Modifier.weight(1f),
                    enterTransition = { fadeIn(animationSpec = tween(180)) },
                    exitTransition = { fadeOut(animationSpec = tween(140)) },
                    popEnterTransition = { fadeIn(animationSpec = tween(180)) },
                    popExitTransition = { fadeOut(animationSpec = tween(140)) }
                ) {
                    composable(SafiRoute.HOME.route) {
                        HomeScreen(
                            uiState = uiState,
                            onUrlChange = viewModel::onUrlInputChange,
                            onPasteFromClipboard = { clip -> viewModel.onClipboardTextChecked(clip, forcePaste = true) },
                            onAcceptClipboardLink = viewModel::acceptDetectedClipboardLink,
                            onDismissClipboardLink = viewModel::dismissDetectedClipboardLink,
                            onClearUrl = viewModel::clearUrlInput,
                            onAnalyzeUrl = viewModel::analyzeCurrentUrl,
                            onOpenExtractionPopup = viewModel::openExtractionPopup,
                            onPauseDownload = viewModel::pauseDownload,
                            onCancelDownload = viewModel::cancelDownload,
                            onRetryRecord = viewModel::retryDownload,
                            onDeleteRecord = viewModel::deleteRecord,
                            onPlayRecord = viewModel::openPreview,
                            onOpenDownloads = { navigateTo(SafiRoute.DOWNLOADS.route) }
                        )
                    }

                    composable(SafiRoute.DOWNLOADS.route) {
                        DownloadsScreen(
                            uiState = uiState,
                            onTabChange = viewModel::onDownloadTabChange,
                            onToggleSelection = viewModel::toggleDownloadSelection,
                            onClearSelection = viewModel::clearDownloadSelection,
                            onDeleteSelected = viewModel::deleteSelectedDownloads,
                            onPauseDownload = viewModel::pauseDownload,
                            onResumeDownload = viewModel::resumeDownload,
                            onCancelDownload = viewModel::cancelDownload,
                            onRetryRecord = viewModel::retryDownload,
                            onDeleteRecord = viewModel::deleteRecord,
                            onPlayRecord = viewModel::openPreview,
                            onGoHome = { navigateTo(SafiRoute.HOME.route) }
                        )
                    }

                    composable(SafiRoute.LIBRARY.route) {
                        LibraryScreen(
                            uiState = uiState,
                            onCategoryChange = viewModel::onLibraryCategoryChange,
                            onSortChange = viewModel::onLibrarySortChange,
                            onToggleGridView = viewModel::toggleLibraryGridView,
                            onToggleDuplicatesFilter = viewModel::toggleLibraryDuplicatesFilter,
                            onToggleLargeFilesFilter = viewModel::toggleLibraryLargeFilesFilter,
                            onSearchChange = viewModel::onLibrarySearchChange,
                            onPlatformFilterChange = viewModel::onPlatformFilterChange,
                            onToggleSelect = viewModel::toggleLibrarySelection,
                            onClearSelection = viewModel::clearLibrarySelection,
                            onToggleFavorite = viewModel::toggleFavorite,
                            onRenameAndMove = viewModel::renameAndMoveRecord,
                            onMoveSelectedFolder = viewModel::moveSelectedToFolder,
                            onMoveSelectedPrivate = viewModel::moveSelectedPrivate,
                            onMoveSelectedToTrash = viewModel::moveSelectedToTrash,
                            onRestoreSelected = viewModel::restoreSelectedFromTrash,
                            onDeleteSelectedForever = viewModel::deleteSelectedForever,
                            onEmptyTrash = viewModel::emptyTrash,
                            onRequestVaultUnlock = { triggerVaultAuth() },
                            onLockVault = viewModel::lockVault,
                            onOpenStorageManager = { showStorageDialog = true },
                            onPlayRecord = viewModel::openPreview,
                            onRetryRecord = viewModel::retryDownload,
                            onDeleteRecord = viewModel::deleteRecord,
                            onMoveRecordPrivate = viewModel::moveRecordPrivate,
                            onGoHome = { navigateTo(SafiRoute.HOME.route) },
                            onOpenWhatsAppStatuses = {
                                whatsAppViewModel.refresh()
                                navigateToSubRoute(ROUTE_WHATSAPP_STATUSES)
                            },
                            onOpenMusicPlayer = {
                                musicController.syncAudioPermissionState()
                                musicController.refreshLibrary()
                                navigateToSubRoute(ROUTE_MUSIC_PLAYER)
                            },
                            onPlayRecordWithPlaylist = viewModel::openPreviewWithPlaylist
                        )
                    }

                    composable(ROUTE_MUSIC_PLAYER) {
                        MusicPlayerScreen(
                            state = musicState,
                            spectrum = musicSpectrum,
                            repository = musicRepository,
                            initialTab = if (musicState.currentTrack != null) musicInitialTab else MusicScreenTab.LIBRARY,
                            onBack = { navController.popBackStack() },
                            onVisibilityChanged = musicController::setUiVisible,
                            onRequestAudioPermission = {
                                musicAudioPermissionLauncher.launch(
                                    com.example.data.music.MusicLibraryRepository.requiredAudioReadPermission()
                                )
                            },
                            onLibraryGroupChange = musicController::setLibraryGroup,
                            onLibrarySortChange = musicController::setLibrarySort,
                            onAddFolderClick = {
                                runCatching { musicFolderPicker.launch(null) }
                            },
                            onPickFilesClick = {
                                runCatching {
                                    musicFilesPicker.launch(ExternalAudioIntentResolver.DOCUMENT_PICKER_MIME_TYPES)
                                }
                            },
                            onRemoveFolder = musicController::removeMusicFolder,
                            onRefreshLibrary = musicController::refreshLibrary,
                            onPlayTrack = musicController::playTrack,
                            onPlayQueueIndex = musicController::playQueueIndex,
                            onAddToQueue = musicController::addToQueue,
                            onRemoveQueueIndex = musicController::removeFromQueue,
                            onMoveQueueItem = musicController::moveQueueItem,
                            onTogglePlayPause = musicController::togglePlayPause,
                            onSkipNext = musicController::skipNext,
                            onSkipPrevious = musicController::skipPrevious,
                            onSeekTo = musicController::seekTo,
                            onToggleShuffle = musicController::toggleShuffle,
                            onCycleRepeat = musicController::cycleRepeatMode,
                            onSettingsChange = musicController::updateSettings,
                            onPresetSelected = musicController::applyPreset,
                            onBandGainChange = musicController::updateBandGain,
                            onResetAudioControls = musicController::resetAudioControls,
                            onCreatePlaylist = musicController::createPlaylist,
                            onRenamePlaylist = musicController::renamePlaylist,
                            onDeletePlaylist = musicController::deletePlaylist,
                            onAddTrackToPlaylist = musicController::addTrackToPlaylist,
                            onDismissError = musicController::clearError,
                            onSetSleepTimerMinutes = musicController::setSleepTimerMinutes,
                            onSetSleepTimerCustom = musicController::setSleepTimerCustom,
                            onSetSleepTimerEndOfTrack = musicController::setSleepTimerEndOfTrack,
                            onSetSleepTimerEndOfPlaylist = musicController::setSleepTimerEndOfPlaylist,
                            onCancelSleepTimer = musicController::cancelSleepTimer,
                            onClearSleepTimerNotice = musicController::clearSleepTimerNotice,
                            onVisualizerModeChange = musicController::setVisualizerSelectionMode,
                            onSelectManualVisualizerStyle = musicController::selectManualVisualizerStyle,
                            onToggleFavorite = musicController::toggleFavorite
                        )
                    }

                    composable(ROUTE_WHATSAPP_STATUSES) {
                        WhatsAppStatusScreen(
                            state = whatsAppState,
                            requiresSafPermission = whatsAppViewModel.requiresSafPermission,
                            onBack = { navController.popBackStack() },
                            onSelectSource = whatsAppViewModel::selectSource,
                            onSelectTab = whatsAppViewModel::selectTab,
                            onRequestFolderAccess = { source ->
                                pendingWhatsAppSource = source
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    try {
                                        whatsAppTreeLauncher.launch(whatsAppViewModel.buildOpenDocumentTreeIntent(source))
                                    } catch (_: Exception) {
                                        viewModel.showSnackbarMessage(
                                            if (strings.isArabic) {
                                                "تعذر فتح مدير الملفات لاختيار مجلد الحالات"
                                            } else {
                                                "Unable to open folder picker"
                                            }
                                        )
                                    }
                                } else {
                                    whatsAppLegacyReadLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                                }
                            },
                            onRefresh = whatsAppViewModel::refresh,
                            onToggleSelect = whatsAppViewModel::toggleSelect,
                            onClearSelection = whatsAppViewModel::clearSelection,
                            onSaveSingle = whatsAppViewModel::saveSingle,
                            onSaveSelected = whatsAppViewModel::saveSelected,
                            onDeleteSaved = whatsAppViewModel::deleteSaved,
                            onPreviewItem = { item, list ->
                                val targets = list.map { st ->
                                    PreviewMediaTarget.ExtractedStream(
                                        title = st.displayName,
                                        platform = SocialPlatform.DIRECT,
                                        streamUrl = st.uri.toString(),
                                        mediaType = st.mediaType,
                                        thumbnailUrl = st.uri.toString()
                                    )
                                }
                                val clickedTarget = targets.getOrNull(list.indexOfFirst { it.id == item.id })
                                    ?: targets.first()
                                viewModel.openCustomPreviewWithPlaylist(clickedTarget, targets)
                            }
                        )
                    }

                    composable(SafiRoute.SETTINGS.route) {
                        SettingsScreen(
                            preferences = uiState.preferences,
                            records = uiState.records,
                            onLanguageChange = viewModel::setLanguage,
                            onThemeModeChange = viewModel::setThemeMode,
                            onPreferredQualityChange = viewModel::setPreferredQuality,
                            onMaxSizeMbChange = viewModel::setPreferredMaxSizeMb,
                            onSaveSubfolderChange = viewModel::setSaveSubfolder,
                            onMaxConcurrentChange = viewModel::setMaxConcurrentDownloads,
                            onWifiOnlyChange = viewModel::setWifiOnlyDownload,
                            onNotificationsChange = { enabled ->
                                viewModel.setNotificationsEnabled(enabled)
                                if (enabled) ensureNotificationPermissionIfNeeded()
                            },
                            onAutoClipboardChange = viewModel::setAutoClipboardDetection,
                            onDefaultSpeedChange = viewModel::setDefaultPlaybackSpeed,
                            onAutoPipChange = viewModel::setAutoEnterPip,
                            onBackgroundAudioChange = viewModel::setBackgroundAudioPlay,
                            onBiometricChange = viewModel::setBiometricEnabled,
                            onConfigureVaultPin = {
                                isSettingNewPin = true
                                pinErrorText = null
                                showPinDialog = true
                            },
                            onOpenStorageManager = { showStorageDialog = true },
                            onClearHistory = viewModel::clearLibraryHistory,
                            linkHistory = uiState.linkHistory,
                            onReExtractLink = { url ->
                                transientUiController.preserveExtractionPopupForRoute(SafiRoute.HOME.route)
                                navigateTo(SafiRoute.HOME.route)
                                viewModel.reExtractUrl(url)
                            },
                            onDeleteLinkHistoryItem = viewModel::deleteLinkHistory,
                            onClearLinkHistory = viewModel::clearLinkHistory,
                            isRefreshingBlocklist = uiState.isRefreshingBlocklist,
                            blocklistSyncMessage = uiState.blocklistSyncMessage,
                            onContentProtectionChange = viewModel::setContentProtectionEnabled,
                            onBlockAdultWebsitesChange = viewModel::setBlockAdultWebsites,
                            onDetectNudityScenesChange = viewModel::setDetectNudityScenes,
                            onDetectExplicitKeywordsChange = viewModel::setDetectExplicitKeywords,
                            onAnalyzeTextAndAudioChange = viewModel::setAnalyzeTextAndAudio,
                            onScanEntireVideoChange = viewModel::setScanEntireVideo,
                            onBlocklistFeedUrlChange = viewModel::setBlocklistFeedUrl,
                            onRefreshBlocklistNow = viewModel::refreshAdultBlocklist,
                            onAddCustomBlockedDomain = viewModel::addCustomBlockedDomain,
                            onDownloadFolderSelected = viewModel::setDownloadTreeFolder,
                            onResetDownloadFolder = viewModel::resetDownloadFolder,
                            onOpenAboutVidox = {
                                navigateToSubRoute(ROUTE_ABOUT_VIDOX)
                            }
                        )
                    }

                    composable(ROUTE_ABOUT_VIDOX) {
                        AboutVidoxScreen(
                            onBack = { navController.popBackStack() },
                            onOpenPrivacyPolicy = {
                                navigateToSubRoute(ROUTE_PRIVACY_POLICY)
                            }
                        )
                    }

                    composable(ROUTE_PRIVACY_POLICY) {
                        PrivacyPolicyScreen(
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
        }
    }

    if (uiState.isUnsupportedPlatformNoticeVisible) {
        CompositionLocalProvider(
            LocalLayoutDirection provides if (isAppArabic) LayoutDirection.Rtl else LayoutDirection.Ltr
        ) {
            AlertDialog(
                onDismissRequest = viewModel::dismissUnsupportedPlatformNotice,
                title = { Text(ClipboardUrlValidator.unsupportedYoutubeTitle(isAppArabic)) },
                text = { Text(ClipboardUrlValidator.unsupportedYoutubeMessage(isAppArabic)) },
                confirmButton = {
                    TextButton(onClick = viewModel::dismissUnsupportedPlatformNotice) {
                        Text(if (isAppArabic) "حسناً" else "OK")
                    }
                }
            )
        }
    }

    if (uiState.isExtractionPopupVisible && uiState.extractionState !is ExtractionUiState.Idle) {
        val currentState = uiState.extractionState
        val isBlockedPopup = currentState is ExtractionUiState.Blocked ||
            (currentState is ExtractionUiState.Ready &&
                (!currentState.protectionReport.canDownload || !currentState.protectionReport.canPreviewAndPlay))

        if (isBlockedPopup) {
            ContentBlockedDialog(
                isArabic = strings.isArabic,
                onDismiss = viewModel::dismissExtractionPopup
            )
        } else {
            ExtractionResultBottomSheet(
                extractionState = currentState,
                preferences = uiState.preferences,
                onDismiss = viewModel::dismissExtractionPopup,
                onRetry = viewModel::retryCurrentUrlAnalysis,
                onSelectFormat = viewModel::selectFormat,
                onSelectAudioFormat = viewModel::selectAudioFormat,
                onCustomFileNameChange = viewModel::onCustomFileNameChange,
                onToggleCarouselItem = viewModel::toggleCarouselItem,
                onDownloadCarouselClick = { runWithDownloadPermissions { viewModel.startCarouselDownload() } },
                onDownloadVideoClick = { runWithDownloadPermissions { viewModel.startSelectedDownload() } },
                onDownloadAudioOnlyClick = { runWithDownloadPermissions { viewModel.startAudioOnlyDownload() } },
                onDownloadAllBatch = { runWithDownloadPermissions { viewModel.downloadAllBatchItems() } },
                onDownloadSingleBatch = { video -> runWithDownloadPermissions { viewModel.downloadSingleBatchItem(video) } },
                onToggleWifiOnly = viewModel::setWifiOnlyDownload,
                onOpenFullscreenPreview = viewModel::previewExtractedVideo,
                scanStage = uiState.protectionScanStage,
                scanProgress = uiState.protectionScanProgress,
                isDownloadActionInProgress = uiState.isDownloadActionInProgress
            )
        }
    }

    uiState.previewTarget?.let { target ->
        val hasPlaylist = uiState.previewPlaylist.size > 1
        VideoPreviewDialog(
            target = target,
            defaultSpeed = 1.0f,
            isInPipMode = isInPipMode,
            backgroundAudioEnabled = true,
            onSavePlaybackPosition = viewModel::savePlaybackPosition,
            onPipActiveChanged = onPipEligibilityChanged,
            hasPrevious = hasPlaylist && uiState.previewIndex > 0,
            hasNext = hasPlaylist && uiState.previewIndex in 0 until uiState.previewPlaylist.lastIndex,
            onPrevious = if (hasPlaylist) viewModel::playPreviousMedia else null,
            onNext = if (hasPlaylist) viewModel::playNextMedia else null,
            onDismiss = viewModel::closePreview
        )
    }

    uiState.duplicatePrompt?.let { prompt ->
        DuplicateDownloadDialog(
            prompt = prompt,
            onOpenExisting = viewModel::openDuplicateExistingRecord,
            onDownloadAnyway = viewModel::confirmDuplicateDownloadAnyway,
            onDismiss = viewModel::dismissDuplicatePrompt
        )
    }

    if (showStorageDialog) {
        StorageManagerDialog(
            records = uiState.records,
            availableStorageBytes = uiState.availableStorageBytes,
            onFilterLargeFiles = {
                showStorageDialog = false
                viewModel.onLibraryCategoryChange(LibraryCategory.ALL)
                viewModel.toggleLibraryLargeFilesFilter()
                navigateTo(SafiRoute.LIBRARY.route)
            },
            onEmptyTrash = viewModel::emptyTrash,
            onDismiss = { showStorageDialog = false }
        )
    }

    if (showPinDialog) {
        VaultPinDialog(
            isSettingNewPin = isSettingNewPin,
            errorText = pinErrorText,
            onConfirmPin = { enteredPin ->
                if (isSettingNewPin) {
                    viewModel.setVaultPin(enteredPin)
                    showPinDialog = false
                } else {
                    if (viewModel.verifyVaultPin(enteredPin)) {
                        showPinDialog = false
                    } else {
                        pinErrorText = if (strings.isArabic) "الرمز غير صحيح، حاول مجدداً." else "Incorrect PIN, try again."
                    }
                }
            },
            onDismiss = { showPinDialog = false }
        )
    }
}

@Composable
private fun NavTabIcon(
    dest: SafiRoute,
    label: String,
    selected: Boolean,
    activeCount: Int
) {
    val iconVector = if (selected) dest.selectedIcon else dest.unselectedIcon
    if (dest == SafiRoute.DOWNLOADS && activeCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Text(activeCount.toString(), style = MaterialTheme.typography.labelSmall)
                }
            }
        ) {
            Icon(
                imageVector = iconVector,
                contentDescription = label,
                modifier = Modifier.size(VidoxTokens.IconLg)
            )
        }
    } else {
        Icon(
            imageVector = iconVector,
            contentDescription = label,
            modifier = Modifier.size(VidoxTokens.IconLg)
        )
    }
}
