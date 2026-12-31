package io.github.kerynex.android.modules.profile

import android.Manifest
import android.graphics.drawable.InsetDrawable
import android.net.Uri
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.FrameLayout
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import java.io.File
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.*

internal class EditProfileActivity : BaseActivity(Routes.EDIT_PROFILE) {
  private val presenter by lazy { own(providers.editProfile.get()) }
  private lateinit var stage: FrameLayout
  private lateinit var content: View
  private var panel: AvatarPanel? = null
  private lateinit var badge: AvatarEditDrawable
  private lateinit var edit: ImageButton
  private val drawing = MotionClock.Track(540L, { tick ->
    badge.progress = MotionClock.ease.getInterpolation(tick)
    // Settle the entrance before the independent pencil-to-camera motion takes over.
    val rise = (tick / .32f).coerceAtMost(1f)
    val stretch = (.26f * sin(5.0 * PI * tick) * (1f - tick) * (1f - tick)).toFloat()
    val scale = 1f - .54f * (1f - rise) * (1f - rise)
    edit.run {
      alpha = rise
      scaleX = scale - stretch
      scaleY = scale + stretch
    }
  })
  private var active = false
  private var closingFrom = 0f

  override fun onCreateView(): View = with(host) {
    val name = field(R.string.edit_profile_nickname, floating = true)
    val signature = field(R.string.edit_profile_signature, floating = true)
    val username = label(size = 16, color = colors.primary).center().single()
    // Keep the header together when the keyboard opens in a short window.
    val windowRoot = window.decorView
    val insets = ViewCompat.getRootWindowInsets(windowRoot)
      ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
    val height = if (0 < windowRoot.height) {
      windowRoot.height - (insets?.top ?: 0) - (insets?.bottom ?: 0)
    } else {
      resources.configuration.screenHeightDp.dpi
    }
    val compact = 510.dpi >= height
    val avatarSize = if (compact) 72 else 108
    val photoSize = (avatarSize + 20).dpi
    val face = FrameLayout(host)
    sharedElement = face
    badge = AvatarEditDrawable(colors.primary, colors.onPrimary)
    edit = ImageButton(host)
      .apply {
        this.alpha = 0f
        this.contentDescription = getString(R.string.avatar_edit)
        this.setTag(R.id.localized_description, R.string.avatar_edit)
        this.setImageDrawable(badge)
        val inset = (AvatarPanel.TARGET - AvatarPanel.SIZE) / 2
        this.press(radius = AvatarPanel.SIZE / 2) { choosePicture() }
        this.foreground = InsetDrawable(background, inset.dpi)
        this.background = InsetDrawable(box(colors.background, 18), (inset - 2).dpi)
        this.pad(inset, inset)
      }
    val photo = FrameLayout(host)
      .apply {
        this.addView(face, FrameLayout.LayoutParams(avatarSize.dpi, avatarSize.dpi, Gravity.CENTER))
        this.addView(edit, FrameLayout.LayoutParams(AvatarPanel.TARGET.dpi, AvatarPanel.TARGET.dpi, Gravity.END or Gravity.BOTTOM))
      }
    val save = progressButton(R.string.save) {
      if (presenter.uiState.value.loadFailed) {
        presenter.retry()
      } else {
        presenter.setNickname(name.text.toString())
        presenter.setSignature(signature.text.toString())
        presenter.save()
      }
    }
    var initialized = false
    var url: String? = null
    var initials: String? = null
    watch(presenter.uiState) { state ->
      if (state.loaded && !initialized) {
        initialized = true
        name.setText(state.nickname)
        signature.setText(state.signature)
        username.text = state.username.asHandle()
      }
      if (state.loaded && (url != state.avatarURL || state.avatarURL.isBlank() && initials != state.nickname)) {
        initials = state.nickname
        url = state.avatarURL
        face.bindProfilePhoto(state.nickname, url, avatarSize) { presentActivity(it) }
      }
      name.isEnabled = initialized && !state.isSaving
      signature.isEnabled = name.isEnabled
      save.run {
        setText(if (state.loadFailed) R.string.retry else R.string.save)
        loading = state.isSaving || !state.loaded && !state.loadFailed
        isEnabled = initialized || state.loadFailed
      }
      edit.isEnabled = name.isEnabled
      face.isEnabled = name.isEnabled
      username.isVisible = state.loadFailed || state.loaded && username.text.isNotBlank()
      if (state.loadFailed) {
        username.setText(R.string.profile_load_failed)
      }
    }
    watch(presenter.saveResults) { success ->
      if (success) {
        save.post {
          if (lifetime.isActive && isCurrentPage() && save.isAttachedToWindow) {
            back()
          }
        }
      } else {
        notice(getString(R.string.profile_save_failed))
      }
    }
    content = column()
      .apply {
        this.put(top(caption(R.string.edit_profile_title), ::back))
        this.grow(scrollForm(column()
          .apply {
            this.gravity = Gravity.CENTER_HORIZONTAL
            this.pad(18, 16)
            this.put(photo, photoSize, photoSize)
            this.put(username, gap = 4)
            this.put(name, gap = if (compact) 12 else 22)
            this.put(signature, gap = 12)
            this.put(save, gap = 24)
          }))
      }
    stage = FrameLayout(host)
      .apply { this.addView(content, MATCH_PARENT, MATCH_PARENT) }
    stage
  }

  override fun interceptBack(): Boolean {
    val sheet = panel ?: return false
    if (!sheet.showing) {
      return false
    }
    sheet.back()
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
      edit.alpha = minOf(edit.alpha, badge.progress * 4f)
    }
  }

  private fun choosePicture() {
    if (!active || !edit.isEnabled) {
      return
    }
    host.currentFocus?.hideIme()
    drawing.finish()
    val album = panel ?: AvatarPanel(
      host, content, badge, ::requestAccess, ::systemPicker, { crop(it) }, ::requestCamera,
      { file -> crop(Uri.fromFile(file), file) }
    ).also {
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
        presentActivity(AvatarCropActivity(uri, file, presenter))
      } else if (null != file) {
        Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext) { file.delete() }
      }
    }
  }

  private fun requestCamera(start: () -> Unit) {
    if (!active || !(panel?.ready ?: false)) {
      return
    }
    host.prompt(this, Manifest.permission.CAMERA) { granted ->
      if (granted) {
        stage.post {
          if (active && true == panel?.ready) {
            start()
          }
        }
      } else {
        host.notice(host.getString(R.string.qr_unavailable))
      }
    }
  }

  override fun onDestroy() {
    drawing.cancel()
    panel?.destroy()
    super.onDestroy()
  }
}
