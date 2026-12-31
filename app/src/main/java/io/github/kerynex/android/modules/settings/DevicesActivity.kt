package io.github.kerynex.android.modules.settings

import android.animation.ValueAnimator
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.core.animation.doOnEnd
import androidx.core.view.isVisible
import io.github.kerynex.android.R
import io.github.kerynex.android.base.BaseActivity
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.core.DeviceData
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*

internal class DevicesActivity : BaseActivity(Routes.DEVICES) {
  private var reveal: ValueAnimator? = null

  override fun onCreateView(): View = with(host) {
    val presenter = own(providers.devices.get())
    val progress = loadingIndicator()
    val rows = RowsAdapter()
    val list = items()
      .apply {
        this.adapter = rows
        this.visibility = View.INVISIBLE
      }
    val retry = row()
      .apply {
        this.isVisible = false
        this.pad(16, 6)
        this.grow(label(caption(R.string.devices_failed), 14, colors.error))
        this.put(action(caption(R.string.retry), click = presenter::loadDevices))
      }
    watch(presenter.uiState) { state ->
      retry.isVisible = state.failed && state.devices.isNotEmpty()
      if (state.showProgress) {
        reveal?.end()
        list.visibility = View.INVISIBLE
        progress.isVisible = true
        return@watch
      }
      // A null list makes the first result after an empty/error state commit synchronously.
      if (state.devices.isEmpty()) {
        list.emptyState(
          R.drawable.ic_ms_devices,
          if (state.failed) R.string.devices_failed else R.string.devices_empty,
          detail = if (state.failed) R.string.retry else 0,
          action = presenter::loadDevices
        )
        rows.submitList(null)
      } else {
        rows.submitList(state.devices.map { device -> deviceRow(device, state, presenter) })
      }
      if (!list.isVisible) {
        revealList(progress, list)
      }
    }
    column()
      .apply {
        this.put(top(caption(R.string.devices_title), ::back))
        this.put(retry)
        this.grow(FrameLayout(host)
          .apply {
            this.addView(progress, FrameLayout.LayoutParams(40.dpi, 40.dpi, Gravity.CENTER))
            this.addView(list, MATCH_PARENT, MATCH_PARENT)
          })
        this.put(host.column()
          .apply {
            this.pad(20, 12)
            this.put(logoutButton(allDevices = true))
          })
      }
  }

  private fun deviceRow(device: DeviceData, state: DevicesUiState, presenter: DevicesPresenter): ListRow {
    val removing = state.removingSession == device.sessionId
    val enabled = state.canRemove(device)
    return ListRow(device.sessionId, Triple(device, removing, enabled)) {
      with(host) {
        val name = device.deviceName.ifBlank { device.deviceModel }
        val end = when {
          device.isCurrent -> label(caption(R.string.devices_current), 14, colors.primary)
          removing         -> FrameLayout(host)
            .apply { this.addView(loadingIndicator(), 24.dpi, 24.dpi) }
          else             -> action(caption(R.string.devices_remove_action)) {
            if (presenter.uiState.value.canRemove(device)) {
              confirm(R.string.devices_remove_title, getString(R.string.devices_remove_message, name)) { presenter.removeDevice(device) }
            }
          }
            .apply { this.isEnabled = enabled }
        }
        val version = getString(R.string.details_pair, device.osVersion, device.appVersion)
        column()
          .apply {
            this.put(entry(name, version, suffix = end))
            if (device.loginIP.isNotBlank()) {
              this.put(label(getString(R.string.device_login_ip, device.loginIP), 14, colors.onSurfaceVariant)
                .apply { this.setPaddingRelative(16.dpi, 0, 16.dpi, 12.dpi) })
            }
          }
      }
    }
  }

  private fun revealList(progress: View, list: View) {
    list.isVisible = true
    if (!list.isLaidOut || !list.isShown || !ValueAnimator.areAnimatorsEnabled()) {
      progress.isVisible = false
      return
    }
    list.alpha = 0f
    reveal = ValueAnimator.ofFloat(0f, 1f)
      .apply {
        this.duration = 160L
        this.addUpdateListener {
          val fraction = it.animatedValue as Float
          progress.alpha = 1f - fraction
          list.alpha = fraction
        }
        this.doOnEnd {
          progress.isVisible = false
          progress.alpha = 1f
          list.alpha = 1f
          this@DevicesActivity.reveal = null
        }
        this.start()
      }
  }

  override fun onStop() {
    reveal?.end()
    super.onStop()
  }
}
