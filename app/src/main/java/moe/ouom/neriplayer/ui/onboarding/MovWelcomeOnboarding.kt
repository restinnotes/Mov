package moe.ouom.neriplayer.ui.onboarding

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Swipe
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.qq.QqMusic
import moe.ouom.neriplayer.core.classical.ClassicalLowPower
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.auth.common.SavedCookieAuthState
import moe.ouom.neriplayer.data.auth.youtube.YouTubeAuthState
import moe.ouom.neriplayer.data.stats.OpenStatsManager
import moe.ouom.neriplayer.data.sync.webdav.WebDavStorage
import moe.ouom.neriplayer.ui.component.classical.MovSourceMark
import moe.ouom.neriplayer.ui.component.classical.movSourceMarkTint
import moe.ouom.neriplayer.ui.haptic.HapticButton
import moe.ouom.neriplayer.ui.haptic.HapticOutlinedButton
import moe.ouom.neriplayer.ui.haptic.HapticTextButton
import moe.ouom.neriplayer.ui.screen.tab.settings.auth.LoginSuccessDialog
import moe.ouom.neriplayer.ui.screen.tab.settings.auth.SettingsBiliAuthDialogs
import moe.ouom.neriplayer.ui.screen.tab.settings.auth.SettingsNeteaseAuthDialogs
import moe.ouom.neriplayer.ui.screen.tab.settings.auth.SettingsQqAuthDialogs
import moe.ouom.neriplayer.ui.screen.tab.settings.auth.SettingsYouTubeAuthDialogs
import moe.ouom.neriplayer.ui.screen.tab.settings.component.InlineMessage
import moe.ouom.neriplayer.ui.screen.tab.settings.dialog.SettingsWebDavDialogs
import moe.ouom.neriplayer.ui.viewmodel.WebDavSyncUiState
import moe.ouom.neriplayer.ui.viewmodel.WebDavSyncViewModel
import moe.ouom.neriplayer.ui.viewmodel.auth.BiliAuthEvent
import moe.ouom.neriplayer.ui.viewmodel.auth.BiliAuthViewModel
import moe.ouom.neriplayer.ui.viewmodel.auth.YouTubeAuthEvent
import moe.ouom.neriplayer.ui.viewmodel.auth.YouTubeAuthViewModel
import moe.ouom.neriplayer.ui.viewmodel.debug.NeteaseAuthEvent
import moe.ouom.neriplayer.ui.viewmodel.debug.NeteaseAuthViewModel

private const val MOV_ONBOARDING_PREFS = "mov_welcome_onboarding"
private const val KEY_COMPLETED_V1 = "completed_v1"

internal enum class MovWelcomeStep {
    Platforms,
    CloudAndStats,
    QuickTips
}

internal fun shouldShowMovWelcomeOnboarding(
    completed: Boolean,
    hasMovCloud: Boolean,
    hasAnyPlatformAuth: Boolean,
    hasPlayHistory: Boolean
): Boolean {
    if (completed) return false
    if (hasMovCloud || hasAnyPlatformAuth || hasPlayHistory) return false
    return true
}

internal object MovWelcomeOnboardingPrefs {
    fun isCompleted(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(MOV_ONBOARDING_PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_COMPLETED_V1, false)

    fun markCompleted(context: Context) {
        context.applicationContext
            .getSharedPreferences(MOV_ONBOARDING_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_COMPLETED_V1, true)
            .apply()
    }
}

object MovWelcomeOnboardingController {
    private val _replayTrigger = MutableStateFlow(0)
    internal val replayTrigger: StateFlow<Int> = _replayTrigger.asStateFlow()

    fun requestReplay() {
        _replayTrigger.value += 1
    }
}

@Composable
internal fun MovWelcomeOnboardingHost() {
    if (!ClassicalLowPower.enabled) return

    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val replayTrigger by MovWelcomeOnboardingController.replayTrigger.collectAsStateWithLifecycle()
    var lastHandledReplay by rememberSaveable { mutableIntStateOf(replayTrigger) }
    var visible by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(appContext) {
        val shouldShow = withContext(Dispatchers.IO) {
            val completed = MovWelcomeOnboardingPrefs.isCompleted(appContext)
            if (completed) return@withContext false

            val hasMovCloud = runCatching { WebDavStorage(appContext).isConfigured() }.getOrDefault(false)
            val hasBili = runCatching { AppContainer.biliCookieRepo.getCookiesOnce().isNotEmpty() }.getOrDefault(false)
            val hasNetease = runCatching { AppContainer.neteaseCookieRepo.getCookiesOnce().isNotEmpty() }.getOrDefault(false)
            val hasYouTube = runCatching { AppContainer.youtubeAuthRepo.getAuthOnce().hasSavedAuthMaterial() }.getOrDefault(false)
            val hasQq = runCatching { QqMusic.account().isNotEmpty() }.getOrDefault(false)
            val hasHistory = runCatching { AppContainer.playHistoryRepo.historyFlow.value.isNotEmpty() }.getOrDefault(false)

            val show = shouldShowMovWelcomeOnboarding(
                completed = false,
                hasMovCloud = hasMovCloud,
                hasAnyPlatformAuth = hasBili || hasNetease || hasYouTube || hasQq,
                hasPlayHistory = hasHistory
            )
            if (!show) {
                // Existing active user upgrading from an earlier version: mark silently without interrupting.
                MovWelcomeOnboardingPrefs.markCompleted(appContext)
            }
            show
        }
        if (shouldShow) {
            visible = true
        }
    }

    LaunchedEffect(replayTrigger) {
        if (replayTrigger > lastHandledReplay) {
            lastHandledReplay = replayTrigger
            visible = true
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220, easing = FastOutSlowInEasing)),
        exit = fadeOut(tween(180, easing = FastOutSlowInEasing))
    ) {
        MovWelcomeOnboardingScreen(
            onFinish = {
                MovWelcomeOnboardingPrefs.markCompleted(appContext)
                visible = false
            }
        )
    }
}

@Composable
private fun MovWelcomeOnboardingScreen(
    onFinish: () -> Unit
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val composeResources = LocalResources.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val steps = remember { MovWelcomeStep.entries }
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var inlineMessage by remember { mutableStateOf<String?>(null) }
    var loginSuccessTitle by remember { mutableStateOf<String?>(null) }

    // Platform auth sheets
    var showBiliSheet by remember { mutableStateOf(false) }
    var showBiliSavedCookieDialog by remember { mutableStateOf(false) }
    var biliSheetTab by rememberSaveable { mutableIntStateOf(0) }

    var showNeteaseSheet by remember { mutableStateOf(false) }
    var showNeteaseConfirm by remember { mutableStateOf(false) }
    var showNeteaseSavedCookieDialog by remember { mutableStateOf(false) }
    var neteaseMaskedPhone by remember { mutableStateOf<String?>(null) }
    var neteaseSheetTab by rememberSaveable { mutableIntStateOf(0) }

    var showQqSheet by remember { mutableStateOf(false) }
    var showQqSavedCookieDialog by remember { mutableStateOf(false) }
    var qqSheetTab by rememberSaveable { mutableIntStateOf(0) }
    var qqAccountId by remember { mutableStateOf("") }
    var qqChecking by remember { mutableStateOf(true) }

    var showYouTubeSheet by remember { mutableStateOf(false) }
    var showYouTubeSavedCookieDialog by remember { mutableStateOf(false) }
    var youTubeSheetTab by rememberSaveable { mutableIntStateOf(0) }

    // Mov. Cloud dialog
    var showMovCloudDialog by remember { mutableStateOf(false) }
    var movCloudInitialRegister by remember { mutableStateOf(true) }
    var showClearWebDavDialog by remember { mutableStateOf(false) }

    // Open Stats state
    val openStatsManager = remember(appContext) { OpenStatsManager(appContext) }
    var openStatsEnabled by remember { mutableStateOf(openStatsManager.isEnabled()) }

    val biliVm: BiliAuthViewModel = viewModel()
    val biliState by biliVm.uiState.collectAsStateWithLifecycle()
    val neteaseVm: NeteaseAuthViewModel = viewModel()
    val neteaseState by neteaseVm.uiState.collectAsStateWithLifecycle()
    val youTubeVm: YouTubeAuthViewModel = viewModel()
    val youTubeState by youTubeVm.uiState.collectAsStateWithLifecycle()
    val webDavVm: WebDavSyncViewModel = viewModel()
    val webDavState by webDavVm.uiState.collectAsStateWithLifecycle()
    val qqAccountRevision by QqMusic.accountRevision.collectAsStateWithLifecycle()

    LaunchedEffect(webDavVm, context) {
        webDavVm.initialize(context)
    }

    LaunchedEffect(qqAccountRevision) {
        qqChecking = true
        try {
            qqAccountId = withContext(Dispatchers.IO) { QqMusic.account() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            qqAccountId = ""
        } finally {
            qqChecking = false
        }
    }

    DisposableEffect(lifecycleOwner, biliVm, neteaseVm, youTubeVm) {
        fun refresh() {
            biliVm.refreshAuthHealth()
            neteaseVm.refreshAuthHealth()
            youTubeVm.refreshAuthHealth()
        }
        refresh()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(biliVm) {
        biliVm.events.collect { event ->
            when (event) {
                is BiliAuthEvent.ShowSnack -> inlineMessage = event.message
                BiliAuthEvent.LoginSuccess -> {
                    showBiliSavedCookieDialog = false
                    showBiliSheet = false
                    inlineMessage = null
                    loginSuccessTitle = composeResources.getString(R.string.settings_bili_login_success)
                    biliVm.refreshAuthHealth()
                }
            }
        }
    }

    LaunchedEffect(neteaseVm) {
        neteaseVm.events.collect { event ->
            when (event) {
                is NeteaseAuthEvent.ShowSnack -> inlineMessage = event.message
                is NeteaseAuthEvent.AskConfirmSend -> {
                    neteaseMaskedPhone = event.masked
                    showNeteaseConfirm = true
                }
                NeteaseAuthEvent.LoginSuccess -> {
                    showNeteaseSavedCookieDialog = false
                    showNeteaseSheet = false
                    inlineMessage = null
                    loginSuccessTitle = composeResources.getString(R.string.settings_netease_login_success)
                    neteaseVm.refreshAuthHealth()
                }
            }
        }
    }

    LaunchedEffect(youTubeVm) {
        youTubeVm.events.collect { event ->
            when (event) {
                is YouTubeAuthEvent.ShowSnack -> inlineMessage = event.message
                YouTubeAuthEvent.LoginSuccess -> {
                    showYouTubeSavedCookieDialog = false
                    showYouTubeSheet = false
                    inlineMessage = null
                    loginSuccessTitle = composeResources.getString(R.string.settings_youtube_login_success)
                    youTubeVm.refreshAuthHealth()
                }
            }
        }
    }

    BackHandler {
        if (stepIndex > 0) {
            stepIndex -= 1
        } else {
            onFinish()
        }
    }

    val colors = MaterialTheme.colorScheme

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .align(Alignment.Center)
                .padding(horizontal = 22.dp, vertical = 16.dp)
        ) {
            // Top bar: brand mark + step counter + skip
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.mov_brand_art),
                        contentDescription = null,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                    Text(
                        text = "Mov.",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = colors.onSurface
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = colors.surfaceContainerHigh
                    ) {
                        Text(
                            text = "${stepIndex + 1} / ${steps.size}",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
                HapticTextButton(onClick = onFinish) {
                    Text(
                        text = "跳过",
                        color = colors.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // 3-segment thin progress indicator
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                steps.indices.forEach { idx ->
                    val active = idx <= stepIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (active) colors.primary
                                else colors.outlineVariant.copy(alpha = 0.55f)
                            )
                    )
                }
            }

            Spacer(Modifier.height(22.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                AnimatedContent(
                    targetState = steps[stepIndex],
                    transitionSpec = {
                        val forward = targetState.ordinal >= initialState.ordinal
                        val slideIn = slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) {
                            if (forward) it / 8 else -it / 8
                        } + fadeIn(tween(200))
                        val slideOut = slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) {
                            if (forward) -it / 10 else it / 10
                        } + fadeOut(tween(160))
                        slideIn togetherWith slideOut
                    },
                    label = "mov_welcome_step"
                ) { step ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        when (step) {
                            MovWelcomeStep.Platforms -> MovWelcomePlatformsStep(
                                inlineMessage = inlineMessage,
                                onDismissInline = { inlineMessage = null },
                                biliState = biliState.health.state,
                                hasSavedBili = biliState.hasSavedCookies,
                                neteaseState = neteaseState.health.state,
                                hasSavedNetease = neteaseState.hasSavedCookies,
                                qqAccountId = qqAccountId,
                                qqChecking = qqChecking,
                                youTubeState = youTubeState.health.state,
                                hasSavedYouTube = youTubeState.hasSavedAuth,
                                onBiliClick = {
                                    inlineMessage = null
                                    if (biliState.hasSavedCookies) {
                                        showBiliSavedCookieDialog = true
                                    } else {
                                        biliSheetTab = 0
                                        showBiliSheet = true
                                    }
                                },
                                onNeteaseClick = {
                                    inlineMessage = null
                                    if (neteaseState.hasSavedCookies) {
                                        showNeteaseSavedCookieDialog = true
                                    } else {
                                        neteaseSheetTab = 0
                                        showNeteaseSheet = true
                                    }
                                },
                                onQqClick = {
                                    inlineMessage = null
                                    if (qqAccountId.isNotEmpty()) {
                                        showQqSavedCookieDialog = true
                                    } else {
                                        qqSheetTab = 0
                                        showQqSheet = true
                                    }
                                },
                                onYouTubeClick = {
                                    inlineMessage = null
                                    if (youTubeState.hasSavedAuth) {
                                        showYouTubeSavedCookieDialog = true
                                    } else {
                                        youTubeSheetTab = 0
                                        showYouTubeSheet = true
                                    }
                                }
                            )

                            MovWelcomeStep.CloudAndStats -> MovWelcomeCloudAndStatsStep(
                                webDavState = webDavState,
                                openStatsEnabled = openStatsEnabled,
                                onRegisterMovCloud = {
                                    webDavVm.clearMessages()
                                    movCloudInitialRegister = true
                                    showMovCloudDialog = true
                                },
                                onLoginMovCloud = {
                                    webDavVm.clearMessages()
                                    movCloudInitialRegister = false
                                    showMovCloudDialog = true
                                },
                                onToggleAutoSync = { enabled ->
                                    webDavVm.toggleAutoSync(context, enabled)
                                },
                                onOpenStatsChange = { enabled ->
                                    openStatsEnabled = enabled
                                    openStatsManager.setEnabled(enabled)
                                }
                            )

                            MovWelcomeStep.QuickTips -> MovWelcomeQuickTipsStep()
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Footer navigation buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (stepIndex > 0) {
                    HapticOutlinedButton(
                        onClick = { stepIndex -= 1 },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("上一步")
                    }
                } else {
                    Spacer(Modifier.weight(0.6f))
                }

                HapticButton(
                    onClick = {
                        if (stepIndex < steps.lastIndex) {
                            stepIndex += 1
                        } else {
                            onFinish()
                        }
                    },
                    modifier = Modifier.weight(1.4f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = if (stepIndex == steps.lastIndex) "开始使用 Mov." else "下一步"
                    )
                }
            }
        }
    }

    // Platform auth dialogs
    SettingsBiliAuthDialogs(
        showSheet = showBiliSheet,
        initialTab = biliSheetTab,
        onDismissSheet = { showBiliSheet = false },
        inlineMsg = inlineMessage,
        onInlineMsgChange = { inlineMessage = it },
        vm = biliVm,
        showSavedCookieDialog = showBiliSavedCookieDialog,
        onDismissSavedCookieDialog = { showBiliSavedCookieDialog = false },
        onOpenSheetAtTab = { tab ->
            inlineMessage = null
            biliSheetTab = tab
            showBiliSheet = true
        },
        onLogout = {
            showBiliSavedCookieDialog = false
            biliVm.clearCookies()
        },
        onBrowserLogin = null
    )
    SettingsNeteaseAuthDialogs(
        showSheet = showNeteaseSheet,
        initialTab = neteaseSheetTab,
        onDismissSheet = { showNeteaseSheet = false },
        inlineMsg = inlineMessage,
        onInlineMsgChange = { inlineMessage = it },
        showConfirmDialog = showNeteaseConfirm,
        confirmPhoneMasked = neteaseMaskedPhone,
        onDismissConfirmDialog = { showNeteaseConfirm = false },
        vm = neteaseVm,
        showSavedCookieDialog = showNeteaseSavedCookieDialog,
        onDismissSavedCookieDialog = { showNeteaseSavedCookieDialog = false },
        onOpenSheetAtTab = { tab ->
            inlineMessage = null
            neteaseSheetTab = tab
            showNeteaseSheet = true
        },
        onLogout = {
            showNeteaseSavedCookieDialog = false
            neteaseVm.clearCookies()
        },
        onBrowserLogin = null
    )
    SettingsQqAuthDialogs(
        showSheet = showQqSheet,
        initialTab = qqSheetTab,
        onDismissSheet = { showQqSheet = false },
        inlineMsg = inlineMessage,
        onInlineMsgChange = { inlineMessage = it },
        showSavedCookieDialog = showQqSavedCookieDialog,
        onDismissSavedCookieDialog = { showQqSavedCookieDialog = false },
        onOpenSheetAtTab = { tab ->
            inlineMessage = null
            qqSheetTab = tab
            showQqSheet = true
        },
        onLogout = {
            showQqSavedCookieDialog = false
            scope.launch {
                runCatching { QqMusic.setAccount(null) }
                qqAccountId = ""
            }
        },
        onSignedIn = { account, fromCookieImport ->
            inlineMessage = null
            showQqSheet = false
            qqAccountId = account
            qqChecking = false
            if (fromCookieImport) {
                loginSuccessTitle = composeResources.getString(R.string.qq_signed_in)
            }
        }
    )
    SettingsYouTubeAuthDialogs(
        showSheet = showYouTubeSheet,
        initialTab = youTubeSheetTab,
        onDismissSheet = { showYouTubeSheet = false },
        inlineMsg = inlineMessage,
        onInlineMsgChange = { inlineMessage = it },
        vm = youTubeVm,
        showSavedCookieDialog = showYouTubeSavedCookieDialog,
        onDismissSavedCookieDialog = { showYouTubeSavedCookieDialog = false },
        onOpenSheetAtTab = { tab ->
            inlineMessage = null
            youTubeSheetTab = tab
            showYouTubeSheet = true
        },
        onLogout = {
            showYouTubeSavedCookieDialog = false
            youTubeVm.clearAuth()
        }
    )
    SettingsWebDavDialogs(
        showWebDavConfigDialog = showMovCloudDialog,
        onShowWebDavConfigDialogChange = { show ->
            showMovCloudDialog = show
            if (!show) webDavVm.initialize(context)
        },
        showClearWebDavConfigDialog = showClearWebDavDialog,
        onShowClearWebDavConfigDialogChange = { showClearWebDavDialog = it },
        initialRegisterMode = movCloudInitialRegister,
        forceMovCloudMode = true
    )
    loginSuccessTitle?.let { title ->
        LoginSuccessDialog(
            title = title,
            onDismiss = { loginSuccessTitle = null }
        )
    }
}

@Composable
private fun MovStepHeading(
    kicker: String,
    title: String,
    subtitle: String
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = kicker,
            style = MaterialTheme.typography.labelLarge,
            color = colors.primary,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 32.sp
            ),
            color = colors.onSurface
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            lineHeight = 21.sp
        )
    }
}

@Composable
private fun MovWelcomePlatformsStep(
    inlineMessage: String?,
    onDismissInline: () -> Unit,
    biliState: SavedCookieAuthState,
    hasSavedBili: Boolean,
    neteaseState: SavedCookieAuthState,
    hasSavedNetease: Boolean,
    qqAccountId: String,
    qqChecking: Boolean,
    youTubeState: YouTubeAuthState,
    hasSavedYouTube: Boolean,
    onBiliClick: () -> Unit,
    onNeteaseClick: () -> Unit,
    onQqClick: () -> Unit,
    onYouTubeClick: () -> Unit
) {
    MovStepHeading(
        kicker = "第 1 步 · 音源平台",
        title = "关联你常用的音乐平台",
        subtitle = "不登录也能直接搜索录音或播放本地音频；连上常用平台后，可直接导入歌单、收藏夹并获得更高音质。"
    )
    Spacer(Modifier.height(4.dp))

    inlineMessage?.let {
        InlineMessage(text = it, onClose = onDismissInline)
    }

    MovPlatformOnboardingRow(
        source = MovRecordingSource.BILIBILI,
        title = stringResource(R.string.platform_bilibili),
        benefit = "追更关注 UP 主、导入收藏夹与高清音质",
        connected = biliState == SavedCookieAuthState.Valid,
        statusText = if (biliState == SavedCookieAuthState.Valid) "已连接" else "未连接",
        actionText = if (hasSavedBili) "管理" else "连接",
        onClick = onBiliClick
    )
    MovPlatformOnboardingRow(
        source = MovRecordingSource.NETEASE,
        title = stringResource(R.string.platform_netease),
        benefit = "导入个人歌单、专辑检索与会员音质",
        connected = neteaseState == SavedCookieAuthState.Valid,
        statusText = if (neteaseState == SavedCookieAuthState.Valid) "已连接" else "未连接",
        actionText = if (hasSavedNetease) "管理" else "连接",
        onClick = onNeteaseClick
    )
    val qqConnected = qqAccountId.isNotEmpty() && qqAccountId != "expired"
    MovPlatformOnboardingRow(
        source = MovRecordingSource.QQ,
        title = stringResource(R.string.qq_source),
        benefit = "古典唱片专辑检索、个人歌单与高品质播放",
        connected = qqConnected,
        statusText = when {
            qqChecking -> "检查中…"
            qqAccountId == "expired" -> "已过期"
            qqConnected -> "已连接"
            else -> "未连接"
        },
        actionText = if (qqAccountId.isNotEmpty()) "管理" else "连接",
        onClick = onQqClick
    )
    MovPlatformOnboardingRow(
        source = MovRecordingSource.YOUTUBE,
        title = stringResource(R.string.common_youtube),
        benefit = "海外古典曲库与个人播放列表",
        connected = youTubeState == YouTubeAuthState.Valid,
        statusText = if (youTubeState == YouTubeAuthState.Valid) "已连接" else "未连接",
        actionText = if (hasSavedYouTube) "管理" else "连接",
        onClick = onYouTubeClick
    )

    Spacer(Modifier.height(2.dp))
    Text(
        text = "可现在连接，也可以直接点「下一步」跳过，稍后随时在「设置 → 账号与音源」里配置。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun MovPlatformOnboardingRow(
    source: MovRecordingSource,
    title: String,
    benefit: String,
    connected: Boolean,
    statusText: String,
    actionText: String,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (connected) colors.primaryContainer.copy(alpha = 0.45f) else colors.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (connected) colors.primary.copy(alpha = 0.35f) else colors.outlineVariant.copy(alpha = 0.55f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(42.dp),
                shape = RoundedCornerShape(12.dp),
                color = colors.surfaceContainerHigh
            ) {
                Box(contentAlignment = Alignment.Center) {
                    MovSourceMark(
                        source = source,
                        size = 22.dp,
                        tint = movSourceMarkTint(source, colors.onSurface)
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (connected) colors.primary else colors.onSurfaceVariant
                    )
                }
                Text(
                    text = benefit,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            HapticOutlinedButton(
                onClick = onClick,
                modifier = Modifier.defaultMinSize(minWidth = 1.dp, minHeight = 34.dp),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = actionText,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun MovWelcomeCloudAndStatsStep(
    webDavState: WebDavSyncUiState,
    openStatsEnabled: Boolean,
    onRegisterMovCloud: () -> Unit,
    onLoginMovCloud: () -> Unit,
    onToggleAutoSync: (Boolean) -> Unit,
    onOpenStatsChange: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    MovStepHeading(
        kicker = "第 2 步 · 同步与统计",
        title = "直接注册账号开启云同步",
        subtitle = "不用配置服务器或 WebDAV。在这里注册一个 Mov. 账号，手机、电脑和网页端就能自动同步歌单与收听进度。"
    )
    Spacer(Modifier.height(4.dp))

    // Card 1: Mov. Cloud Sync
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = if (webDavState.isMovCloud) colors.primaryContainer.copy(alpha = 0.42f) else colors.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (webDavState.isMovCloud) colors.primary.copy(alpha = 0.4f) else colors.outlineVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.primaryContainer
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (webDavState.isMovCloud) Icons.Outlined.CloudDone else Icons.Outlined.CloudSync,
                            contentDescription = null,
                            tint = colors.onPrimaryContainer
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Mov. 跨端云同步",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )
                    Text(
                        text = if (webDavState.isMovCloud) {
                            "已登录 · ${webDavState.username}"
                        } else {
                            "只需用户名和密码，支持端到端加密与跨设备续听"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (webDavState.isMovCloud) colors.primary else colors.onSurfaceVariant
                    )
                }
            }

            if (webDavState.isMovCloud) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "自动同步歌单、收藏与统计",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurface
                        )
                        Text(
                            text = "换设备登录同一账号即可接续收听",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = webDavState.autoSyncEnabled,
                        onCheckedChange = onToggleAutoSync
                    )
                }
            } else {
                Text(
                    text = "同步内容包括歌单、我喜欢的音乐、最近播放、收听统计与跨设备续听；也可以稍后在设置里改用 GitHub 或自定义 WebDAV。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    lineHeight = 19.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HapticButton(
                        onClick = onRegisterMovCloud,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("注册新账号")
                    }
                    HapticOutlinedButton(
                        onClick = onLoginMovCloud,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("登录已有账号")
                    }
                }
            }
        }
    }

    // Card 2: Open Stats opt-in
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceContainerHigh
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.BarChart,
                            contentDescription = null,
                            tint = colors.primary
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "开放统计（可选）",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )
                    Text(
                        text = if (openStatsEnabled) "已开启 · 匿名贡献古典收听趋势" else "默认关闭 · 匿名参与社区收听榜单",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (openStatsEnabled) colors.primary else colors.onSurfaceVariant
                    )
                }
                Switch(
                    checked = openStatsEnabled,
                    onCheckedChange = onOpenStatsChange
                )
            }
            Text(
                text = "仅上传去标识化的曲库标准 ID、来源与每日收听时长，不上传标题、本地路径、歌单或账号信息，与私人云同步完全独立。随时可在「设置 → 关于」查看内容或一键撤回。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                lineHeight = 19.sp
            )
        }
    }
}

@Composable
private fun MovWelcomeQuickTipsStep() {
    MovStepHeading(
        kicker = "第 3 步 · 快速上手",
        title = "几个容易错过的好用细节",
        subtitle = "花十秒扫一眼，日常听古典会顺手很多。"
    )
    Spacer(Modifier.height(4.dp))

    MovQuickTipCard(
        icon = Icons.AutoMirrored.Outlined.QueueMusic,
        title = "只收藏想要的乐章",
        body = "在 B 站播放页长按封面，打开分 P 列表点「多选」，勾选需要的乐章就能按顺序一起加入歌单。"
    )
    MovQuickTipCard(
        icon = Icons.Outlined.Explore,
        title = "聚合搜索与跨平台混排",
        body = "在「探索」搜作品名即可横向对比各平台录音；本地文件、B 站、网易云和 QQ 音乐可以放进同一张歌单连播。"
    )
    MovQuickTipCard(
        icon = Icons.Outlined.AutoAwesome,
        title = "智能歌单 & 实听统计",
        body = "忘了原视频标题也没关系，「智能歌单」自动按作曲家、作品与演奏者归档听过的录音；统计按真实收听时长累计。"
    )
    MovQuickTipCard(
        icon = Icons.Outlined.Swipe,
        title = "播放页手势",
        body = "封面左滑看队列、右滑看简介与评论（支持点击评论时间戳跳转）、长按红心选歌单。首次进播放页也有气泡提示。"
    )

    Spacer(Modifier.height(2.dp))
    Text(
        text = "之后随时可以在「设置 → 关于」重看新手引导或打开完整使用指南。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun MovQuickTipCard(
    icon: ImageVector,
    title: String,
    body: String
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Surface(
                modifier = Modifier.size(38.dp),
                shape = RoundedCornerShape(10.dp),
                color = colors.primaryContainer.copy(alpha = 0.7f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = colors.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    lineHeight = 19.sp
                )
            }
        }
    }
}
