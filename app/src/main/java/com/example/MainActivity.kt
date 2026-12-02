package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.core.crypto.E2eeCryptoManager
import com.example.core.location.LocationTracker
import com.example.core.network.ConnectivityObserver
import com.example.core.notifications.BatteryOptimizedNotifier
import com.example.core.verification.FaceVerificationAnalyzer
import com.example.data.local.KindredDatabase
import com.example.data.preferences.BatteryNotificationTier
import com.example.data.preferences.UserSettingsStore
import com.example.data.repository.AuthRepository
import com.example.data.repository.KindredRepository
import com.example.ui.auth.AuthScreen
import com.example.ui.chat.ChatsScreen
import com.example.ui.chat.ChatsViewModel
import com.example.ui.discover.DiscoverScreen
import com.example.ui.discover.DiscoverViewModel
import com.example.ui.safety.SafetyAndSettingsScreen
import com.example.ui.safety.SafetyViewModel
import com.example.ui.theme.KindredTheme
import com.example.ui.verification.VerificationViewModel
import com.example.ui.verification.VerificationWizardScreen
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

const val ROUTE_DISCOVER = "discover"
const val ROUTE_CHATS = "chats"
const val ROUTE_VERIFY = "verify"
const val ROUTE_SAFETY = "safety"

private data class NavDestinationItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        BatteryOptimizedNotifier.ensureChannel(this)
        BatteryOptimizedNotifier.scheduleBatteryAwareSync(this, BatteryNotificationTier.BALANCED)
        setContent {
            KindredTheme {
                AppContent()
            }
        }
    }
}

@Composable
fun AppContent() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    LaunchedEffect(Unit) {
        AuthRepository.attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = { currentUser = Firebase.auth.currentUser },
            onUnauthenticated = { currentUser = Firebase.auth.currentUser },
            scope = scope
        )
    }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            KindredAuthenticatedShell(
                currentUserId = user.uid,
                defaultDisplayName = user.displayName ?: "Traveler",
                onSignedOut = { currentUser = null }
            )
        }
    }
}

@Composable
private fun KindredAuthenticatedShell(
    currentUserId: String,
    defaultDisplayName: String,
    onSignedOut: () -> Unit
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val discoverVm: DiscoverViewModel = viewModel(
        key = "discover_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                val dao = KindredDatabase.getInstance(app).kindredDao()
                val crypto = E2eeCryptoManager(app)
                DiscoverViewModel(
                    repository = KindredRepository(db, dao, crypto),
                    settingsStore = UserSettingsStore(app),
                    connectivityObserver = ConnectivityObserver(app),
                    locationTracker = LocationTracker(app),
                    currentUserId = currentUserId,
                    defaultDisplayName = defaultDisplayName
                )
            }
        }
    )

    val chatsVm: ChatsViewModel = viewModel(
        key = "chats_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                val dao = KindredDatabase.getInstance(app).kindredDao()
                val crypto = E2eeCryptoManager(app)
                ChatsViewModel(
                    repository = KindredRepository(db, dao, crypto),
                    crypto = crypto,
                    connectivityObserver = ConnectivityObserver(app),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val verifyVm: VerificationViewModel = viewModel(
        key = "verify_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                val dao = KindredDatabase.getInstance(app).kindredDao()
                val crypto = E2eeCryptoManager(app)
                VerificationViewModel(
                    repository = KindredRepository(db, dao, crypto),
                    analyzer = FaceVerificationAnalyzer(),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val safetyVm: SafetyViewModel = viewModel(
        key = "safety_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                val dao = KindredDatabase.getInstance(app).kindredDao()
                val crypto = E2eeCryptoManager(app)
                SafetyViewModel(
                    repository = KindredRepository(db, dao, crypto),
                    settingsStore = UserSettingsStore(app),
                    connectivityObserver = ConnectivityObserver(app),
                    locationTracker = LocationTracker(app),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val items = remember {
        listOf(
            NavDestinationItem(ROUTE_DISCOVER, "Discover", Icons.Filled.Explore, Icons.Outlined.Explore, "nav_discover"),
            NavDestinationItem(ROUTE_CHATS, "Chats", Icons.Filled.ChatBubble, Icons.Outlined.ChatBubbleOutline, "nav_chats"),
            NavDestinationItem(ROUTE_VERIFY, "Verify", Icons.Filled.VerifiedUser, Icons.Outlined.VerifiedUser, "nav_verify"),
            NavDestinationItem(ROUTE_SAFETY, "Safety", Icons.Filled.Security, Icons.Outlined.Security, "nav_safety")
        )
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_DISCOVER

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(ROUTE_DISCOVER) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        items.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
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
                    NavigationRail {
                        items.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_DISCOVER
                    ) {
                        composable(ROUTE_DISCOVER) {
                            DiscoverScreen(
                                viewModel = discoverVm,
                                snackbarHostState = snackbarHostState,
                                onNavigateToVerify = { navigateTo(ROUTE_VERIFY) },
                                onOpenChat = { convId ->
                                    chatsVm.selectConversationById(convId)
                                    navigateTo(ROUTE_CHATS)
                                }
                            )
                        }
                        composable(ROUTE_CHATS) {
                            ChatsScreen(
                                viewModel = chatsVm,
                                currentUserId = currentUserId,
                                snackbarHostState = snackbarHostState
                            )
                        }
                        composable(ROUTE_VERIFY) {
                            VerificationWizardScreen(viewModel = verifyVm)
                        }
                        composable(ROUTE_SAFETY) {
                            SafetyAndSettingsScreen(
                                viewModel = safetyVm,
                                snackbarHostState = snackbarHostState,
                                onSignedOut = onSignedOut
                            )
                        }
                    }
                }
            }
        }
    }
}
