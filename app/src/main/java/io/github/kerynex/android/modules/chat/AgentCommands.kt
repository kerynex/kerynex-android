package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.AgentCommandData

internal fun commandQuery(value: TextFieldValue): String? = value.text
  .takeIf { it.startsWith('/') && it.none(Char::isWhitespace) && value.selection.end == it.length }
  ?.removePrefix("/")

internal fun filteredAgentCommands(commands: List<AgentCommandData>, query: String): List<AgentCommandData> =
  commands.mapNotNull { item ->
    val name = item.command.trim()
      .removePrefix("/")
    if (name.isBlank() || name.any { it.isWhitespace() || '/' == it || it.isISOControl() }) {
      null
    } else {
      item.copy(command = "/$name")
    }
  }
    .distinctBy { it.command }
    .filter {
      it.command.contains(query, ignoreCase = true) || it.description.contains(query, ignoreCase = true)
    }

internal fun insertAgentCommand(value: TextFieldValue, command: String): TextFieldValue {
  val suffix = if (value.text.startsWith('/')) {
    value.text.dropWhile { !it.isWhitespace() }
      .trimStart()
  } else value.text
  val prefix = "$command "
  return TextFieldValue(prefix + suffix, TextRange(prefix.length))
}
