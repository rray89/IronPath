package com.example.ironpath

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ironpath.data.backup.InstallationGuard
import com.example.ironpath.data.onboarding.OnboardingRepository
import com.example.ironpath.domain.account.AccountContextReader
import com.example.ironpath.domain.account.AccountCredentialActivityHost
import com.example.ironpath.domain.account.AccountDeletionManager
import com.example.ironpath.domain.account.AccountDeletionProgress
import com.example.ironpath.domain.account.AccountDeletionResult
import com.example.ironpath.domain.account.AccountExperienceCapabilities
import com.example.ironpath.domain.account.AccountGateway
import com.example.ironpath.domain.account.AccountState
import com.example.ironpath.domain.time.TimeProvider
import com.example.ironpath.notification.WorkoutNotificationController
import com.example.ironpath.ui.components.IronPathWordmark
import com.example.ironpath.ui.navigation.BottomNavItem
import com.example.ironpath.ui.navigation.IronPathDrawer
import com.example.ironpath.ui.navigation.IronPathNavHost
import com.example.ironpath.ui.navigation.Route
import com.example.ironpath.ui.navigation.TopNavigationIcon
import com.example.ironpath.ui.navigation.navigationChrome
import com.example.ironpath.ui.navigation.startupRoute
import com.example.ironpath.ui.screens.accountbackup.ACCOUNT_EXPERIENCE_PREVIEW_ENABLED
import com.example.ironpath.ui.screens.accountbackup.AccountBackupViewModel
import com.example.ironpath.ui.screens.accountbackup.ManualBackupActions
import com.example.ironpath.ui.screens.accountbackup.ManualBackupUiState
import com.example.ironpath.ui.screens.accountbackup.accountExperiencePreviewTopBarTitle
import com.example.ironpath.ui.screens.accountbackup.isAccountBackupRoute
import com.example.ironpath.ui.testing.TestTags
import com.example.ironpath.ui.theme.IronPathTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val COLD_SPLASH_MINIMUM_MS = 1_000L
private const val STARTUP_SPLASH_TIMEOUT_MS = 2_000L

internal fun shouldKeepStartupSplash(
    loading: Boolean,
    elapsedMillis: Long,
    coldStart: Boolean = true,
): Boolean =
    elapsedMillis < STARTUP_SPLASH_TIMEOUT_MS &&
        (loading || (coldStart && elapsedMillis < COLD_SPLASH_MINIMUM_MS))

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    companion object {
        // Activity creation is serialized on the main thread. Only the first launch
        // in this process gets the logo minimum, never rotation or a warm relaunch.
        private var firstLaunch = true

        private const val EXTRA_OPEN_ACTIVE = "open_active"

        /** Brings the app forward on Active, reusing an open activity. */
        fun openActiveIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_OPEN_ACTIVE, true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    private var openActiveRequested by mutableStateOf(false)

    @Inject lateinit var timeProvider: TimeProvider

    @Inject lateinit var onboardingRepository: OnboardingRepository

    @Inject lateinit var installationGuard: InstallationGuard

    @Inject lateinit var accountDeletionManager: AccountDeletionManager

    @Inject lateinit var accountGateway: AccountGateway

    @Inject lateinit var accountExperienceCapabilities: AccountExperienceCapabilities

    @Inject lateinit var accountContextReader: AccountContextReader

    @Inject lateinit var accountCredentialActivityHost: AccountCredentialActivityHost

    @Inject lateinit var workoutNotification: WorkoutNotificationController

    override fun onCreate(savedInstanceState: Bundle?) {
        val startedAt = SystemClock.elapsedRealtime()
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        val coldStart = firstLaunch
        val freshLaunch = savedInstanceState == null
        firstLaunch = false
        // Reopening from Recents repeats the old intent, so it is not a new tap.
        if (freshLaunch && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            openActiveRequested = intent.getBooleanExtra(EXTRA_OPEN_ACTIVE, false)
        }
        var contentReady by mutableStateOf(false)
        val onContentReady = { contentReady = true }
        splash.setKeepOnScreenCondition {
            shouldKeepStartupSplash(
                !contentReady,
                SystemClock.elapsedRealtime() - startedAt,
                coldStart
            )
        }
        accountCredentialActivityHost.attach(this)
        // IronPath renders dark surfaces even when the system uses light mode.
        val barStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        setContent {
            LaunchedEffect(accountGateway) {
                accountGateway.sessionChanges.collect { accountGateway.reconcileSessionChange() }
            }
            IronPathTheme {
                var startup by remember { mutableStateOf<StartupState>(StartupState.Loading) }
                var startupAttempt by remember { mutableIntStateOf(0) }
                // Restored routes can have their own loading states. Measure only new launches
                // into Entry, Home or recovery. A draw timeout never sets contentReady.
                if (freshLaunch) ReportDrawnWhen { contentReady }
                if (
                    startup is StartupState.ProfileVerificationUnavailable ||
                        startup is StartupState.DeletionPending
                ) {
                    SideEffect(onContentReady)
                    // Training data is closed or being deleted, so it must not stay on display.
                    LaunchedEffect(Unit) { workoutNotification.clear() }
                }

                suspend fun readReadyProfile(expectedGeneration: Long? = null): StartupState {
                    try {
                        val observed = accountContextReader.read()
                        val onboardingCompleted = onboardingRepository.isCompleted()
                        val confirmed = accountContextReader.read()
                        if (
                            observed.profileGeneration != confirmed.profileGeneration ||
                                (expectedGeneration != null &&
                                    observed.profileGeneration != expectedGeneration)
                        ) {
                            return StartupState.ProfileVerificationUnavailable
                        }
                        return StartupState.Ready(
                            onboardingCompleted = onboardingCompleted,
                            profileGeneration = confirmed.profileGeneration,
                        )
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        return StartupState.ProfileVerificationUnavailable
                    }
                }
                suspend fun prepareApp(): StartupState {
                    val deletion =
                        try {
                            accountDeletionManager.recoverAtStartup()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            AccountDeletionResult.Unavailable
                        }
                    return when (deletion) {
                        AccountDeletionResult.Idle,
                        AccountDeletionResult.Completed -> {
                            try {
                                accountGateway.reconcileAfterDeletionRecovery()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                // Keep the existing recoverable account state available to the UI.
                            }
                            when (val accountState = accountGateway.state.value) {
                                is AccountState.AccountDeletionPending ->
                                    return StartupState.DeletionPending(accountState.progress)
                                AccountState.DeletingAccount -> {
                                    val pending =
                                        try {
                                            accountDeletionManager.pending()
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            null
                                        }
                                    return StartupState.DeletionPending(pending)
                                }
                                else -> Unit
                            }
                            runCatching { installationGuard.validate() }
                            readReadyProfile()
                        }
                        is AccountDeletionResult.RetryRequired ->
                            StartupState.DeletionPending(deletion.progress)
                        AccountDeletionResult.Unavailable -> {
                            val pending =
                                try {
                                    accountDeletionManager.pending()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    null
                                }
                            StartupState.DeletionPending(pending)
                        }
                    }
                }
                LaunchedEffect(accountDeletionManager, accountContextReader, startupAttempt) {
                    startup = prepareApp()
                    try {
                        accountContextReader.changes.collect {
                            val ready = startup as? StartupState.Ready ?: return@collect
                            val observedGeneration =
                                try {
                                    accountContextReader.read().profileGeneration
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    startup = StartupState.ProfileVerificationUnavailable
                                    return@collect
                                }
                            if (observedGeneration == ready.profileGeneration) return@collect
                            startup = StartupState.VerifyingProfile
                            withFrameNanos {}
                            val settledAccountState =
                                accountGateway.state.first {
                                    it != AccountState.DeletingAccount &&
                                        it != AccountState.SigningOut
                                }
                            if (settledAccountState is AccountState.AccountDeletionPending) {
                                startup = StartupState.DeletionPending(settledAccountState.progress)
                                return@collect
                            }
                            startup = readReadyProfile(expectedGeneration = observedGeneration)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        startup = StartupState.ProfileVerificationUnavailable
                    }
                }
                when (val current = startup) {
                    StartupState.Loading ->
                        AccountDeletionStartupScreen(
                            title = "Opening IronPath",
                            detail = "Checking account and local data status.",
                        )
                    StartupState.VerifyingProfile ->
                        AccountDeletionStartupScreen(
                            title = "Checking local profile",
                            detail =
                                "Verifying the current training profile and onboarding status.",
                        )
                    StartupState.ProfileVerificationUnavailable ->
                        AccountDeletionStartupScreen(
                            title = "Local profile unavailable",
                            detail =
                                "IronPath couldn't verify the local profile and onboarding state. " +
                                    "Training data stays closed until verification succeeds.",
                            retryLabel = "RETRY",
                            onRetry = {
                                startup = StartupState.VerifyingProfile
                                startupAttempt++
                            },
                        )
                    is StartupState.DeletionPending ->
                        AccountDeletionStartupScreen(
                            title = "Finishing account deletion",
                            detail =
                                "IronPath will open after the saved deletion steps finish. " +
                                    "Training data stays unavailable while cleanup is pending.",
                            onRetry = {
                                startup = StartupState.VerifyingProfile
                                startupAttempt++
                            },
                        )
                    is StartupState.Ready -> {
                        val accountViewModel =
                            if (ACCOUNT_EXPERIENCE_PREVIEW_ENABLED)
                                hiltViewModel<AccountBackupViewModel>()
                            else null
                        val accountState =
                            accountViewModel?.state?.collectAsStateWithLifecycle()?.value
                                ?: AccountState.LocalOnly
                        val manualState =
                            accountViewModel?.manual?.collectAsStateWithLifecycle()?.value
                                ?: ManualBackupUiState()
                        key(current.profileGeneration) {
                            LaunchedEffect(Unit) { workoutNotification.run() }
                            IronPathApp(
                                openActiveRequested = openActiveRequested,
                                onOpenActiveHandled = { openActiveRequested = false },
                                timeProvider = timeProvider,
                                verifiedProfileGeneration = current.profileGeneration,
                                onboardingCompleted = current.onboardingCompleted,
                                onContentReady = onContentReady,
                                onCompleteOnboarding = onboardingRepository::complete,
                                accountState = accountState,
                                accountSignInAvailable = accountExperienceCapabilities.canSignIn,
                                manualBackupState = manualState,
                                manualBackupActions =
                                    ManualBackupActions(
                                        cancelReview = { accountViewModel?.leave {} },
                                        previewBackup = { accountViewModel?.previewBackup() },
                                        previewSync = { accountViewModel?.previewSync() },
                                        previewRestore = { accountViewModel?.previewRestore() },
                                        previewUndo = { accountViewModel?.previewUndo() },
                                        selectResolution = {
                                            accountViewModel?.selectResolution(it)
                                        },
                                        confirmDestructive = {
                                            accountViewModel?.confirmDestructive(it)
                                        },
                                        confirmActiveWorkoutDiscard = {
                                            accountViewModel?.confirmActiveWorkoutDiscard(it)
                                        },
                                        holdGuidance = { accountViewModel?.holdGuidance() },
                                        confirm = { accountViewModel?.confirm() },
                                        keepDeviceEmpty = { accountViewModel?.keepDeviceEmpty() },
                                        recoverUnreadableSession = {
                                            accountViewModel?.recoverUnreadableSession()
                                        },
                                        openSignOutReview = {
                                            accountViewModel?.openSignOutReview()
                                        },
                                        dismissSignOutReview = {
                                            accountViewModel?.dismissSignOutReview()
                                        },
                                        chooseSignOutChoice = {
                                            accountViewModel?.chooseSignOutChoice(it)
                                        },
                                        requestRemoveConfirmation = {
                                            accountViewModel?.requestRemoveConfirmation()
                                        },
                                        dismissRemoveConfirmation = {
                                            accountViewModel?.dismissRemoveConfirmation()
                                        },
                                        confirmSignOut = { accountViewModel?.confirmSignOut(it) },
                                        retrySignOut = { accountViewModel?.retrySignOut() },
                                        openDeleteReview = { accountViewModel?.openDeleteReview() },
                                        dismissDeleteReview = {
                                            accountViewModel?.dismissDeleteReview()
                                        },
                                        continueAccountDeletion = {
                                            accountViewModel?.continueAccountDeletion()
                                        },
                                        confirmAccountDeletion = {
                                            accountViewModel?.confirmAccountDeletion()
                                        },
                                        retryAccountDeletion = {
                                            accountViewModel?.retryAccountDeletion()
                                        },
                                        setAutoBackup = { accountViewModel?.setAutoBackup(it) },
                                        acknowledgeDeletionNavigation = {
                                            accountViewModel?.acknowledgeDeletionNavigation(it)
                                        },
                                    ),
                                onAccountSignIn = { accountViewModel?.signIn() },
                                onAccountRetry = { accountViewModel?.refresh() },
                                onAccountLeave = { onLeave ->
                                    accountViewModel?.leave(onLeave) ?: onLeave()
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_ACTIVE, false)) openActiveRequested = true
    }

    override fun onDestroy() {
        accountCredentialActivityHost.detach(this)
        super.onDestroy()
    }

    private sealed interface StartupState {
        data object Loading : StartupState

        data object VerifyingProfile : StartupState

        data object ProfileVerificationUnavailable : StartupState

        data class Ready(
            val onboardingCompleted: Boolean,
            val profileGeneration: Long,
        ) : StartupState

        data class DeletionPending(val progress: AccountDeletionProgress?) : StartupState
    }

    @Composable
    private fun AccountDeletionStartupScreen(
        title: String,
        detail: String,
        retryLabel: String = "RETRY DELETION",
        onRetry: (() -> Unit)? = null,
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                Text(title, style = MaterialTheme.typography.headlineMedium)
                Text(detail, style = MaterialTheme.typography.bodyLarge)
                onRetry?.let { retry ->
                    Button(onClick = retry, modifier = Modifier.fillMaxWidth()) { Text(retryLabel) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IronPathApp(
    timeProvider: TimeProvider,
    verifiedProfileGeneration: Long = 0L,
    navController: NavHostController = rememberNavController(),
    onboardingCompleted: Boolean = false,
    onCompleteOnboarding: suspend () -> Boolean = { true },
    accountState: AccountState = AccountState.LocalOnly,
    accountSignInAvailable: Boolean = true,
    manualBackupState: ManualBackupUiState = ManualBackupUiState(),
    manualBackupActions: ManualBackupActions = ManualBackupActions(),
    onAccountSignIn: () -> Unit = {},
    onAccountRetry: () -> Unit = {},
    onAccountLeave: (() -> Unit) -> Unit = { it() },
    onContentReady: () -> Unit = {},
    openActiveRequested: Boolean = false,
    onOpenActiveHandled: () -> Unit = {},
) {
    val onAccountBack: () -> Unit = {
        onAccountLeave {
            if (isAccountBackupRoute(navController.currentDestination?.route))
                navController.popBackStack()
        }
    }
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val deletionCompletionTargetGeneration =
        manualBackupState.accountDeletion.completionTargetGeneration
    val deletionCompletionDestination = startupRoute(onboardingCompleted)
    LaunchedEffect(
        deletionCompletionTargetGeneration,
        verifiedProfileGeneration,
        deletionCompletionDestination,
        currentRoute,
    ) {
        val targetGeneration = deletionCompletionTargetGeneration ?: return@LaunchedEffect
        if (targetGeneration != verifiedProfileGeneration || currentRoute == null) {
            return@LaunchedEffect
        }
        if (currentRoute != deletionCompletionDestination) {
            navController.navigate(deletionCompletionDestination) {
                popUpTo(0) { inclusive = true }
                launchSingleTop = true
            }
        } else {
            manualBackupActions.acknowledgeDeletionNavigation(targetGeneration)
        }
    }
    val chrome = navigationChrome(currentRoute)
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()
    val menuFocusRequester = remember { FocusRequester() }
    var drawerBackInterceptEnabled by remember { mutableStateOf(false) }
    var restoreMenuFocusOnClose by remember { mutableStateOf(false) }
    val drawerConcealsAppContent =
        drawerBackInterceptEnabled || drawerState.currentValue != DrawerValue.Closed

    LaunchedEffect(openActiveRequested, currentRoute) {
        if (!openActiveRequested || currentRoute == null) return@LaunchedEffect
        // An account review holds choices the person has not confirmed, so leave it open. Entry
        // means onboarding is not done.
        if (
            currentRoute != Route.ACTIVE &&
                currentRoute != Route.ENTRY &&
                !isAccountBackupRoute(currentRoute)
        ) {
            navController.navigate(Route.ACTIVE) {
                popUpTo(Route.HOME) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
        onOpenActiveHandled()
        coroutineScope.launch { drawerState.close() }
    }

    var devTapCount by remember { mutableIntStateOf(0) }
    var devLastTapAt by remember { mutableLongStateOf(0L) }

    LaunchedEffect(drawerState.currentValue, chrome.navigationIcon) {
        drawerBackInterceptEnabled = drawerState.currentValue == DrawerValue.Open
        if (drawerState.currentValue == DrawerValue.Open) {
            restoreMenuFocusOnClose = true
        } else if (restoreMenuFocusOnClose) {
            if (chrome.navigationIcon == TopNavigationIcon.Menu) {
                withFrameNanos {}
                menuFocusRequester.requestFocus()
            }
            restoreMenuFocusOnClose = false
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = chrome.drawerEnabled,
        drawerContent = {
            IronPathDrawer(
                accountState = accountState,
                selectedRoute = currentRoute,
                onDestinationSelected = { route ->
                    drawerBackInterceptEnabled = false
                    coroutineScope.launch {
                        drawerState.close()
                        navController.navigate(route) { launchSingleTop = true }
                    }
                },
            )
        },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                modifier =
                    Modifier.fillMaxSize().testTag(TestTags.APP_CONTENT).semantics {
                        testTagsAsResourceId = true
                        if (drawerConcealsAppContent) hideFromAccessibility()
                    },
                topBar = {
                    AnimatedVisibility(
                        visible = chrome.showTopBar,
                        enter = slideInVertically { -it },
                        exit = slideOutVertically { -it },
                    ) {
                        TopAppBar(
                            title = {
                                if (chrome.navigationIcon == TopNavigationIcon.Menu) {
                                    IronPathWordmark(
                                        Modifier.clickable(
                                            interactionSource =
                                                remember { MutableInteractionSource() },
                                            indication = null,
                                        ) {
                                            val now = timeProvider.epochMillis()
                                            if (now - devLastTapAt > 2000L) devTapCount = 0
                                            devTapCount++
                                            devLastTapAt = now
                                            if (devTapCount >= 5) {
                                                devTapCount = 0
                                                navController.navigate(Route.DEV_TOOLS)
                                            }
                                        },
                                    )
                                } else {
                                    Text(
                                        text = topBarTitle(currentRoute),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            },
                            navigationIcon = {
                                when (chrome.navigationIcon) {
                                    TopNavigationIcon.Menu -> {
                                        IconButton(
                                            modifier =
                                                Modifier.focusRequester(menuFocusRequester)
                                                    .focusable(),
                                            onClick = {
                                                drawerBackInterceptEnabled = true
                                                coroutineScope.launch { drawerState.open() }
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Menu,
                                                contentDescription = "Menu",
                                                tint = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                    }
                                    TopNavigationIcon.Back -> {
                                        IconButton(
                                            onClick = {
                                                if (isAccountBackupRoute(currentRoute))
                                                    onAccountBack()
                                                else navController.popBackStack()
                                            }
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                                contentDescription = "Back",
                                                tint = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                    }
                                    TopNavigationIcon.None -> Unit
                                }
                            },
                            colors =
                                TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                ),
                        )
                    }
                },
                bottomBar = {
                    AnimatedVisibility(
                        visible = chrome.showBottomBar,
                        enter = slideInVertically { it },
                        exit = slideOutVertically { it },
                    ) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            BottomNavItem.entries.forEach { item ->
                                val selected = currentRoute == item.route
                                NavigationBarItem(
                                    modifier = Modifier.testTag(TestTags.bottomNav(item.route)),
                                    selected = selected,
                                    onClick = {
                                        if (currentRoute != item.route) {
                                            navController.navigate(item.route) {
                                                popUpTo(Route.HOME) { saveState = true }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = item.icon,
                                            contentDescription = item.label,
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = item.label.uppercase(),
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    },
                                    colors =
                                        NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            unselectedIconColor =
                                                MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor =
                                                MaterialTheme.colorScheme.onSurfaceVariant,
                                            indicatorColor =
                                                MaterialTheme.colorScheme.surfaceContainerHigh,
                                        ),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                if (
                    accountState == AccountState.DeletingAccount ||
                        accountState is AccountState.AccountDeletionPending
                ) {
                    SideEffect(onContentReady)
                    Column(
                        modifier = Modifier.fillMaxSize().padding(innerPadding).padding(24.dp),
                        verticalArrangement =
                            Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    ) {
                        Text(
                            if (accountState == AccountState.DeletingAccount)
                                "Deleting account and all data"
                            else "Account deletion needs retry",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            if (accountState == AccountState.DeletingAccount)
                                "IronPath is removing the demo backups and local training data. Keep the app open while this finishes."
                            else {
                                val progress =
                                    (accountState as AccountState.AccountDeletionPending).progress
                                "Deletion stopped at ${progress.stage.name.lowercase().replace('_', ' ')}. Retry to finish the same operation."
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            modifier =
                                Modifier.semantics {
                                    stateDescription =
                                        if (accountState == AccountState.DeletingAccount)
                                            "Account deletion in progress"
                                        else "Account deletion needs retry"
                                    liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite
                                },
                        )
                        if (accountState is AccountState.AccountDeletionPending) {
                            Button(
                                onClick = manualBackupActions.retryAccountDeletion,
                                enabled = !manualBackupState.accountDeletion.busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("RETRY DELETION")
                            }
                        }
                    }
                } else {
                    // Restoration can reopen a non-Home route even after onboarding.
                    if (currentRoute != null && currentRoute != Route.HOME) {
                        SideEffect(onContentReady)
                    }
                    IronPathNavHost(
                        onHomeContentReady = onContentReady,
                        navController = navController,
                        innerPadding = innerPadding,
                        startDestination = startupRoute(onboardingCompleted),
                        onCompleteOnboarding = onCompleteOnboarding,
                        accountState = accountState,
                        accountSignInAvailable = accountSignInAvailable,
                        onAccountSignIn = onAccountSignIn,
                        onAccountRetry = onAccountRetry,
                        manualBackupState = manualBackupState,
                        manualBackupActions = manualBackupActions,
                        onAccountBack = onAccountBack,
                        drawerOpen = drawerBackInterceptEnabled,
                        onCloseDrawer = {
                            drawerBackInterceptEnabled = false
                            coroutineScope.launch { drawerState.close() }
                        },
                    )
                }
            }
        }
    }
}

private fun topBarTitle(route: String?): String =
    accountExperiencePreviewTopBarTitle(route)
        ?: when (route) {
            Route.MANUAL -> "MANUAL"
            Route.AI_PRIVACY -> "AI & PRIVACY"
            Route.ABOUT -> "ABOUT IRONPATH"
            Route.WORKOUT_PREVIEW -> "WORKOUT PREVIEW"
            Route.WORKOUT_LOG_DETAIL -> "WORKOUT LOG"
            else -> "IRONPATH"
        }
