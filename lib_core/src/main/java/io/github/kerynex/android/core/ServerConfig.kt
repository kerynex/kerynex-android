package io.github.kerynex.android.core

data class ServerConfigData(
  val apiBaseURL: String,
  val wsURL: String,
  val defaultApiBaseURL: String,
  val defaultWsURL: String,
  val isCustom: Boolean
)
