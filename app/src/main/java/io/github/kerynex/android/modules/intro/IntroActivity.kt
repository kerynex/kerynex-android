package io.github.kerynex.android.modules.intro

import android.animation.ValueAnimator
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.Space
import androidx.viewpager2.widget.ViewPager2
import io.github.kerynex.android.R
import io.github.kerynex.android.base.BaseActivity
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*
import kotlin.math.abs

internal class IntroActivity(private val initialPage: Int = 0) : BaseActivity(Routes.INTRO) {
  private lateinit var pager: ViewPager2
  private lateinit var art: IntroArtwork
  private lateinit var startButton: ProgressButton
  private val dots = mutableListOf<View>()
  private val last = IntroPage.entries.lastIndex
  val selectedPage get() = pager.currentItem

  private val scroll = object : ViewPager2.OnPageChangeCallback() {
    override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {
      render(position + positionOffset)
    }

    override fun onPageScrollStateChanged(state: Int) {
      if (ViewPager2.SCROLL_STATE_IDLE == state) {
        render(selectedPage.toFloat())
      }
    }
  }

  override fun onCreateView(): View = with(host) {
    art = IntroArtwork(host)
    pager = ViewPager2(host)
    pager.adapter = IntroAdapter()
    pager.setCurrentItem(initialPage.coerceIn(0, last), false)
    val stage = FrameLayout(host)
      .apply {
        this.addView(introLayout(art, Space(host)), MATCH_PARENT, MATCH_PARENT)
        this.addView(pager, MATCH_PARENT, MATCH_PARENT)
      }
    val steps = row()
    IntroPage.entries.forEachIndexed { index, page ->
      val dot = View(host)
        .apply { this.background = box(colors.primary, 4) }
      dots.add(dot)
      steps.put(FrameLayout(host)
        .apply {
          this.contentDescription = getString(page.title)
          this.setTag(R.id.localized_description, page.title)
          this.press(radius = 20) {
            if (!startButton.loading) {
              pager.setCurrentItem(index, ValueAnimator.areAnimatorsEnabled())
            }
          }
          this.addView(dot, FrameLayout.LayoutParams(8.dpi, 8.dpi, Gravity.CENTER))
        }, 36.dpi, 48.dpi)
    }
    startButton = progressButton(R.string.intro_start) {
      if (last == selectedPage && ViewPager2.SCROLL_STATE_IDLE == pager.scrollState && !startButton.loading) {
        startButton.loading = true
        pager.isUserInputEnabled = false
        finishIntro(this@IntroActivity)
      }
    }
    pager.registerOnPageChangeCallback(scroll)
    render(selectedPage.toFloat())
    column().apply {
      this.gravity = Gravity.CENTER_HORIZONTAL
      this.setPadding(0, 0, 0, 32.dpi)
      this.grow(stage)
      this.put(steps, width = WRAP_CONTENT)
      this.put(startButton, minOf(340.dpi, resources.configuration.screenWidthDp.dpi - 48.dpi), gap = 8)
    }
  }

  private fun render(position: Float) {
    art.position = position
    dots.forEachIndexed { index, dot ->
      val weight = (1f - abs(position - index)).coerceAtLeast(0f)
      dot.run {
        alpha = .22f + .78f * weight
        scaleX = 1f + .5f * weight
        scaleY = scaleX
        (parent as View).isSelected = index == selectedPage
      }
    }
    val reveal = (position - last + 1f).coerceIn(0f, 1f)
    startButton.run {
      visibility = if (0f < reveal) View.VISIBLE else View.INVISIBLE
      isEnabled = 1f == reveal
      alpha = reveal
      translationY = 12.dpf * (1f - reveal)
    }
  }

  override fun interceptBack(): Boolean {
    if (startButton.loading) {
      return true
    }
    if (0 == selectedPage) {
      return false
    }
    pager.setCurrentItem(selectedPage - 1, ValueAnimator.areAnimatorsEnabled())
    return true
  }

  override fun onDestroy() {
    pager.unregisterOnPageChangeCallback(scroll)
    pager.adapter = null
    super.onDestroy()
  }
}
