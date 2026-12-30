package io.github.kerynex.android.client

import io.github.kerynex.android.core.callNative
import org.json.JSONObject

internal enum class SyncSequenceDecision {
  IGNORE,
  APPLY,
  FETCH_GAP
}

internal inline fun applySequencedUpdate(
  currentSn: Int,
  incomingSn: Int,
  allowGap: Boolean,
  apply: () -> Unit,
  commitSn: (Int) -> Unit
): SyncSequenceDecision {
  val input = JSONObject()
    .put("op", "sequence")
    .put("current", currentSn)
    .put("incoming", incomingSn)
    .put("gap", allowGap)
  val result = callNative(input)
  val decision = SyncSequenceDecision.valueOf(result.getString("decision"))
  if (decision == SyncSequenceDecision.APPLY) {
    apply()
    commitSn(incomingSn)
  }
  return decision
}
