package io.github.kerynex.android.widgets

import io.github.kerynex.android.core.ContactData

internal fun ContactData.displayName() = alias?.takeIf(String::isNotBlank) ?: nickname.ifBlank { username.ifBlank { "#$userId" } }

internal fun String.asHandle(): String {
  val username = trim().trimStart('@')
  return if (username.isBlank()) "" else "@$username"
}
