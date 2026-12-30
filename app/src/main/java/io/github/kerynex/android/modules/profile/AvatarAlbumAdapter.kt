package io.github.kerynex.android.modules.profile

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.RequestManager
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.signature.ObjectKey
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*

internal data class AlbumPhoto(val id: Long, val added: Long, val modified: Long, val name: String?) {
  val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
}

internal class AvatarAlbumAdapter(
  private val requests: RequestManager,
  private val camera: View,
  private val picker: View,
  private val select: (Uri) -> Unit
) : RecyclerView.Adapter<AvatarAlbumAdapter.Holder>() {
  private companion object {
    const val FIRST_PHOTOS = 4
  }

  class Holder(val tile: View) : RecyclerView.ViewHolder(tile)
  private val photos = mutableListOf<AlbumPhoto>()
  private val remaining get() = (photos.size - FIRST_PHOTOS).coerceAtLeast(0)

  fun append(page: List<AlbumPhoto>) {
    val first = photos.isEmpty()
    val start = itemCount
    photos.addAll(page)
    if (first) {
      notifyItemChanged(0)
    }
    if (start < itemCount) {
      notifyItemRangeInserted(start, itemCount - start)
    }
  }

  fun clear() {
    val count = remaining
    photos.clear()
    notifyItemChanged(0)
    if (0 < count) {
      notifyItemRangeRemoved(1, count)
    }
  }

  override fun getItemCount() = 1 + remaining
  override fun getItemViewType(position: Int) = if (0 == position) 1 else 0

  override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
    val tile = if (1 == viewType) FirstTiles(parent.context) else Thumbnail(parent.context)
    tile.layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
      if (0 == viewType) {
        val gap = 2.dpi / 2
        this.setMargins(gap, gap, gap, gap)
      }
    }
    return Holder(tile)
  }

  override fun onBindViewHolder(holder: Holder, position: Int) {
    val tile = holder.tile
    if (tile is FirstTiles) {
      tile.bind(camera, picker, photos.isEmpty())
      tile.images.forEachIndexed { index, view -> bindPhoto(view, index) }
    } else {
      bindPhoto(tile as Thumbnail, position - 1 + FIRST_PHOTOS)
    }
  }

  private fun bindPhoto(image: Thumbnail, index: Int) {
    val photo = photos.getOrNull(index)
    if (null == photo) {
      requests.clear(image)
      image.visibility = View.INVISIBLE
      return
    }
    val context = image.context
    image.run {
      visibility = View.VISIBLE
      contentDescription = photo.name?.takeIf { it.isNotBlank() } ?: context.getString(R.string.avatar_album_item, index + 1)
      press(radius = 0) { select(photo.uri) }
      foreground = background
      background = context.box(context.colors.surfaceVariant, 0)
    }
    requests.asBitmap()
      .load(photo.uri)
      .signature(ObjectKey(photo.modified))
      .diskCacheStrategy(DiskCacheStrategy.NONE)
      .centerCrop()
      .error(context.symbol(Glyph.GALLERY, context.colors.onSurfaceVariant))
      .into(image)
      .clearOnDetach()
  }

  override fun onViewRecycled(holder: Holder) {
    when (val tile = holder.tile) {
      is FirstTiles -> tile.images.forEach { requests.clear(it) }
      is Thumbnail  -> requests.clear(tile)
    }
  }

  // A single full-span cell gives the live camera two rows without nesting scrollable lists.
  private class FirstTiles(context: Context, attrs: AttributeSet?, style: Int, res: Int) : FrameLayout(context, attrs, style, res) {
    constructor(context: Context, attrs: AttributeSet?, style: Int) : this(context, attrs, style, 0)
    constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
    constructor(context: Context) : this(context, null)

    val images = List(FIRST_PHOTOS) { Thumbnail(context) }
    private val cells = List(5) {
      FrameLayout(context).also { addView(it) }
    }

    fun bind(camera: View, picker: View, empty: Boolean) {
      cells.forEach { it.removeAllViews() }
      listOf(camera, if (empty) picker else images[0], images[1], images[2], images[3]).forEachIndexed { index, view ->
        (view.parent as? ViewGroup)?.removeView(view)
        cells[index].addView(view, MATCH_PARENT, MATCH_PARENT)
      }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
      val side = MeasureSpec.getSize(widthMeasureSpec) / 3
      val gap = 2.dpi / 2
      cells.forEachIndexed { index, view ->
        val row = if (3 <= index) 1 else 0
        val column = if (0 == index) 0 else 1 + (index - 1) % 2
        (view.layoutParams as LayoutParams).run {
          gravity = Gravity.LEFT or Gravity.TOP
          width = side - 2 * gap
          height = (if (0 == index) side * 2 else side) - 2 * gap
          leftMargin = (if (View.LAYOUT_DIRECTION_RTL == layoutDirection) 2 - column else column) * side + gap
          topMargin = row * side + gap
        }
      }
      super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(side * 2, MeasureSpec.EXACTLY))
    }
  }

  private class Thumbnail(context: Context, attrs: AttributeSet?, style: Int, res: Int) : ImageView(context, attrs, style, res) {
    constructor(context: Context, attrs: AttributeSet?, style: Int) : this(context, attrs, style, 0)
    constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
    constructor(context: Context) : this(context, null)

    init {
      scaleType = ScaleType.CENTER_CROP
      pad(0, 0)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
      val size = MeasureSpec.getSize(widthMeasureSpec)
      setMeasuredDimension(size, size)
    }
  }
}
