package io.github.kerynex.android.modules.profile

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.FrameLayout
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import java.io.File
import kotlinx.coroutines.*

internal class EditProfileActivity : BaseActivity(Routes.EDIT_PROFILE) {
  private val presenter by lazy { own(providers.editProfile.get()) }
  private lateinit var stage: FrameLayout
  private lateinit var content: View
  private var panel: AvatarPanel? = null
  private var pendingPhoto: File? = null
  private lateinit var badge: AvatarEditDrawable
  private lateinit var edit: ImageButton
  private val drawing = MotionClock.Track(270L, { tick ->
    badge.progress = MotionClock.ease.getInterpolation(tick)
  })
  private var active = false
  private var closingFrom = 0f

  override fun onCreateView(): View = with(host) {
    val name = field(R.string.edit_profile_nickname, floating = true)
    val signature = field(R.string.edit_profile_signature, floating = true)
    val username = label(size = 16)
    // Reserve the final camera position above the sheet even in landscape. Ignore temporary IME height.
    val windowRoot = window.decorView
    val insets = ViewCompat.getRootWindowInsets(windowRoot)
      ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
    val height = if (0 < windowRoot.height) {
      windowRoot.height - (insets?.top ?: 0) - (insets?.bottom ?: 0)
    } else {
      resources.configuration.screenHeightDp.dpi
    }
    val compact = 510.dpi >= height
    val edge = if (680.dpi >= height) Gravity.TOP else Gravity.BOTTOM
    val avatarSize = if (compact) AvatarPanel.SIZE else 108
    val face = FrameLayout(host)
    sharedElement = face
    badge = AvatarEditDrawable(colors.primary, colors.onPrimary)
    edit = ImageButton(host)
      .apply {
        this.contentDescription = getString(R.string.avatar_edit)
        setTag(R.id.localized_description, R.string.avatar_edit)
        setImageDrawable(badge)
        press(radius = AvatarPanel.SIZE / 2) { choosePicture() }
        this.foreground = background
        this.background = null
        pad(0, 0)
      }
    val photo = FrameLayout(host)
      .apply {
        if (compact) {
          this.minimumWidth = (AvatarPanel.SIZE * 2 + 8).dpi
        }
        val avatarGravity = if (compact) Gravity.START or Gravity.CENTER_VERTICAL else Gravity.CENTER
        val editGravity = Gravity.END or (if (compact) Gravity.CENTER_VERTICAL else edge)
        addView(face, FrameLayout.LayoutParams(avatarSize.dpi, avatarSize.dpi, avatarGravity))
        addView(edit, FrameLayout.LayoutParams(AvatarPanel.SIZE.dpi, AvatarPanel.SIZE.dpi, editGravity))
        setOnClickListener { choosePicture() }
        this.contentDescription = getString(R.string.avatar_edit)
      }
    val save = progressButton(R.string.save) {
      presenter.setNickname(name.text.toString())
      presenter.setSignature(signature.text.toString())
      presenter.save()
    }
    var initialized = false
    var url: String? = null
    var initials: String? = null
    watch(presenter.uiState) { state ->
      if (state.loaded && !initialized) {
        initialized = true
        name.setText(state.nickname)
        signature.setText(state.signature)
        username.text = state.username
      }
      if (state.loaded && (url != state.avatarURL || state.avatarURL.isBlank() && initials != state.nickname)) {
        initials = state.nickname
        url = state.avatarURL
        face.removeAllViews()
        face.addView(avatar(state.nickname, url, avatarSize), MATCH_PARENT, MATCH_PARENT)
      }
      name.isEnabled = initialized && !state.isSaving
      signature.isEnabled = name.isEnabled
      save.loading = state.isSaving
      save.isEnabled = initialized
      edit.isEnabled = name.isEnabled
      photo.isEnabled = name.isEnabled
      if (null != state.error) {
        notice(getString(if (state.loaded) R.string.profile_save_failed else R.string.profile_load_failed))
      }
      if (state.saved) {
        save.post { if (lifetime.isActive) { back() } }
      }
    }
    content = column()
      .apply {
        val title = caption(R.string.edit_profile_title)
        put(if (compact) top(title, ::back, photo) else top(title, ::back))
        grow(scrollForm(column()
          .apply {
            this.gravity = Gravity.CENTER_HORIZONTAL
            pad(18, 16)
            if (!compact) {
              put(photo, 128.dpi, 128.dpi)
            }
            put(name, gap = if (compact) 0 else 22)
            put(signature, gap = 12)
            put(label(caption(R.string.edit_profile_username), 14, colors.secondary), gap = 18)
            put(username, gap = 6)
            put(save, gap = 24)
          }))
      }
    stage = FrameLayout(host)
      .apply { addView(content, MATCH_PARENT, MATCH_PARENT) }
    stage
  }

  override fun interceptBack(): Boolean {
    val open = panel ?: return false
    if (!open.showing) {
      return false
    }
    open.dismiss()
    return true
  }

  override fun onStart() {
    super.onStart()
    active = true
    panel?.refresh()
    edit.post {
      if (active && edit.isAttachedToWindow && !deferUntilTransitionEnds(::drawBadge)) {
        drawBadge()
      }
    }
  }

  private fun drawBadge() {
    if (!active || 1f <= badge.progress || !edit.isAttachedToWindow) {
      return
    }
    drawing.play()
  }

  override fun onStop() {
    active = false
    panel?.stop()
    drawing.cancel()
    closingFrom = badge.progress
    super.onStop()
  }

  override fun onTransitionProgress(progress: Float, opening: Boolean) {
    if (!opening) {
      badge.progress = closingFrom * ((progress - .55f) / .45f).coerceIn(0f, 1f)
    }
  }

  private fun choosePicture() {
    if (!active || !edit.isEnabled) {
      return
    }
    host.currentFocus?.hideIme()
    drawing.finish()
    val album = panel ?: AvatarPanel(host, content, edit, badge, ::requestAccess, ::systemPicker, { crop(it) }, ::camera)
      .also {
        panel = it
        stage.addView(it.root, MATCH_PARENT, MATCH_PARENT)
      }
    album.show()
  }

  private fun requestAccess() {
    if (active && (panel?.ready ?: false)) {
      host.requestPhotos(this, AvatarAlbum.permissions()) {
        if (active) {
          panel?.refresh()
        }
      }
    }
  }

  private fun systemPicker() {
    if (!active || !(panel?.ready ?: false)) {
      return
    }
    val pick = ActivityResultContracts.PickVisualMedia()
      .createIntent(host, PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    host.launch(this, pick) { response ->
      response?.data?.let { crop(it) }
    }
  }

  private fun crop(uri: Uri, file: File? = null) {
    // Activity results can be dispatched while the host is still inside super.onStart().
    stage.post {
      if (active && (panel?.ready ?: false)) {
        panel?.dismiss(immediate = true)
        pendingPhoto = null
        presentActivity(AvatarCropActivity(uri, file, presenter))
      } else if (null != file) {
        discardPhoto(file)
      }
    }
  }

  private fun camera() {
    if (!active || null != pendingPhoto || !(panel?.ready ?: false)) {
      return
    }
    host.prompt(this, Manifest.permission.CAMERA) { granted ->
      if (!granted) {
        host.notice(host.getString(R.string.qr_unavailable))
        return@prompt
      }
      lifetime.launch {
        val directory = File(host.cacheDir, "camera")
        val file = File(directory, "avatar-${java.util.UUID.randomUUID()}.jpg")
        pendingPhoto = file
        try {
          val uri = withContext(Dispatchers.IO) {
            directory.mkdirs()
            check(file.createNewFile())
            FileProvider.getUriForFile(host, host.packageName + ".fileprovider", file)
          }
          if (!active || !(panel?.ready ?: false)) {
            discardPhoto(file)
            return@launch
          }
          val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            .putExtra(MediaStore.EXTRA_OUTPUT, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
          host.launch(this@EditProfileActivity, intent) {
            if (null != it) {
              crop(uri, file)
            } else {
              discardPhoto(file)
            }
          }
        } catch (x: Throwable) {
          discardPhoto(file)
          ensureActive()
          host.notice(host.getString(R.string.qr_unavailable))
        }
      }
    }
  }

  private fun discardPhoto(file: File) {
    if (pendingPhoto === file) {
      pendingPhoto = null
    }
    Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext) { file.delete() }
  }

  override fun onDestroy() {
    pendingPhoto?.let(::discardPhoto)
    panel?.destroy()
    super.onDestroy()
  }
}
