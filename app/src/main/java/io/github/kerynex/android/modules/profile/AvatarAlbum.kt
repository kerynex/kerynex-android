package io.github.kerynex.android.modules.profile

import android.Manifest.permission.READ_EXTERNAL_STORAGE
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
import android.content.ContentResolver
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.BaseColumns
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.ProgressBar
import com.bumptech.glide.Glide
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.kerynex.android.LauncherActivity
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.modules.theme.isNightMode
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class AvatarAlbum(
  private val host: LauncherActivity,
  private val requestAccess: () -> Unit,
  private val systemPicker: () -> Unit,
  select: (Uri) -> Unit,
  camera: View
) {
  internal companion object {
    private const val PAGE_SIZE = 96

    fun permissions(): Array<String> = when {
      34 <= Build.VERSION.SDK_INT -> arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VISUAL_USER_SELECTED)
      33 <= Build.VERSION.SDK_INT -> arrayOf(READ_MEDIA_IMAGES)
      else                        -> arrayOf(READ_EXTERNAL_STORAGE)
    }
  }

  private val scope = MainScope()
  private var active = false
  private var request: Job? = null
  private var signal: CancellationSignal? = null
  private var next: AlbumPhoto? = null
  private var options: PopupMenu? = null
  private val picker = host.column().apply {
    this.gravity = Gravity.CENTER
    this.press(host.colors.surfaceVariant, 0, systemPicker)
    this.put(ImageView(host).apply { this.setImageDrawable(host.symbol(Glyph.GALLERY, host.colors.primary)) }, 32.dpi, 32.dpi)
    this.put(host.label(host.caption(R.string.avatar_album_picker), 14, host.colors.primary).center(), gap = 6)
  }
  private val photos = AvatarAlbumAdapter(Glide.with(host), camera, picker) { uri ->
    if (active) {
      select(uri)
    }
  }
  private val retryMore = host.action(host.caption(R.string.avatar_album_more_failed)) {
    next?.let { load(it) }
  }
  private val grid = GridLayoutManager(host, 3).apply {
    this.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
      override fun getSpanSize(position: Int) = if (0 == position) 3 else 1
    }
  }
  private val list = RecyclerListView(host)
    .apply {
      this.layoutManager = grid
      this.adapter = photos
      this.itemAnimator = null
      this.overScrollMode = View.OVER_SCROLL_NEVER
      this.background = context.box(host.colors.surface, 18)
      this.clipToOutline = true
      this.addOnScrollListener(object : RecyclerView.OnScrollListener() {
        override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
          val anchor = next ?: return
          if (!retryMore.isVisible && photos.itemCount - grid.findLastVisibleItemPosition() <= 2 * grid.spanCount) {
            load(anchor)
          }
        }
      })
    }
  private val limited = host.row()
    .apply {
      this.isVisible = false
      this.background = host.box(host.colors.surfaceVariant, 0)
      this.setPaddingRelative(20.dpi, 0, 6.dpi, 0)
      this.grow(host.label(host.caption(R.string.avatar_album_limited), 14, host.colors.onSurfaceVariant))
      this.put(host.action(host.caption(R.string.avatar_album_manage), click = requestAccess)).minHeight = 48.dpi
    }
  private val loading = ProgressBar(host)
    .apply {
      this.indeterminateTintList = ColorStateList.valueOf(host.colors.primary)
      this.contentDescription = context.getString(R.string.loading)
      this.setTag(R.id.localized_description, R.string.loading)
    }
  private val allow = host.action(host.caption(R.string.avatar_album_allow), click = requestAccess)
  private val more = host.iconButton(Glyph.MORE, R.string.avatar_album_options, ::showOptions).apply {
    val ripple = background
    this.background = host.box(host.colors.surface, 26)
    this.foreground = ripple
  }

  private fun showOptions() {
    val menu = PopupMenu(host, more)
    options = menu
    menu.run {
      this.menu.add(R.string.avatar_album_picker).setOnMenuItemClickListener {
        systemPicker()
        true
      }
      if (!granted(permissions().first())) {
        this.menu.add(R.string.avatar_album_manage).setOnMenuItemClickListener {
          requestAccess()
          true
        }
      }
      setOnDismissListener { options = null }
      show()
    }
  }

  val title = host.label(host.caption(R.string.avatar_album_title), 18, bold = true)
    .single().center().apply { this.pad(60, 0) }
  val root: View = host.column().apply {
    this.setBackgroundColor(host.colors.surfaceVariant)
    this.put(FrameLayout(host)
      .apply {
        if (!host.isNightMode) {
          this.setBackgroundColor(host.colors.surfaceVariant)
        }
        ViewCompat.setAccessibilityHeading(title, true)
        this.addView(title, MATCH_PARENT, MATCH_PARENT)
        this.addView(more, FrameLayout.LayoutParams(48.dpi, 48.dpi, Gravity.END or Gravity.CENTER_VERTICAL)
          .apply {
            this.marginEnd = 6.dpi
          })
        this.addView(loading, FrameLayout.LayoutParams(24.dpi, 24.dpi, Gravity.START or Gravity.CENTER_VERTICAL)
          .apply {
            this.marginStart = 18.dpi
          })
      }
      .actionBarSurface(), height = 60.dpi)
    this.put(limited)
    this.put(allow)
    this.grow(list)
    this.put(retryMore)
  }

  fun rewind() {
    list.stopScroll()
    grid.scrollToPositionWithOffset(0, 0)
  }

  fun start() {
    if (!scope.isActive) {
      return
    }
    stop()
    active = true
    next = null
    photos.clear()
    retryMore.isVisible = false
    rewind()
    val permissions = permissions()
    val all = granted(permissions.first())
    limited.isVisible = !all && 1 < permissions.size && granted(permissions.last())
    allow.isVisible = !all && !limited.isVisible
    if (allow.isVisible) {
      loading.isVisible = false
      return
    }
    loading.isVisible = true
    load(null)
  }

  private fun granted(permission: String) = PackageManager.PERMISSION_GRANTED == host.checkSelfPermission(permission)

  private fun load(after: AlbumPhoto?) {
    if (!active || (request?.isActive ?: false)) {
      return
    }
    retryMore.isVisible = false
    val cancellation = CancellationSignal()
    signal = cancellation
    request = scope.launch {
      val page = try {
        withContext(Dispatchers.IO) { query(after, cancellation) }
      } catch (x: Throwable) {
        ensureActive()
        loading.isVisible = false
        if (null == after) {
          list.emptyState(R.drawable.ic_ms_photo_library, R.string.avatar_album_failed, R.string.retry, 1, ::start)
        } else {
          retryMore.isVisible = true
        }
        return@launch
      }
      next = if (PAGE_SIZE < page.size) page[PAGE_SIZE - 1] else null
      if (page.isNotEmpty()) {
        photos.append(page.take(PAGE_SIZE))
      }
      loading.isVisible = false
      if (page.isEmpty() && null == after) {
        list.emptyState(R.drawable.ic_ms_photo_library, R.string.avatar_album_empty, headerCount = 1)
      }
    }
  }

  private fun query(after: AlbumPhoto?, cancellation: CancellationSignal): List<AlbumPhoto> {
    val id = BaseColumns._ID
    val added = MediaColumns.DATE_ADDED
    val projection = arrayOf(id, added, MediaColumns.DATE_MODIFIED, MediaColumns.DISPLAY_NAME)
    val args = Bundle()
      .apply {
        // Keyset pagination keeps scrolling stable when new photos arrive with the same timestamp.
        val selection = if (null != after) {
          val time = after.added.toString()
          this.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(time, time, after.id.toString()))
          " AND ($added < ? OR ($added = ? AND $id < ?))"
        } else {
          ""
        }
        this.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaColumns.SIZE} > 0$selection")
        this.putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "$added DESC, $id DESC")
        this.putInt(ContentResolver.QUERY_ARG_LIMIT, PAGE_SIZE + 1)
      }
    val cursor = checkNotNull(host.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, args, cancellation))
    return cursor.use {
      buildList {
        while (PAGE_SIZE >= size && cursor.moveToNext()) {
          cancellation.throwIfCanceled()
          add(AlbumPhoto(cursor.getLong(0), cursor.getLong(1), cursor.getLong(2), cursor.getString(3)))
        }
      }
    }
  }

  fun stop() {
    active = false
    options?.dismiss()
    request?.cancel()
    request = null
    signal?.cancel()
    signal = null
  }

  fun destroy() {
    stop()
    scope.cancel()
    list.clearOnScrollListeners()
    list.adapter = null
    photos.clear()
  }
}
