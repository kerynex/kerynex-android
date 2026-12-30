package io.github.kerynex.android.modules.profile

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.managers.UserManager
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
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
  val saved: Boolean = false,
  val error: String? = null
)

class EditProfilePresenter @Inject constructor(
  private val userManager: UserManager,
  private val media: io.github.kerynex.android.core.managers.MediaManager,
  private val storage: io.github.kerynex.android.core.SecureStorage
) : Presenter() {

  private val _uiState = MutableStateFlow(EditProfileUiState())
  val uiState: StateFlow<EditProfileUiState> = _uiState.asStateFlow()

  init {
    loadProfile()
  }

  private fun loadProfile() {
    scope.launch(Dispatchers.IO) {
      val profile = try {
        checkNotNull(userManager.getMyProfile())
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(error = x.javaClass.simpleName)
        return@launch
      }
      _uiState.value = _uiState.value.copy(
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

  suspend fun uploadAvatar(jpeg: ByteArray) = kotlinx.coroutines.withContext(Dispatchers.IO) {
    val session = storage.notificationSession()
    check(session.isNotBlank())
    val uploaded = media.uploadFile(jpeg, "avatar.jpg", "image/jpeg", io.github.kerynex.android.core.MediaPurpose.MEDIA_PURPOSE_AVATAR)
    check(session == storage.notificationSession() && uploaded.publicURL.isNotBlank())
    userManager.updateProfile(avatarURL = uploaded.publicURL)
    if (session == storage.notificationSession()) {
      _uiState.value = _uiState.value.copy(avatarURL = uploaded.publicURL)
    }
  }

  fun save() {
    if (_uiState.value.isSaving || !_uiState.value.loaded) {
      return
    }
    _uiState.value = _uiState.value.copy(isSaving = true, error = null)
    scope.launch(Dispatchers.IO) {
      try {
        userManager.updateProfile(
          nickname = _uiState.value.nickname,
          signature = _uiState.value.signature
        )
        _uiState.value = _uiState.value.copy(isSaving = false, saved = true)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(isSaving = false, error = x.message)
      }
    }
  }
}
