package io.github.kerynex.android.modules.profile

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.AttributeSet
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.RequestManager
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.signature.ObjectKey
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.Glyph
import io.github.kerynex.android.widgets.box
import io.github.kerynex.android.widgets.press
import io.github.kerynex.android.widgets.symbol

internal data class AlbumPhoto(val id: Long, val added: Long, val modified: Long, val name: String?) {
  val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
}

internal class AvatarAlbumAdapter(private val select: (Uri) -> Unit) : RecyclerView.Adapter<AvatarAlbumAdapter.Holder>() {
  internal class Holder(val image: ImageView, val requests: RequestManager) : RecyclerView.ViewHolder(image)

  private val photos = mutableListOf<AlbumPhoto>()

  fun append(page: List<AlbumPhoto>) {
    val start = photos.size
    photos.addAll(page)
    notifyItemRangeInserted(start, page.size)
  }

  fun clear() {
    val count = photos.size
    if (0 < count) {
      photos.clear()
      notifyItemRangeRemoved(0, count)
    }
  }

  override fun getItemCount() = photos.size

  override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
    val image = Thumbnail(parent.context)
      .apply {
        this.layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
          .apply { setMargins(2.dpi, 2.dpi, 2.dpi, 2.dpi) }
        this.scaleType = ImageView.ScaleType.CENTER_CROP
        this.clipToOutline = true
      }
    val holder = Holder(image, Glide.with(parent))
    image.run {
      press(radius = 4) {
        val photo = photos.getOrNull(holder.bindingAdapterPosition) ?: return@press
        select(photo.uri)
      }
      val ripple = background
      background = context.box(context.colors.surfaceVariant, 4)
      foreground = ripple
    }
    return holder
  }

  override fun onBindViewHolder(holder: Holder, position: Int) {
    val photo = photos[position]
    val context = holder.image.context
    holder.image.contentDescription = photo.name?.takeIf { it.isNotBlank() } ?: context.getString(R.string.avatar_album_item, position + 1)
    holder.requests.asBitmap()
      .load(photo.uri)
      .signature(ObjectKey(photo.modified))
      .diskCacheStrategy(DiskCacheStrategy.NONE)
      .centerCrop()
      .error(context.symbol(Glyph.GALLERY, context.colors.onSurfaceVariant))
      .into(holder.image)
      .clearOnDetach()
  }

  override fun onViewRecycled(holder: Holder) {
    holder.requests.clear(holder.image)
    holder.image.contentDescription = null
  }

  private class Thumbnail(context: Context, attrs: AttributeSet?, style: Int, res: Int) : ImageView(context, attrs, style, res) {
    constructor(context: Context, attrs: AttributeSet?, style: Int) : this(context, attrs, style, 0)
    constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
    constructor(context: Context) : this(context, null)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
      val size = MeasureSpec.getSize(widthMeasureSpec)
      setMeasuredDimension(size, size)
    }
  }
}
