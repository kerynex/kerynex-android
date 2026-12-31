package io.github.kerynex.android.modules.profile

import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.ktv.dpf
import android.graphics.*
import android.graphics.drawable.Drawable
import android.media.ExifInterface
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.view.doOnLayout
import io.github.kerynex.android.R
import io.github.kerynex.android.base.BaseActivity
import io.github.kerynex.android.modules.theme.Palette
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.*
import kotlin.math.max
import kotlin.math.roundToInt

internal class AvatarCropActivity(
  private val uri: Uri,
  private val temporary: File?,
  private val presenter: EditProfilePresenter
) : BaseActivity("crop_avatar") {
  private var gesture: ZoomGesture? = null
  private var saving = false

  override fun interceptBack() = saving

  override fun onCreateView(): View = with(host) {
    val palette = host.colors
    val photo = ImageView(host)
    val area = FrameLayout(host)
    val holder = FrameLayout(host)
    holder.addView(area, FrameLayout.LayoutParams(0, 0, Gravity.CENTER))
    area.addView(photo, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
    // Show the whole photo behind the shade, while gestures and export use the same square.
    area.clipChildren = false
    holder.foreground = CropMask(palette)
    gesture = ZoomGesture(area, photo) {}
    lateinit var original: Bitmap
    val save = progressButton(R.string.save) {
      val scale = photo.width * photo.scaleX / original.width
      val x = photo.translationX + (area.width - photo.width * photo.scaleX) / 2f
      val y = photo.translationY + (area.height - photo.height * photo.scaleY) / 2f
      val ratio = 512f / area.width
      saving = true
      submit.loading = true
      lifetime.launch {
        try {
          val data = withContext(Dispatchers.Default) {
            val result = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(result)
            canvas.drawColor(palette.white)
            canvas.scale(ratio, ratio)
            canvas.translate(x, y)
            canvas.scale(scale, scale)
            canvas.drawBitmap(original, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            ByteArrayOutputStream()
              .use { buffer ->
                check(result.compress(Bitmap.CompressFormat.JPEG, 92, buffer))
                buffer.toByteArray()
              }
          }
          presenter.uploadAvatar(data)
          saving = false
          back()
        } catch (x: Throwable) {
          ensureActive()
          saving = false
          submit.loading = false
          notice(getString(R.string.avatar_save_error))
        }
      }
    }
    submit = save
    save.isEnabled = false
    lifetime.launch {
      try {
        original = withContext(Dispatchers.IO) { decode() }
        holder.doOnLayout {
          val size = minOf(it.width, it.height)
          if (0 < size) {
            val factor = max(size.toFloat() / original.width, size.toFloat() / original.height)
            area.layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
            photo.layoutParams = FrameLayout.LayoutParams((original.width * factor).roundToInt(),
              (original.height * factor).roundToInt(), Gravity.CENTER)
            photo.setImageBitmap(original)
            area.doOnLayout { save.isEnabled = true }
          }
        }
      } catch (x: Throwable) {
        ensureActive()
        notice(getString(R.string.avatar_open_error))
        back()
      }
    }
    column().apply {
      this.setBackgroundColor(palette.black)
      this.put(navigationRow()
        .apply {
          this.setBackgroundColor(palette.black)
          this.putBack {
            if (!saving) {
              back()
            }
          }
            .setColorFilter(palette.white)
          this.grow(label(caption(R.string.avatar_crop), 20, palette.white, true)
            .single())
        })
      this.grow(holder)
      this.put(row().apply {
        this.pad(12, 12)
        this.grow(label(caption(R.string.avatar_crop_hint), 14, palette.cropHintText)
          .apply {
            this.background = box(palette.cropHintBackground, 24)
            this.pad(16, 12)
          })
        this.put(save, width = 92.dpi, gap = 8)
      })
    }
  }

  private lateinit var submit: ProgressButton

  private fun decode(): Bitmap {
    fun stream() = checkNotNull(host.contentResolver.openInputStream(uri))
    val options = BitmapFactory.Options()
      .apply { this.inJustDecodeBounds = true }
    stream()
      .use { BitmapFactory.decodeStream(it, null, options) }
    check(0 < options.outWidth && 0 < options.outHeight)
    options.inJustDecodeBounds = false
    while (2048 < max(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1)) {
      options.inSampleSize = 2 * options.inSampleSize.coerceAtLeast(1)
    }
    val source = checkNotNull(stream()
      .use { BitmapFactory.decodeStream(it, null, options) })
    val orientation = runCatching { stream()
      .use { ExifInterface(it)
        .getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } }
      .getOrDefault(1)
    val transform = Matrix()
    when (orientation) {
      2       -> transform.setScale(-1f, 1f)
      3       -> transform.setRotate(180f)
      4       -> transform.setScale(1f, -1f)
      5, 6, 7 -> {
        transform.setRotate(90f)
        if (6 != orientation) {
          transform.postScale(if (5 == orientation) -1f else 1f, if (7 == orientation) -1f else 1f)
        }
      }
      8       -> transform.setRotate(-90f)
    }
    return Bitmap.createBitmap(source, 0, 0, source.width, source.height, transform, true)
  }

  override fun onDestroy() {
    gesture?.stop()
    temporary?.let { file ->
      Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext) { file.delete() }
    }
    super.onDestroy()
  }
}

private class CropMask(palette: Palette) : Drawable() {
  private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    .apply { this.color = palette.cropScrim }
  private val edge = Paint(Paint.ANTI_ALIAS_FLAG)
    .apply {
      this.color = palette.white
      this.style = Paint.Style.STROKE
      this.strokeWidth = 2.dpf
    }
  private val ring = Path()
  private var radius = 0f

  override fun onBoundsChange(bounds: Rect) {
    ring.reset()
    ring.fillType = Path.FillType.EVEN_ODD
    ring.addRect(RectF(bounds), Path.Direction.CW)
    radius = minOf(bounds.width(), bounds.height()) / 2f
    ring.addCircle(bounds.exactCenterX(), bounds.exactCenterY(), radius, Path.Direction.CW)
  }

  override fun draw(canvas: Canvas) {
    canvas.drawPath(ring, shade)
    canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), radius, edge)
  }

  override fun setAlpha(alpha: Int) {
    shade.alpha = alpha
    invalidateSelf()
  }

  override fun setColorFilter(filter: ColorFilter?) {
    shade.colorFilter = filter
    invalidateSelf()
  }

  @Deprecated("Deprecated in Android")
  override fun getOpacity() = PixelFormat.TRANSLUCENT
}
