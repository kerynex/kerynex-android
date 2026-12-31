package io.github.kerynex.android.modules.agents

import io.github.kerynex.android.core.AgentCommandData
import io.github.kerynex.android.core.AgentDelivery
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

internal object AgentInputs {
  fun values(text: String) = text.lineSequence()
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .toList()

  fun length(value: String) = value.codePointCount(0, value.length)

  fun commands(text: String): List<AgentCommandData>? {
    val lines = values(text)
    if (100 < lines.size) {
      return null
    }
    val names = mutableSetOf<String>()
    return lines.map { line ->
      val command = line.substringBefore(' ')
      val name = command.removePrefix("/")
      val description = line.substringAfter(' ', "")
        .trim()
      if (length(command) !in 1..32 || length(description) !in 1..256 ||
        name.isEmpty() || name.any { it.isWhitespace() || it.isISOControl() || '/' == it } || !names.add(name)
      ) {
        return null
      }
      AgentCommandData(command, description)
    }
  }

  fun validIP(value: String): Boolean {
    val address = value.substringBefore('/')
    val ipv6 = ':' in address
    if (ipv6) {
      // Only numeric literals may reach the address parser.
      if (!address.all { it in "0123456789ABCDEFabcdef:." }) {
        return false
      }
      try {
        if (InetAddress.getByName(address) !is Inet6Address) {
          return false
        }
      } catch (x: Throwable) {
        return false
      }
    } else {
      val octets = address.split('.')
      if (4 != octets.size || octets.any { part ->
          val number = part.toIntOrNull()
          null == number || number !in 0..255 || number.toString() != part
        }) {
        return false
      }
    }
    if ('/' !in value) {
      return true
    }
    val mask = value.substringAfter('/')
      .toIntOrNull() ?: return false
    return mask in 0..(if (ipv6) 128 else 32)
  }

  fun https(value: String, originOnly: Boolean = false): Boolean {
    if (2048 < value.length) {
      return false
    }
    return try {
      val uri = URI(value)
      "https".equals(uri.scheme, ignoreCase = true) && !uri.host.isNullOrBlank() &&
        null == uri.userInfo && (-1 == uri.port || uri.port in 1..65535) &&
        (!originOnly || (uri.path.isNullOrEmpty() && null == uri.query && null == uri.fragment))
    } catch (x: Throwable) {
      false
    }
  }

  // The server represents disabled delivery as WEBHOOK with the destination cleared.
  fun deliveryMatches(requested: AgentDelivery, actual: AgentDelivery) =
    requested == actual || (AgentDelivery.OFF == requested && AgentDelivery.WEBHOOK == actual)

  fun permissions(previous: Int, clipboard: Boolean, scan: Boolean) =
    (previous and 3.inv()) or (if (clipboard) 1 else 0) or (if (scan) 2 else 0)
}
