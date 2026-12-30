package io.github.kerynex.android.modules.profile

import android.Manifest
import android.content.Intent
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import androidx.core.content.FileProvider
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import java.io.File
import kotlinx.coroutines.*

internal class EditProfileActivity : BaseActivity(Routes.EDIT_PROFILE) {
  private val presenter by lazy { own(providers.editProfile.get()) }
  private var choosing = false

  override fun onCreateView(): View = with(host) {
    val name = field(R.string.edit_profile_nickname)
    val signature = field(R.string.edit_profile_signature)
    val username = label(size = 16)
    val face = FrameLayout(host)
    sharedElement = face
    val edit = iconButton(Glyph.EDIT, R.string.avatar_edit) { choosePicture(face) }
      .apply {
        this.scaleX = 0f
        this.scaleY = 0f
        setImageDrawable(symbol(Glyph.EDIT, colors.onPrimary))
        press(colors.primary, 24) { choosePicture(face) }
        pad(8, 8)
      }
    val photo = FrameLayout(host)
      .apply {
        addView(face, FrameLayout.LayoutParams(108.dpi, 108.dpi, Gravity.CENTER))
        addView(edit, FrameLayout.LayoutParams(40.dpi, 40.dpi, Gravity.END or Gravity.BOTTOM))
        setOnClickListener { choosePicture(face) }
        this.contentDescription = getString(R.string.avatar_edit)
      }
    photo.post {
      fun reveal() {
        if (photo.isAttachedToWindow) {
          edit.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(180)
            .setInterpolator(OvershootInterpolator(1.25f))
            .start()
        }
      }
      if (!deferUntilTransitionEnds(::reveal)) {
        reveal()
      }
    }
    val save = progressButton(R.string.save) {
      presenter.setNickname(name.text.toString())
      presenter.setSignature(signature.text.toString())
      presenter.save()
    }
    var initialized = false
    var url: String? = null
    watch(presenter.uiState) { state ->
      if (state.loaded && !initialized) {
        initialized = true
        name.setText(state.nickname)
        signature.setText(state.signature)
        username.text = state.username
      }
      if (state.loaded && url != state.avatarURL) {
        url = state.avatarURL
        face.removeAllViews()
        face.addView(avatar(state.nickname, url, 108), -1, -1)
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
    column()
      .apply {
        put(top(caption(R.string.edit_profile_title), ::back))
        grow(scroll(column()
          .apply {
            this.gravity = Gravity.CENTER_HORIZONTAL
            pad(18, 16)
            put(photo, 120.dpi, 120.dpi)
            put(name, gap = 22)
            put(signature, gap = 12)
            put(label(caption(R.string.edit_profile_username), 13, colors.secondary), gap = 18)
            put(username, gap = 5)
            put(save, gap = 24)
          }))
      }
  }

  private fun choosePicture(view: View) {
    if (choosing) {
      return
    }
    choosing = true
    host.currentFocus?.hideIme()
    lifetime.launch {
      val result = BottomPopupWindow.Builder(view)
        .build()
        .await()
      choosing = false
      when (result) {
        BottomPopupWindow.CAMERA  -> camera()
        BottomPopupWindow.GALLERY -> {
          val pick = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .setType("image/*")
            .addCategory(Intent.CATEGORY_OPENABLE)
          host.launch(this@EditProfileActivity, pick) { response ->
            response?.data?.let { presentActivity(AvatarCropActivity(it, null, presenter)) }
          }
        }
      }
    }
  }

  private fun camera() {
    host.prompt(this, Manifest.permission.CAMERA) { granted ->
      if (granted) {
        val directory = File(host.cacheDir, "camera")
          .also { it.mkdirs() }
        val file = File.createTempFile("avatar", ".jpg", directory)
        val uri = FileProvider.getUriForFile(host, host.packageName + ".fileprovider", file)
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
          .putExtra(MediaStore.EXTRA_OUTPUT, uri)
          .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        host.launch(this, intent) {
          if (null != it) {
            presentActivity(AvatarCropActivity(uri, file, presenter))
          } else {
            file.delete()
          }
        }
      }
    }
  }
}
