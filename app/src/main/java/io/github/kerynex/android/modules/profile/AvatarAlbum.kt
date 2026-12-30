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
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.kerynex.android.LauncherActivity
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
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
  systemPicker: () -> Unit,
  select: (Uri) -> Unit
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
  private val photos = AvatarAlbumAdapter { uri ->
    if (active) {
      select(uri)
    }
  }
  private val retryMore = host.action(host.caption(R.string.avatar_album_more_failed)) {
    next?.let { load(it) }
  }
  private val grid = GridLayoutManager(host, columns(host.resources.displayMetrics.widthPixels))
  private val list = RecyclerListView(host)
    .apply {
      this.layoutManager = grid
      this.adapter = photos
      this.itemAnimator = null
      this.clipToPadding = false
      pad(6, 6)
      emptyState(R.drawable.ic_ms_photo_library, R.string.avatar_album_empty)
      addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
        val width = right - left
        if (0 < width && width != oldRight - oldLeft) {
          grid.spanCount = columns(width)
        }
      }
      addOnScrollListener(object : RecyclerView.OnScrollListener() {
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
      setPaddingRelative(20.dpi, 0, 6.dpi, 0)
      grow(host.label(host.caption(R.string.avatar_album_limited), 14, host.colors.onSurfaceVariant))
      put(host.action(host.caption(R.string.avatar_album_manage), click = requestAccess)).minHeight = 48.dpi
    }
  private val loading = ProgressBar(host)
    .apply {
      this.indeterminateTintList = ColorStateList.valueOf(host.colors.primary)
      this.contentDescription = context.getString(R.string.loading)
      setTag(R.id.localized_description, R.string.loading)
    }
  private val prompt = FrameLayout(host)
  val root: View = host.column()
    .apply {
      put(host.row()
        .apply {
          this.minimumHeight = 56.dpi
          setPaddingRelative(20.dpi, 0, 6.dpi, 0)
          val title = grow(host.label(host.caption(R.string.avatar_album_title), 20, bold = true)
            .single())
          ViewCompat.setAccessibilityHeading(title, true)
          put(host.action(host.caption(R.string.avatar_album_picker), click = systemPicker)).minHeight = 48.dpi
        })
      put(limited)
      grow(FrameLayout(host)
        .apply {
          addView(list, MATCH_PARENT, MATCH_PARENT)
          addView(loading, FrameLayout.LayoutParams(36.dpi, 36.dpi, Gravity.CENTER))
          addView(prompt, MATCH_PARENT, MATCH_PARENT)
        })
      put(retryMore)
    }

  private fun columns(width: Int) = ((width + 24.dpi) / 108.dpi).coerceIn(2, 10)

  fun start() {
    if (!scope.isActive) {
      return
    }
    stop()
    active = true
    next = null
    list.visibility = View.INVISIBLE
    photos.clear()
    retryMore.isVisible = false
    prompt.removeAllViews()
    val permissions = permissions()
    val all = granted(permissions.first())
    limited.isVisible = !all && 1 < permissions.size && granted(permissions.last())
    if (!all && !limited.isVisible) {
      showPrompt(R.string.avatar_album_access_title, R.string.avatar_album_access_detail, R.string.avatar_album_allow, requestAccess)
      return
    }
    grid.scrollToPosition(0)
    loading.isVisible = true
    load(null)
  }

  private fun granted(permission: String) = PackageManager.PERMISSION_GRANTED == host.checkSelfPermission(permission)

  private fun showPrompt(title: Int, detail: Int, button: Int, action: () -> Unit) {
    loading.isVisible = false
    val content = host.column()
      .apply {
        this.gravity = Gravity.CENTER
        pad(28, 16)
        put(ImageView(host)
          .apply { setImageDrawable(host.symbol(Glyph.GALLERY, host.colors.primary)) }, 54.dpi, 54.dpi)
        put(host.label(host.caption(title), 18, bold = true)
          .center(), gap = 16)
        if (0 != detail) {
          put(host.label(host.caption(detail), 14, host.colors.onSurfaceVariant)
            .center(), gap = 8)
        }
        put(host.action(host.caption(button), primary = true, click = action), WRAP_CONTENT, gap = 20).minHeight = 48.dpi
      }
    prompt.addView(host.scroll(content), MATCH_PARENT, MATCH_PARENT)
  }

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
        if (null == after) {
          showPrompt(R.string.avatar_album_failed, 0, R.string.retry, ::start)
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
      list.isVisible = true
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
          putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(time, time, after.id.toString()))
          " AND ($added < ? OR ($added = ? AND $id < ?))"
        } else {
          ""
        }
        putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaColumns.SIZE} > 0$selection")
        putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "$added DESC, $id DESC")
        putInt(ContentResolver.QUERY_ARG_LIMIT, PAGE_SIZE + 1)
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
