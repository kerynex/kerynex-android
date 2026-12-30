package io.github.kerynex.android.ui.screens.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.google.firebase.FirebaseApp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kerynex.android.R
import io.github.kerynex.android.core.AppPreferences
import io.github.kerynex.android.core.AppSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class NotificationSettingsViewModel @Inject constructor(
    private val appPreferences: AppPreferences
) : ViewModel() {
    val settings: StateFlow<AppSettings> = appPreferences.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings()
    )

    fun setAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch { appPreferences.setNotificationAlerts(enabled) }
    }

    fun setSoundEnabled(enabled: Boolean) {
        viewModelScope.launch { appPreferences.setNotificationSound(enabled) }
    }
    fun setPreview(enabled: Boolean) { viewModelScope.launch { appPreferences.setNotificationPreview(enabled) } }
    fun setFriends(enabled: Boolean) { viewModelScope.launch { appPreferences.setNotificationFriends(enabled) } }
    fun setReactions(enabled: Boolean) { viewModelScope.launch { appPreferences.setNotificationReactions(enabled) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationSettingsScreen(
    onBack: () -> Unit,
    viewModel: NotificationSettingsViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsState()
    val context = LocalContext.current
    val configured = remember(context) {
        FirebaseApp.getApps(context).any { it.name == FirebaseApp.DEFAULT_APP_NAME }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.notification_settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            PushAvailabilityNote(configured)
            HorizontalDivider()
            ListItem(headlineContent = { Text(stringResource(R.string.notification_preview_setting)) }, trailingContent = {
                Switch(settings.notificationPreview, viewModel::setPreview)
            })
            ListItem(headlineContent = { Text(stringResource(R.string.notification_friends_setting)) }, trailingContent = {
                Switch(settings.notificationFriends, viewModel::setFriends)
            })
            ListItem(headlineContent = { Text(stringResource(R.string.notification_reactions_setting)) }, trailingContent = {
                Switch(settings.notificationReactions, viewModel::setReactions)
            })
            ListItem(
                headlineContent = { Text(stringResource(R.string.notification_settings_alerts)) },
                supportingContent = { Text(stringResource(R.string.notification_settings_alerts_desc)) },
                trailingContent = {
                    Switch(
                        checked = settings.notificationAlerts,
                        onCheckedChange = viewModel::setAlertsEnabled
                    )
                }
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.notification_settings_sound)) },
                supportingContent = { Text(stringResource(R.string.notification_settings_sound_desc)) },
                trailingContent = {
                    Switch(
                        checked = settings.notificationSound,
                        onCheckedChange = viewModel::setSoundEnabled
                    )
                }
            )
        }
    }
}

@Composable
internal fun PushAvailabilityNote(configured: Boolean) {
    val message = if (configured) R.string.push_requires_service else R.string.push_not_configured
    ListItem(
        headlineContent = { Text(stringResource(R.string.push_offline_title)) },
        supportingContent = { Text(stringResource(message)) }
    )
}
