package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.example.core.HealthConnectSyncer
import com.example.data.HealthCoachAiService
import com.example.data.HealthRepository
import com.example.data.local.AppDatabase
import com.example.data.local.LocalBufferRepository
import com.example.ui.AppRoute
import com.example.ui.DevicesViewModel
import com.example.ui.HealthViewModel
import com.example.ui.screens.TodayScreen
import com.example.ui.theme.HealthCoachTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PostLoginSmokeRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `health connect syncer and devices vm survive creation`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        if (FirebaseApp.getApps(app).isEmpty()) {
            FirebaseApp.initializeApp(app)
        }
        val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
        assertNotNull(db)

        val localBuffer = LocalBufferRepository(AppDatabase.getInstance(app).localBufferDao())
        val hcSyncer = HealthConnectSyncer(app, localBuffer)
        val status = hcSyncer.getStatus()
        assertNotNull(status)

        val devicesVm = DevicesViewModel(app)
        assertNotNull(devicesVm)
    }

    @Test
    fun `authenticated shell viewmodels navhost and today screen compose`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        if (FirebaseApp.getApps(app).isEmpty()) {
            FirebaseApp.initializeApp(app)
        }
        composeRule.setContent {
            HealthCoachTheme {
                val healthVm: HealthViewModel = viewModel(
                    key = "test_uid",
                    factory = viewModelFactory {
                        initializer {
                            val a = checkNotNull(this[APPLICATION_KEY])
                            val db = FirebaseFirestore.getInstance(a.getString(R.string.firestore_database_id))
                            HealthViewModel(HealthRepository(db), HealthCoachAiService(), "test_uid")
                        }
                    }
                )
                val devicesVm: DevicesViewModel = viewModel(
                    key = "devices_test_uid",
                    factory = viewModelFactory {
                        initializer {
                            val a = checkNotNull(this[APPLICATION_KEY])
                            DevicesViewModel(a)
                        }
                    }
                )
                val records by healthVm.healthRecords.collectAsStateWithLifecycle()
                val dd by healthVm.dueDiligence.collectAsStateWithLifecycle()
                val hcStatus by devicesVm.hcStatus.collectAsStateWithLifecycle()
                assertNotNull(hcStatus)

                val initialRoute = AppRoute.Today.route
                assertNotNull(initialRoute)
                org.junit.Assert.assertEquals(5, AppRoute.entries.size)
                org.junit.Assert.assertTrue(AppRoute.entries.all { it.route.isNotBlank() })

                val navController = rememberNavController()
                val backStack by navController.currentBackStackEntryAsState()
                val currentRoute = backStack?.destination?.route ?: initialRoute

                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            AppRoute.entries.forEach { dest ->
                                NavigationBarItem(
                                    selected = currentRoute == dest.route,
                                    onClick = {},
                                    icon = { Icon(dest.selectedIcon, contentDescription = dest.route) },
                                    label = { Text(dest.route) }
                                )
                            }
                        }
                    }
                ) { inner ->
                    Box(Modifier.fillMaxSize().padding(inner)) {
                        NavHost(navController = navController, startDestination = AppRoute.Today.route) {
                            composable(AppRoute.Today.route) {
                                TodayScreen(
                                    userEmail = "shaun@munro.cc",
                                    recordsState = records,
                                    dueDiligenceState = dd,
                                    onQuickAddRecord = { _, _, _, _, _, _, _ -> },
                                    onOpenJournal = {},
                                    onOpenDevices = {},
                                    onOpenCoach = {}
                                )
                            }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("quick_checkin_button").assertExists()
    }
}
