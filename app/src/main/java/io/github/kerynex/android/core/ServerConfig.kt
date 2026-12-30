package io.github.kerynex.android.core

data class ServerConfigData(
    val apiBaseUrl: String,
    val wsUrl: String,
    val defaultApiBaseUrl: String,
    val defaultWsUrl: String,
    val isCustom: Boolean
)
