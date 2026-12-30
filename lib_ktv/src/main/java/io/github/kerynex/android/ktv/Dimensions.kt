package io.github.kerynex.android.ktv

import android.content.res.Resources
import kotlin.math.roundToInt

val Number.dpf: Float get() = toFloat() * Resources.getSystem().displayMetrics.density
val Number.dpi: Int get() = dpf.roundToInt()
