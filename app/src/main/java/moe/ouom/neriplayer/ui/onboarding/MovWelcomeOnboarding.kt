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
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import moe.ouom.neriplayer.core.demo.MovDemoStub
import moe.ouom.neriplayer.data.auth.common.SavedCookieAuthState
import moe.ouom.neriplayer.data.auth.youtube.YouTubeAuthState
import moe.ouom.neriplayer.data.stats.OpenStatsManager
import moe.ouom.neriplayer.data.sync.webdav.MovCredentialVaultStore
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
private const val KEY_COMPLETED_V2 = "completed_v2"
private const val KEY_HINTS_RESET_V2 = "hints_reset_v2"

internal enum class MovWelcomeStep {
    Platforms,
    Account
}

internal fun shouldShowMovWelcomeOnboarding(
    completed: Boolean,
    hasMovCloud: Boolean,
    hasAnyPlatformAuth: Boolean,
    hasPlayHistory: Boolean
): Boolean {
    // 0.2.0 replays onboarding once for upgrading users until they complete v2.
    return !completed
}

internal object MovWelcomeOnboardingPrefs {
    fun isCompleted(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(MOV_ONBOARDING_PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_COMPLETED_V2, false)

    fun markCompleted(context: Context) {
        context.applicationContext
            .getSharedPreferences(MOV_ONBOARDING_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_COMPLETED_V2, true)
            .apply()
    }

    fun consumeHintsResetForV2(context: Context): Boolean {
        val prefs = context.applicationContext
            .getSharedPreferences(MOV_ONBOARDING_PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_HINTS_RESET_V2, false)) return false
        prefs.edit().putBoolean(KEY_HINTS_RESET_V2, true).apply()
        return true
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
        if (MovDemoStub.enabled) {
            if (MovDemoStub.pendingScreen.value == "onboarding") {
                visible = true
            }
            return@LaunchedEffect
        }
        val shouldShow = withContext(Dispatchers.IO) {
            if (MovWelcomeOnboardingPrefs.consumeHintsResetForV2(appContext)) {
                moe.ouom.neriplayer.ui.component.classical.resetAllMovCoachHints(appContext)
            }
            val completed = MovWelcomeOnboardingPrefs.isCompleted(appContext)
            shouldShowMovWelcomeOnboarding(
                completed = completed,
                hasMovCloud = false,
                hasAnyPlatformAuth = false,
                hasPlayHistory = false
            )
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

    if (MovDemoStub.enabled) {
        val demoScreen by MovDemoStub.pendingScreen.collectAsStateWithLifecycle()
        val demoSeq by MovDemoStub.pendingScreenSeq.collectAsStateWithLifecycle()
        LaunchedEffect(demoScreen, demoSeq) {
            visible = demoScreen == "onboarding"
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
                if (MovDemoStub.enabled) {
                    MovDemoStub.clearOnboardingRequest()
                }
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
    var showBiliSheet by rememberSaveable { mutableStateOf(false) }
    var showBiliSavedCookieDialog by rememberSaveable { mutableStateOf(false) }
    var biliSheetTab by rememberSaveable { mutableIntStateOf(0) }

    var showNeteaseSheet by rememberSaveable { mutableStateOf(false) }
    var showNeteaseConfirm by rememberSaveable { mutableStateOf(false) }
    var showNeteaseSavedCookieDialog by rememberSaveable { mutableStateOf(false) }
    var neteaseMaskedPhone by rememberSaveable { mutableStateOf<String?>(null) }
    var neteaseSheetTab by rememberSaveable { mutableIntStateOf(0) }

    var showQqSheet by rememberSaveable { mutableStateOf(false) }
    var showQqSavedCookieDialog by rememberSaveable { mutableStateOf(false) }
    var qqSheetTab by rememberSaveable { mutableIntStateOf(0) }
    var qqAccountId by remember { mutableStateOf("") }
    var qqChecking by remember { mutableStateOf(true) }

    var showYouTubeSheet by rememberSaveable { mutableStateOf(false) }
    var showYouTubeSavedCookieDialog by rememberSaveable { mutableStateOf(false) }
    var youTubeSheetTab by rememberSaveable { mutableIntStateOf(0) }

    // Mov. Cloud dialog
    var showMovCloudDialog by remember { mutableStateOf(false) }
    var movCloudInitialRegister by remember { mutableStateOf(true) }
    var showClearWebDavDialog by remember { mutableStateOf(false) }

    // Open Stats state: default-checked only for brand-new users in onboarding, committed on finish (not skip)
    val openStatsManager = remember(appContext) { OpenStatsManager(appContext) }
    var openStatsEnabled by remember {
        mutableStateOf(
            if (openStatsManager.hasExplicitChoice()) openStatsManager.isEnabled() else true
        )
    }

    val biliVm: BiliAuthViewModel = viewModel()
    val biliState by biliVm.uiState.collectAsStateWithLifecycle()
    val neteaseVm: NeteaseAuthViewModel = viewModel()
    val neteaseState by neteaseVm.uiState.collectAsStateWithLifecycle()
    val youTubeVm: YouTubeAuthViewModel = viewModel()
    val youTubeState by youTubeVm.uiState.collectAsStateWithLifecycle()
    val webDavVm: WebDavSyncViewModel = viewModel()
    val webDavState by webDavVm.uiState.collectAsStateWithLifecycle()
    val credStore = remember(appContext) { MovCredentialVaultStore(appContext) }
    var platformCredSyncEnabled by remember { mutableStateOf(true) }
    val qqAccountRevision by QqMusic.accountRevision.collectAsStateWithLifecycle()

    LaunchedEffect(webDavVm, context) {
        webDavVm.initialize(context)
    }

    LaunchedEffect(webDavState.isMovCloud, webDavState.username, showMovCloudDialog) {
        if (webDavState.isMovCloud && webDavState.username.isNotBlank()) {
            platformCredSyncEnabled = withContext(Dispatchers.IO) {
                credStore.isSyncEnabled(webDavState.username)
            }
        }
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
                        text = stringResource(R.string.mov_onboard_skip),
                        color = colors.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // 2-segment thin progress indicator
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
                            MovWelcomeStep.Account -> MovWelcomeAccountStep(
                                webDavState = webDavState,
                                platformCredSyncEnabled = platformCredSyncEnabled,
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
                                onTogglePlatformCredSync = { enabled ->
                                    val account = webDavState.username
                                    if (account.isNotBlank()) {
                                        platformCredSyncEnabled = enabled
                                        scope.launch(Dispatchers.IO) {
                                            credStore.setSyncEnabled(account, enabled)
                                            credStore.setAutoRestoreEnabled(account, enabled)
                                            if (enabled && webDavState.hasRecovery && !webDavState.requiresRecovery) {
                                                moe.ouom.neriplayer.data.sync.webdav.MovAccountBindingClient
                                                    .autoSyncWithMasterKey(appContext, enableIfNoCloudVault = true)
                                            }
                                        }
                                    }
                                },
                                onOpenStatsChange = { enabled ->
                                    openStatsEnabled = enabled
                                }
                            )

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
                                },
                                onJumpToAccount = { stepIndex = MovWelcomeStep.Account.ordinal }
                            )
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
                        Text(stringResource(R.string.mov_onboard_prev))
                    }
                } else {
                    Spacer(Modifier.weight(0.6f))
                }

                HapticButton(
                    onClick = {
                        if (stepIndex < steps.lastIndex) {
                            stepIndex += 1
                        } else {
                            openStatsManager.setEnabled(openStatsEnabled)
                            onFinish()
                        }
                    },
                    modifier = Modifier.weight(1.4f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = stringResource(if (stepIndex == steps.lastIndex) R.string.mov_onboard_start else R.string.mov_onboard_next)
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
    title: String,
    subtitle: String
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
private fun MovWelcomeAccountStep(
    webDavState: WebDavSyncUiState,
    platformCredSyncEnabled: Boolean,
    openStatsEnabled: Boolean,
    onRegisterMovCloud: () -> Unit,
    onLoginMovCloud: () -> Unit,
    onToggleAutoSync: (Boolean) -> Unit,
    onTogglePlatformCredSync: (Boolean) -> Unit,
    onOpenStatsChange: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    MovStepHeading(
        title = stringResource(R.string.mov_onboard_account_title),
        subtitle = stringResource(R.string.mov_onboard_account_sub)
    )
    Spacer(Modifier.height(4.dp))

    // Card 1: Mov. Cloud
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = if (webDavState.isMovCloud) colors.primaryContainer.copy(alpha = 0.42f) else colors.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (webDavState.isMovCloud) colors.primary.copy(alpha = 0.4f) else colors.outlineVariant.copy(alpha = 0.55f)
        )
    ) {
        if (webDavState.isMovCloud) {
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
                        modifier = Modifier.size(40.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.primaryContainer
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.CloudDone,
                                contentDescription = null,
                                tint = colors.onPrimaryContainer
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.mov_onboard_signed_in_as, webDavState.username),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.mov_onboard_sync_library),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = webDavState.autoSyncEnabled,
                        onCheckedChange = onToggleAutoSync
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.mov_onboard_sync_platforms),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (webDavState.hasRecovery) colors.onSurface else colors.onSurfaceVariant
                        )
                        if (!webDavState.hasRecovery && !webDavState.requiresRecovery) {
                            Text(
                                text = stringResource(R.string.mov_onboard_legacy_no_e2ee),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = platformCredSyncEnabled && webDavState.hasRecovery,
                        enabled = webDavState.hasRecovery,
                        onCheckedChange = onTogglePlatformCredSync
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HapticButton(
                    onClick = onRegisterMovCloud,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(stringResource(R.string.mov_onboard_register))
                }
                HapticOutlinedButton(
                    onClick = onLoginMovCloud,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(stringResource(R.string.mov_onboard_login))
                }
            }
        }
    }

    Text(
        text = stringResource(R.string.mov_onboard_proxy_hint),
        style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp)
    )

    // Card 2: Compact Single-Row Open Stats Toggle
    var showOpenStatsInfo by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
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
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.mov_onboard_open_stats_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )
                    IconButton(
                        onClick = { showOpenStatsInfo = true },
                        modifier = Modifier.size(22.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = stringResource(R.string.mov_onboard_open_stats_info_label),
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.mov_onboard_open_stats_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            Switch(
                checked = openStatsEnabled,
                onCheckedChange = onOpenStatsChange
            )
        }
    }

    if (showOpenStatsInfo) {
        AlertDialog(
            onDismissRequest = { showOpenStatsInfo = false },
            title = { Text(stringResource(R.string.mov_onboard_open_stats_info_title)) },
            text = {
                Text(
                    text = stringResource(R.string.mov_onboard_open_stats_info_body),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                TextButton(onClick = { showOpenStatsInfo = false }) {
                    Text(stringResource(R.string.mov_common_close))
                }
            }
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
    onYouTubeClick: () -> Unit,
    onJumpToAccount: () -> Unit
) {
    MovStepHeading(
        title = stringResource(R.string.mov_onboard_platforms_title),
        subtitle = stringResource(R.string.mov_onboard_platforms_sub)
    )
    Spacer(Modifier.height(4.dp))

    inlineMessage?.let {
        InlineMessage(text = it, onClose = onDismissInline)
    }

    val statusConnected = stringResource(R.string.mov_onboard_status_connected)
    val statusChecking = stringResource(R.string.mov_onboard_status_checking)
    val statusExpired = stringResource(R.string.mov_onboard_status_expired)
    val actionManage = stringResource(R.string.mov_onboard_action_manage)
    val actionConnect = stringResource(R.string.mov_onboard_action_connect)

    val biliConnected = biliState == SavedCookieAuthState.Valid
    MovPlatformOnboardingRow(
        source = MovRecordingSource.BILIBILI,
        title = stringResource(R.string.platform_bilibili),
        connected = biliConnected,
        expired = false,
        statusText = when (biliState) {
            SavedCookieAuthState.Valid -> statusConnected
            SavedCookieAuthState.Checking -> statusChecking
            SavedCookieAuthState.Missing -> null
        },
        actionText = if (hasSavedBili) actionManage else actionConnect,
        onClick = onBiliClick
    )

    val neteaseConnected = neteaseState == SavedCookieAuthState.Valid
    MovPlatformOnboardingRow(
        source = MovRecordingSource.NETEASE,
        title = stringResource(R.string.platform_netease),
        connected = neteaseConnected,
        expired = false,
        statusText = when (neteaseState) {
            SavedCookieAuthState.Valid -> statusConnected
            SavedCookieAuthState.Checking -> statusChecking
            SavedCookieAuthState.Missing -> null
        },
        actionText = if (hasSavedNetease) actionManage else actionConnect,
        onClick = onNeteaseClick
    )

    val qqConnected = qqAccountId.isNotEmpty() && qqAccountId != "expired"
    val qqExpired = qqAccountId == "expired"
    MovPlatformOnboardingRow(
        source = MovRecordingSource.QQ,
        title = stringResource(R.string.qq_source),
        connected = qqConnected,
        expired = qqExpired,
        statusText = when {
            qqChecking -> statusChecking
            qqExpired -> statusExpired
            qqConnected -> statusConnected
            else -> null
        },
        actionText = if (qqAccountId.isNotEmpty()) actionManage else actionConnect,
        onClick = onQqClick
    )

    Spacer(Modifier.height(2.dp))
    Text(
        text = stringResource(R.string.mov_onboard_have_account),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onJumpToAccount)
            .padding(horizontal = 4.dp, vertical = 6.dp)
    )
}

@Composable
private fun MovPlatformOnboardingRow(
    source: MovRecordingSource,
    title: String,
    connected: Boolean,
    expired: Boolean,
    statusText: String?,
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
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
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
            Row(
                modifier = Modifier.weight(1f),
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
                if (statusText != null) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            expired -> colors.error
                            connected -> colors.primary
                            else -> colors.onSurfaceVariant
                        },
                        maxLines = 1
                    )
                }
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
