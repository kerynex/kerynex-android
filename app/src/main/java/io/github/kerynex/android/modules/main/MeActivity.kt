package io.github.kerynex.android.modules.main

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import androidx.core.view.ViewCompat
import io.github.kerynex.android.BuildConfig
import io.github.kerynex.android.R
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.profile.ProfileUiState
import io.github.kerynex.android.modules.settings.languageName
import io.github.kerynex.android.modules.theme.DayNightDrawable
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.modules.theme.isNightMode
import io.github.kerynex.android.widgets.*

internal class MeActivity(
  private val context: Context,
  private val logout: ProgressButton,
  private val navigate: (String) -> Unit,
  openSafety: () -> Unit,
  retry: () -> Unit,
  toggleTheme: (View) -> Unit,
  edit: (View) -> Unit
) {
  private val palette = context.colors
  private val themeButton = ImageButton(context)
    .apply {
      val dark = context.isNightMode
      val description = if (dark) R.string.theme_switch_day else R.string.theme_switch_night
      this.id = R.id.theme_toggle
      this.minimumWidth = 48.dpi
      this.minimumHeight = 48.dpi
      this.scaleType = ImageView.ScaleType.CENTER
      this.pad(0, 0)
      this.contentDescription = context.getString(description)
      this.setTag(R.id.localized_description, description)
      this.setImageDrawable(DayNightDrawable(dark)
        .apply { this.setTint(palette.onSurface) })
      this.press(radius = 24) { toggleTheme(this) }
    }
  private val title = context.top(context.caption(R.string.tab_me), null, themeButton)
  private val profile = ProfileHeader(context, edit)
  private val header = FrameLayout(context)
  private val warning = context.entry(
    context.caption(R.string.request_error),
    suffix = context.action(context.caption(R.string.retry), click = retry)
  )
  val list = context.items()
  private val language = detail()
  private val cache = detail()
  private val version = detail()
    .apply { this.text = BuildConfig.VERSION_NAME }
  private val controls = with(context) {
    listOf(
      column()
        .apply {
          this.put(header)
          this.put(warning)
          warning.visibility = View.GONE
        },
      heading(R.string.settings_security),
      setting(R.drawable.ic_ms_lock, R.string.settings_account, Routes.ACCOUNT_SECURITY, first = true),
      setting(R.drawable.ic_ms_chat_bubble, R.string.safety_safety, openSafety),
      setting(R.drawable.ic_ms_devices, R.string.devices_title, Routes.DEVICES),
      setting(R.drawable.ic_ms_block, R.string.blocked_users_title, Routes.BLOCKED_USERS, last = true),
      heading(R.string.settings_preferences),
      setting(R.drawable.ic_ms_notifications, R.string.settings_notifications, Routes.NOTIFICATION_SETTINGS, first = true),
      setting(R.drawable.ic_ms_language, R.string.settings_language, Routes.LANGUAGE_SETTINGS, language),
      setting(R.drawable.ic_ms_storage, R.string.cache_title, Routes.CACHE, cache, last = true),
      heading(R.string.settings_other),
      setting(R.drawable.ic_ms_info, R.string.settings_about, Routes.ABOUT, version, first = true, last = true),
      column()
        .apply {
          this.setPadding(0, 24.dpi, 0, 16.dpi)
          this.put(logout)
        }
    )
  }
  val root = context.column()
    .apply {
      this.setBackgroundColor(palette.surfaceVariant)
      this.put(title)
      this.grow(list)
    }

  init {
    header.run {
      background = context.box(palette.surface, 20)
      minimumHeight = 96.dpi
    }
    list.setPadding(16.dpi, 12.dpi, 16.dpi, 12.dpi)
    list.showControls(controls)
  }

  fun render(state: ProfileUiState) {
    val user = state.profile
    warning.visibility = if (null == state.error) View.GONE else View.VISIBLE
    header.visibility = if (null == user && null != state.error) View.GONE else View.VISIBLE
    if (null != user) {
      if (null == profile.root.parent) {
        header.removeAllViews()
        header.addView(profile.root)
      }
      profile.render(user)
    } else if (0 == header.childCount && state.isLoading) {
      header.addView(context.loadingIndicator(), FrameLayout.LayoutParams(48.dpi, 48.dpi, Gravity.CENTER))
    }
  }

  fun translate(target: Context, tag: String, bytes: Long?) {
    title.refreshTranslations(target.resources)
    controls.forEach { it.refreshTranslations(target.resources) }
    language.text = target.getString(languageName(tag))
    cache.text = bytes?.let { Formatter.formatShortFileSize(target, it) }
  }

  fun close() {
    list.adapter = null
  }

  private fun detail() = context.label(size = 14, color = palette.onSurfaceVariant)
    .single()
    .apply {
      this.maxWidth = minOf(144.dpi, context.resources.displayMetrics.widthPixels / 3)
      this.gravity = Gravity.END
    }

  private fun heading(text: Int) = context.label(context.caption(text), 14, palette.primary)
    .apply {
      this.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
      this.setPaddingRelative(16.dpi, 20.dpi, 16.dpi, 8.dpi)
      ViewCompat.setAccessibilityHeading(this, true)
    }

  private fun icon(resource: Int, color: Int) = ImageView(context)
    .apply {
      this.setImageResource(resource)
      this.setColorFilter(color)
    }

  private fun setting(
    symbol: Int,
    text: Int,
    route: String,
    value: View? = null,
    first: Boolean = false,
    last: Boolean = false
  ) = setting(symbol, text, { navigate(route) }, value, first, last)

  private fun setting(
    symbol: Int,
    text: Int,
    onClick: () -> Unit,
    value: View? = null,
    first: Boolean = false,
    last: Boolean = false
  ) = with(context) {
    val top = if (first) 20.dpf else 0f
    val bottom = if (last) 20.dpf else 0f
    val shape = GradientDrawable()
      .apply {
        this.cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
        this.setColor(palette.surface)
      }
    val row = row()
      .apply {
        this.minimumHeight = 56.dpi
        this.isBaselineAligned = false
        this.press(radius = 0) { onClick() }
        this.setPaddingRelative(16.dpi, 10.dpi, 12.dpi, 10.dpi)
        this.put(icon(symbol, palette.onSurfaceVariant), 24.dpi, 24.dpi)
        this.grow(label(caption(text), 16)
          .apply { this.setPaddingRelative(16.dpi, 0, 8.dpi, 0) })
        if (null != value) {
          this.put(value, WRAP_CONTENT)
        }
        this.put(icon(R.drawable.ic_ms_chevron_right, palette.onSurfaceVariant), 24.dpi, 24.dpi, gap = 4)
      }
    column()
      .apply {
        this.background = shape
        this.clipToOutline = true
        this.put(row)
        if (!last) {
          this.put(View(context)
            .apply { this.setBackgroundColor(palette.outlineVariant) }, height = 1.dpi)
            .layoutParams.let { params ->
              (params as android.widget.LinearLayout.LayoutParams).marginStart = 56.dpi
            }
        }
      }
  }
}
