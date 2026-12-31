package io.github.kerynex.android.modules.profile

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.managers.UserManager
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class EditProfileUiState(
  val nickname: String = "",
  val signature: String = "",
  val username: String = "",
  val avatarURL: String = "",
  val loaded: Boolean = false,
  val isSaving: Boolean = false,
  val loadFailed: Boolean = false
)

class EditProfilePresenter @Inject constructor(
  private val userManager: UserManager,
  private val media: io.github.kerynex.android.core.managers.MediaManager,
  private val storage: io.github.kerynex.android.core.SecureStorage
) : Presenter() {

  private val _uiState = MutableStateFlow(EditProfileUiState())
  val uiState: StateFlow<EditProfileUiState> = _uiState.asStateFlow()

  private val saves = Channel<Boolean>(Channel.BUFFERED)
  internal val saveResults = saves.receiveAsFlow()

  init {
    loadProfile()
  }

  internal fun retry() {
    if (_uiState.value.loadFailed) {
      loadProfile()
    }
  }

  private fun loadProfile() {
    _uiState.value = EditProfileUiState()
    scope.launch {
      val profile = try {
        withContext(Dispatchers.IO) { checkNotNull(userManager.getMyProfile()) }
      } catch (x: Throwable) {
        ensureActive()
        _uiState.value = EditProfileUiState(loadFailed = true)
        return@launch
      }
      _uiState.value = EditProfileUiState(
        nickname = profile.nickname,
        signature = profile.signature,
        loaded = true,
        avatarURL = profile.avatarURL,
        username = profile.username
      )
    }
  }

  fun setNickname(value: String) { _uiState.value = _uiState.value.copy(nickname = value) }
  fun setSignature(value: String) { _uiState.value = _uiState.value.copy(signature = value) }

  suspend fun uploadAvatar(jpeg: ByteArray) = withContext(Dispatchers.IO) {
    val session = storage.notificationSession()
    check(session.isNotBlank())
    val uploaded = media.uploadFile(jpeg, "avatar.jpg", "image/jpeg", io.github.kerynex.android.core.MediaPurpose.MEDIA_PURPOSE_AVATAR)
    check(session == storage.notificationSession() && uploaded.publicURL.isNotBlank())
    userManager.updateProfile(avatarURL = uploaded.publicURL)
    if (session == storage.notificationSession()) {
      _uiState.update { it.copy(avatarURL = uploaded.publicURL) }
    }
  }

  fun save() {
    if (_uiState.value.isSaving || !_uiState.value.loaded) {
      return
    }
    val state = _uiState.value
    _uiState.value = state.copy(isSaving = true)
    scope.launch {
      val success = try {
        withContext(Dispatchers.IO) {
          userManager.updateProfile(nickname = state.nickname, signature = state.signature)
        }
        true
      } catch (x: Throwable) {
        ensureActive()
        false
      }
      _uiState.update { it.copy(isSaving = false) }
      saves.send(success)
    }
  }
}
