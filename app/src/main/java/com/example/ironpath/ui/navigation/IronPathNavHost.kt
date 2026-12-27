package com.example.ironpath.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.ironpath.domain.account.AccountState
import com.example.ironpath.ui.screens.about.AboutScreen
import com.example.ironpath.ui.screens.accountbackup.ACCOUNT_EXPERIENCE_PREVIEW_ENABLED
import com.example.ironpath.ui.screens.accountbackup.ManualBackupActions
import com.example.ironpath.ui.screens.accountbackup.ManualBackupUiState
import com.example.ironpath.ui.screens.accountbackup.accountExperiencePreviewDestination
import com.example.ironpath.ui.screens.accountbackup.openAccountExperiencePreview
import com.example.ironpath.ui.screens.active.ActiveScreen
import com.example.ironpath.ui.screens.aiprivacy.AiPrivacyScreen
import com.example.ironpath.ui.screens.devtools.DevToolsScreen
import com.example.ironpath.ui.screens.entry.EntryScreen
import com.example.ironpath.ui.screens.history.HistoryScreen
import com.example.ironpath.ui.screens.history.WorkoutLogDetailScreen
import com.example.ironpath.ui.screens.home.HomeScreen
import com.example.ironpath.ui.screens.manual.ManualScreen
import com.example.ironpath.ui.screens.plan.PlanScreen
import com.example.ironpath.ui.screens.workoutpreview.WorkoutPreviewScreen
import kotlinx.coroutines.launch

@Composable
fun IronPathNavHost(
    navController: NavHostController,
    innerPadding: PaddingValues,
    modifier: Modifier = Modifier,
    startDestination: String = Route.ENTRY,
    onCompleteOnboarding: suspend () -> Boolean = { true },
    accountExperiencePreviewEnabled: Boolean = ACCOUNT_EXPERIENCE_PREVIEW_ENABLED,
    accountSignInAvailable: Boolean = true,
    drawerOpen: Boolean = false,
    onCloseDrawer: () -> Unit = {},
    accountState: AccountState = AccountState.LocalOnly,
    manualBackupState: ManualBackupUiState = ManualBackupUiState(),
    manualBackupActions: ManualBackupActions = ManualBackupActions(),
    onAccountSignIn: () -> Unit = {},
    onAccountRetry: () -> Unit = {},
    onAccountBack: () -> Unit = { navController.popBackStack() },
    onHomeContentReady: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()
    var onboardingCompletionInProgress by remember { mutableStateOf(false) }

    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = modifier,
    ) {
        composable(Route.ENTRY) {
            EntryScreen(
                onGetStarted = {
                    if (!onboardingCompletionInProgress) {
                        onboardingCompletionInProgress = true
                        coroutineScope.launch {
                            if (onCompleteOnboarding()) {
                                navController.navigate(Route.HOME) {
                                    popUpTo(Route.ENTRY) { inclusive = true }
                                }
                            } else {
                                onboardingCompletionInProgress = false
                            }
                        }
                    }
                },
                continuing = onboardingCompletionInProgress,
                accountExperiencePreviewEnabled = accountExperiencePreviewEnabled,
                accountSignInAvailable = accountSignInAvailable,
                accountBusy =
                    accountState == AccountState.Loading ||
                        accountState == AccountState.SigningIn ||
                        accountState == AccountState.SavingSignIn ||
                        accountState == AccountState.CancellingDataChoice,
                onSignIn = {
                    navController.openAccountExperiencePreview()
                    onAccountSignIn()
                },
            )
        }
        composable(Route.HOME) {
            DrawerAwareDestination(drawerOpen, onCloseDrawer) {
                HomeScreen(
                    onContentReady = onHomeContentReady,
                    onNavigateToPlan = {
                        navController.navigate(Route.PLAN) {
                            popUpTo(Route.HOME) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onPlanNextWeek = {
                        navController.navigate(Route.PLAN) {
                            popUpTo(Route.HOME) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                        // A saved Plan stack may include a workout preview above its tab root.
                        navController.popBackStack(Route.PLAN, inclusive = false)
                        navController
                            .getBackStackEntry(Route.PLAN)
                            .savedStateHandle["request_next_week"] = true
                    },
                    onNavigateToActive = {
                        navController.navigate(Route.ACTIVE) {
                            popUpTo(Route.HOME) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onOpenWorkoutPreview = { workoutId ->
                        navController.navigate(Route.workoutPreview(workoutId))
                    },
                    modifier = Modifier.padding(innerPadding),
                )
            }
        }
        composable(Route.PLAN) { entry ->
            val nextWeekRequested by
                entry.savedStateHandle
                    .getStateFlow("request_next_week", false)
                    .collectAsStateWithLifecycle()
            DrawerAwareDestination(drawerOpen, onCloseDrawer) {
                PlanScreen(
                    nextWeekRequested = nextWeekRequested,
                    onNextWeekRequestConsumed = {
                        entry.savedStateHandle["request_next_week"] = false
                    },
                    onPlanAccepted = {
                        navController.navigate(Route.HOME) {
                            popUpTo(Route.HOME) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onStartWorkout = {
                        navController.navigate(Route.ACTIVE) {
                            popUpTo(Route.HOME) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onOpenWorkoutPreview = { workoutId ->
                        navController.navigate(Route.workoutPreview(workoutId))
                    },
                    modifier = Modifier.padding(innerPadding),
                )
            }
        }
        composable(Route.ACTIVE) {
            DrawerAwareDestination(drawerOpen, onCloseDrawer) {
                ActiveScreen(
                    onNavigateToPlan = {
                        navController.navigate(Route.PLAN) {
                            popUpTo(Route.HOME) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onWorkoutComplete = {
                        navController.navigate(Route.HOME) {
                            popUpTo(Route.HOME) {
                                inclusive = true
                                saveState = false
                            }
                            launchSingleTop = true
                            restoreState = false
                        }
                    },
                    modifier = Modifier.padding(innerPadding),
                )
            }
        }
        composable(Route.HISTORY) {
            DrawerAwareDestination(drawerOpen, onCloseDrawer) {
                HistoryScreen(
                    onOpenLog = { logId -> navController.navigate(Route.workoutLogDetail(logId)) },
                    onOpenRecordSource = { logId ->
                        navController.navigate(Route.workoutLogDetail(logId, recordSource = true))
                    },
                    modifier = Modifier.padding(innerPadding),
                )
            }
        }
        composable(Route.MANUAL) { ManualScreen(modifier = Modifier.padding(innerPadding)) }
        accountExperiencePreviewDestination(
            innerPadding,
            navController,
            accountState,
            onAccountSignIn,
            onAccountRetry,
            onAccountBack,
            manualBackupState,
            manualBackupActions,
            accountSignInAvailable,
        )
        composable(Route.AI_PRIVACY) { AiPrivacyScreen(modifier = Modifier.padding(innerPadding)) }
        composable(Route.ABOUT) { AboutScreen(modifier = Modifier.padding(innerPadding)) }
        composable(
            route = Route.WORKOUT_PREVIEW,
            arguments = listOf(navArgument(Route.WORKOUT_ID_ARG) { type = NavType.StringType }),
        ) {
            WorkoutPreviewScreen(
                onBack = { navController.popBackStack() },
                onStarted = {
                    navController.navigate(Route.ACTIVE) {
                        popUpTo(Route.HOME) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                modifier = Modifier.padding(innerPadding),
            )
        }
        composable(
            route = Route.WORKOUT_LOG_DETAIL,
            arguments =
                listOf(
                    navArgument(Route.WORKOUT_LOG_ID_ARG) { type = NavType.StringType },
                    navArgument(Route.RECORD_SOURCE_ARG) {
                        type = NavType.BoolType
                        defaultValue = false
                    },
                ),
        ) {
            WorkoutLogDetailScreen(
                onBack = { navController.popBackStack() },
                modifier = Modifier.padding(innerPadding),
            )
        }
        composable(Route.DEV_TOOLS) {
            DevToolsScreen(
                onBack = { navController.popBackStack() },
                onClearComplete = {
                    navController.navigate(Route.ENTRY) { popUpTo(0) { inclusive = true } }
                },
            )
        }
    }
}

@Composable
private fun DrawerAwareDestination(
    drawerOpen: Boolean,
    onCloseDrawer: () -> Unit,
    content: @Composable () -> Unit,
) {
    content()
    BackHandler(enabled = drawerOpen, onBack = onCloseDrawer)
}
