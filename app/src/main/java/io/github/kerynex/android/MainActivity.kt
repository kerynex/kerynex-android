package io.github.kerynex.android

import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.ui.LocalServiceFeatures
import io.github.kerynex.android.core.ServiceFeatures
import androidx.compose.runtime.CompositionLocalProvider
import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.repeatOnLifecycle
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.SyncManager
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.managers.AgentManager
import io.github.kerynex.android.core.managers.UserManager
import io.github.kerynex.android.ui.navigation.KerynexNavGraph
import io.github.kerynex.android.ui.navigation.Routes
import io.github.kerynex.android.ui.screens.miniapp.MiniAppActivity
import io.github.kerynex.android.ui.theme.KerynexTheme
import io.github.kerynex.android.util.NotificationHelper
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject lateinit var syncManager: SyncManager
    @Inject lateinit var agentManager: AgentManager
    @Inject lateinit var userManager: UserManager
    @Inject lateinit var apiClientFactory: io.github.kerynex.android.client.ApiClientFactory
    @Inject lateinit var secureStorage: SecureStorage
    @Inject lateinit var notificationHelper: NotificationHelper
    @Inject lateinit var appEventBus: AppEventBus

    private val pendingNotificationRoute = MutableStateFlow<NotificationDestination?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        handleNotificationIntent(intent)
        handleDeepLink(intent)
        observeCardActionAnswers()
        setContent {
            KerynexTheme {
                val navController = rememberNavController()
                val notificationRoute by pendingNotificationRoute.collectAsState()

                LaunchedEffect(Unit) {
                    syncManager.onForceLogout = {
                        runOnUiThread {
                            if (secureStorage.hasTokens()) return@runOnUiThread
                            navController.navigate(Routes.LOGIN) {
                                popUpTo(0) { inclusive = true }
                            }
                        }
                    }
                }

                LaunchedEffect(notificationRoute) {
                    val destination = notificationRoute ?: return@LaunchedEffect
                    pendingNotificationRoute.value = null
                    val route = destination.routeFor(secureStorage) ?: return@LaunchedEffect
                    if (navController.currentDestination?.route != Routes.MAIN) {
                        val returnedToMain = navController.popBackStack(Routes.MAIN, inclusive = false)
                        if (!returnedToMain) {
                            navController.navigate(Routes.MAIN) {
                                launchSingleTop = true
                            }
                        }
                    }
                    navController.navigate(route) {
                        launchSingleTop = true
                    }
                }

                val features by apiClientFactory.features.collectAsState()
                CompositionLocalProvider(LocalServiceFeatures provides (features ?: ServiceFeatures.Pending)) {
                    KerynexNavGraph(
                        navController = navController,
                        onAuthenticated = ::requestNotificationPermissionIfNeeded
                    )
                }
            }
        }
    }

    private fun observeCardActionAnswers() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                appEventBus.cardActionAnswered().collect { answer ->
                    if (answer.showAlert) {
                        AlertDialog.Builder(this@MainActivity)
                            .setMessage(answer.text)
                            .setPositiveButton(android.R.string.ok, null)
                            .show()
                    } else {
                        Toast.makeText(this@MainActivity, answer.text, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            secureStorage.hasTokens() &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleNotificationIntent(intent: Intent) {
        pendingNotificationRoute.value = NotificationDestination.from(intent)
    }

    private fun handleDeepLink(intent: Intent) {
        val uri = intent.data ?: return
        if (uri.scheme == "kerynex" && uri.host == "miniapp") {
            val agentUsername = uri.pathSegments.firstOrNull() ?: return
            val startParam = uri.getQueryParameter("startparam") ?: ""
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val agent = userManager.resolveUsername(agentUsername)
                    if (agent != null) {
                        val agentInfo = agentManager.getAgentInfo(agent.userId)
                        val launchIntent = Intent(this@MainActivity, MiniAppActivity::class.java).apply {
                            putExtra(MiniAppActivity.EXTRA_AGENT_USER_ID, agent.userId)
                            putExtra(MiniAppActivity.EXTRA_CONVERSATION_ID, 0L)
                            putExtra(MiniAppActivity.EXTRA_START_PARAM, startParam)
                            putExtra(MiniAppActivity.EXTRA_AGENT_NAME, agent.nickname)
                            putExtra(MiniAppActivity.EXTRA_PERMISSIONS, agentInfo?.miniAppPermissions ?: 0)
                        }
                        startActivity(launchIntent)
                    } else {
                        runOnUiThread {
                            Toast.makeText(this@MainActivity, R.string.miniapp_agent_not_found, Toast.LENGTH_SHORT).show()
                        }
                    }
                } catch (_: Exception) {
                    runOnUiThread {
                        Toast.makeText(this@MainActivity, R.string.miniapp_open_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        syncManager.onForceLogout = null
    }

    override fun onResume() {
        super.onResume()
        notificationHelper.isForeground = true
    }

    override fun onPause() {
        notificationHelper.isForeground = false
        super.onPause()
    }

}

// Keep the original account binding until navigation is actually dispatched.
internal class NotificationDestination private constructor(
    private val session: NotificationSession,
    private val route: String
) {
    fun routeFor(storage: SecureStorage): String? = route.takeIf { session.matches(storage) }

    companion object {
        fun from(intent: Intent): NotificationDestination? {
            val owner = intent.getStringExtra("recipient_id")?.toIntOrNull() ?: return null
            val session = intent.getStringExtra("session")?.takeIf { it.isNotBlank() } ?: return null
            val conversation = intent.getStringExtra("conversationId")
            val route = when {
                conversation != null -> {
                    val id = conversation.toLongOrNull()?.takeIf { it > 0 } ?: return null
                    val message = intent.getStringExtra("messageId")?.toLongOrNull()?.takeIf { it > 0 } ?: return null
                    Routes.chatRoute(id.toString(), message)
                }
                intent.getStringExtra("navigateTo") == "friend_requests" -> Routes.FRIEND_REQUESTS
                else -> return null
            }
            intent.removeExtra("conversationId")
            intent.removeExtra("messageId")
            intent.removeExtra("navigateTo")
            return NotificationDestination(NotificationSession(owner, session), route)
        }
    }
}
