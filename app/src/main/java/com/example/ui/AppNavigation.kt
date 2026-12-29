package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoGraph
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material.icons.outlined.AutoGraph
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.core.authStateFlow
import com.example.core.signOutUser
import com.example.data.HealthCoachAiService
import com.example.data.HealthRepository
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CoachScreen
import com.example.ui.screens.DevicesScreen
import com.example.ui.screens.JournalScreen
import com.example.ui.screens.TrendsScreen
import com.example.ui.screens.TodayScreen
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

sealed class AppRoute(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    data object Today : AppRoute("today", R.string.nav_today, Icons.Filled.Home, Icons.Outlined.Home, "nav_today")
    data object Journal : AppRoute("journal", R.string.nav_journal, Icons.Filled.Book, Icons.Outlined.Book, "nav_journal")
    data object Trends : AppRoute("trends", R.string.nav_trends, Icons.Filled.AutoGraph, Icons.Outlined.AutoGraph, "nav_trends")
    data object Coach : AppRoute("coach", R.string.nav_coach, Icons.Filled.Psychology, Icons.Outlined.Psychology, "nav_coach")
    data object Devices : AppRoute("devices", R.string.nav_devices, Icons.Filled.Watch, Icons.Outlined.Watch, "nav_devices")

    companion object {
        val entries: List<AppRoute> by lazy(LazyThreadSafetyMode.PUBLICATION) {
            listOf(Today, Journal, Trends, Coach, Devices)
        }
    }
}

@Composable
fun AppNavigation(auth: FirebaseAuth = Firebase.auth) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            AuthenticatedShell(
                currentUserId = user.uid,
                userEmail = user.email
            )
        }
    }
}

@Composable
private fun AuthenticatedShell(
    currentUserId: String,
    userEmail: String?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val databaseId = remember(context) { context.getString(R.string.firestore_database_id) }

    val viewModel: HealthViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                HealthViewModel(
                    repository = HealthRepository(db),
                    aiService = HealthCoachAiService(),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val devicesViewModel: DevicesViewModel = viewModel(
        key = "devices_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                DevicesViewModel(app)
            }
        }
    )

    val recordsState by viewModel.healthRecords.collectAsStateWithLifecycle()
    val batchesState by viewModel.importBatches.collectAsStateWithLifecycle()
    val ddState by viewModel.dueDiligence.collectAsStateWithLifecycle()
    val prepsState by viewModel.visitPreps.collectAsStateWithLifecycle()
    val messagesState by viewModel.coachMessages.collectAsStateWithLifecycle()
    val streamingState by viewModel.coachStreaming.collectAsStateWithLifecycle()
    val prepGenState by viewModel.prepGenState.collectAsStateWithLifecycle()
    val csvPreview by viewModel.pendingCsvPreview.collectAsStateWithLifecycle()
    val isImportingCsv by viewModel.isImportingCsv.collectAsStateWithLifecycle()
    val snackbarMsg by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(snackbarMsg) {
        snackbarMsg?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearSnackbar()
        }
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AppRoute.Today.route

    val navigateTo: (AppRoute) -> Unit = { dest ->
        if (currentRoute != dest.route) {
            navController.navigate(dest.route) {
                popUpTo(AppRoute.Today.route) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        AppRoute.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val label = stringResource(dest.labelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(dest) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        AppRoute.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val label = stringResource(dest.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = AppRoute.Today.route
                    ) {
                        composable(AppRoute.Today.route) {
                            TodayScreen(
                                userEmail = userEmail,
                                recordsState = recordsState,
                                dueDiligenceState = ddState,
                                onQuickAddRecord = { cat, src, srcName, title, numVal, unit, notes ->
                                    viewModel.addRecord(
                                        category = cat,
                                        sourceType = src,
                                        sourceName = srcName,
                                        title = title,
                                        numericValue = numVal,
                                        textValue = null,
                                        unit = unit,
                                        recordedAtEpochMs = System.currentTimeMillis(),
                                        notes = notes,
                                        qualityNote = "Subjective self-report",
                                        unvalidated = false
                                    )
                                },
                                onOpenJournal = { navigateTo(AppRoute.Journal) },
                                onOpenDevices = { navigateTo(AppRoute.Devices) },
                                onOpenCoach = { navigateTo(AppRoute.Coach) }
                            )
                        }

                        composable(AppRoute.Journal.route) {
                            JournalScreen(
                                recordsState = recordsState,
                                batchesState = batchesState,
                                pendingCsvPreview = csvPreview,
                                isImportingCsv = isImportingCsv,
                                onAddRecord = { cat, src, srcName, title, numVal, txtVal, unit, notes, quality, unval ->
                                    viewModel.addRecord(
                                        category = cat,
                                        sourceType = src,
                                        sourceName = srcName,
                                        title = title,
                                        numericValue = numVal,
                                        textValue = txtVal,
                                        unit = unit,
                                        recordedAtEpochMs = System.currentTimeMillis(),
                                        notes = notes,
                                        qualityNote = quality,
                                        unvalidated = unval
                                    )
                                },
                                onDeleteRecord = viewModel::deleteRecord,
                                onCsvSelected = viewModel::parseDexcomCsv,
                                onConfirmCsvImport = viewModel::confirmCsvImport,
                                onDismissCsvPreview = viewModel::dismissCsvPreview
                            )
                        }

                        composable(AppRoute.Trends.route) {
                            TrendsScreen(recordsState = recordsState)
                        }

                        composable(AppRoute.Coach.route) {
                            CoachScreen(
                                recordsState = recordsState,
                                messagesState = messagesState,
                                streamingState = streamingState,
                                visitPrepsState = prepsState,
                                prepGenState = prepGenState,
                                onSendMessage = viewModel::sendCoachMessage,
                                onClearCoachError = viewModel::clearCoachError,
                                onGenerateVisitPrep = viewModel::generateVisitPrepBrief,
                                onDeleteVisitPrep = viewModel::deleteVisitPrep,
                                onClearPrepError = viewModel::clearPrepError
                            )
                        }

                        composable(AppRoute.Devices.route) {
                            DevicesScreen(
                                devicesVm = devicesViewModel,
                                dueDiligenceState = ddState,
                                userEmail = userEmail,
                                databaseId = databaseId,
                                onUpdateItem = viewModel::updateDueDiligence,
                                onSignOut = {
                                    signOutUser(
                                        credentialManager = credentialManager,
                                        scope = scope
                                    )
                                },
                                onShowMessage = { msg ->
                                    scope.launch {
                                        snackbarHostState.showSnackbar(msg)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
