package io.github.kerynex.android.modules.login

internal fun validResetPassword(value: String): Boolean =
  value.codePointCount(0, value.length) >= 8 && value.toByteArray().size <= 72 &&
    value.any(Char::isUpperCase) && value.any(Char::isLowerCase) && value.any(Char::isDigit)

internal fun isValidPhoneIdentity(value: String): Boolean =
  value.length in 6..20 && value.all(Char::isDigit)

internal fun isValidEmailIdentity(value: String): Boolean {
  val trimmed = value.trim()
  if (trimmed.length !in 5..128 || trimmed.any(Char::isWhitespace)) {
    return false
  }
  val at = trimmed.indexOf('@')
  return 0 < at && at == trimmed.lastIndexOf('@') && at < trimmed.lastIndex - 2 &&
    trimmed.substring(at + 1)
      .contains('.')
}

internal fun maskLoginDestination(value: String, useEmail: Boolean): String {
  if (useEmail) {
    val trimmed = value.trim()
    val at = trimmed.indexOf('@')
    if (0 >= at) {
      return trimmed
    }
    val visible = trimmed.substring(0, at)
      .take(2)
    return "$visible***${trimmed.substring(at)}"
  }
  if (7 >= value.length) {
    return value
  }
  return "${value.take(3)} •••• ${value.takeLast(4)}"
}
