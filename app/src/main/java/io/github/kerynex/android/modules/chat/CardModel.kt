package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.ktv.dpi
import android.content.Context
import android.net.Uri
import android.text.InputType
import android.view.View
import android.widget.*
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import org.json.JSONArray
import org.json.JSONObject

internal class CardModel(val source: String) {
  private val card = parseCard(source).card
  private val state = card?.let(::CardRenderState)

  fun view(
    context: Context,
    fallback: String,
    resolve: (String) -> String?,
    play: (String, Boolean) -> Unit,
    mini: (Int, String) -> Unit,
    submit: (String, String) -> Unit
  ): View {
    if (null == card || null == state || !isSupportedCard(card)) {
      return context.label(card?.optString("fallbackText")
        .orEmpty()
        .ifBlank { fallback.ifBlank { context.getString(R.string.card_invalid) } })
    }
    return CardRenderer(context, card, state, resolve, play, mini, submit)
      .render()
  }
}

private class CardRenderer(
  private val context: Context,
  private val card: JSONObject,
  private val state: CardRenderState,
  private val resolve: (String) -> String?,
  private val play: (String, Boolean) -> Unit,
  private val mini: (Int, String) -> Unit,
  private val submit: (String, String) -> Unit
) {
  private val root = context.column()

  fun render(): View {
    root.removeAllViews()
    root.minimumWidth = 220.dpi
    content(root, card)
    return root
  }

  private fun content(parent: LinearLayout, json: JSONObject) {
    children(parent, json.optJSONArray("body"))
    buttons(parent, json.optJSONArray("actions"))
  }

  private fun execute(action: JSONObject) {
    executeLocalAction(action, state, submit, { url ->
      if (isAllowedCardActionURL(url)) {
        context.openLink(url)
      }
    }, mini)
    render()
  }

  private fun buttons(parent: LinearLayout, actions: JSONArray?) {
    actions?.objects { action ->
      parent.put(context.action(action.optString("title"), "positive" == action.optString("style")) { execute(action) }, gap = 6)
        .isEnabled = action.optBoolean("isEnabled", true)
      if (state.isShowCardVisible(action)) {
        action.optJSONObject("card")
          ?.let { content(parent, it) }
      }
    }
  }

  private fun link(reference: String): String? {
    if (reference.startsWith("kerynex-file://")) {
      return resolve(reference.removePrefix("kerynex-file://")
        .substringBefore('/')
        .substringBefore('?'))
    }
    return reference.takeIf { it.startsWith("data:image/") || "https" == Uri.parse(it).scheme }
  }

  private fun children(parent: LinearLayout, elements: JSONArray?) {
    elements?.objects { item ->
      if (state.isVisible(item)) {
        val view = element(item)
        parent.put(view, gap = if ("none" == item.optString("spacing")) 0 else 6)
        item.optJSONObject("selectAction")
          ?.let { action -> view.setOnClickListener { execute(action) } }
      }
    }
  }

  private fun element(item: JSONObject): View = with(context) {
    val type = item.optString("type")
    when (type) {
      "TextBlock", "TextRun"             -> label(item.optString("text"), when (item.optString("size")) {
        "large"      -> 20
        "extraLarge" -> 24
        "small"      -> 12
        else         -> 16
      }, if (item.optBoolean("isSubtle")) colors.secondary else colors.onSurface, "bolder" == item.optString("weight"))
      "RichTextBlock"                    -> {
        val inlines = item.optJSONArray("inlines") ?: JSONArray()
        label((0 until inlines.length()).joinToString("") { inlines.optJSONObject(it)
          ?.optString("text") ?: inlines.optString(it) })
      }
      "Image"                            -> ImageView(context)
        .apply {
          this.adjustViewBounds = true
          this.maxHeight = 280.dpi
          this.contentDescription = item.optString("altText")
          this.loadCached(link(item.optString("url")))
        }
      "Media"                            -> action(getString(R.string.card_media_action, item.optString("altText"))) {
        val source = item.optJSONArray("sources")
          ?.optJSONObject(0) ?: return@action
        val url = link(source.optString("url")) ?: return@action
        val audio = source.optString("mimeType")
          .startsWith("audio/", ignoreCase = true)
        play(url, !audio)
      }
      "ImageSet"                         -> column()
        .apply { children(this, item.optJSONArray("images")) }
      "ColumnSet", "TableRow"            -> row()
        .apply {
          val cells = item.optJSONArray(if ("ColumnSet" == type) "columns" else "cells")
          cells?.objects { cell -> this.grow(element(cell)) }
        }
      "Table"                            -> column()
        .apply { children(this, item.optJSONArray("rows")) }
      "Column", "TableCell", "Container" -> column()
        .apply { children(this, item.optJSONArray("items")) }
      "ActionSet"                        -> column()
        .apply { buttons(this, item.optJSONArray("actions")) }
      "FactSet"                          -> column()
        .apply {
          item.optJSONArray("facts")
            ?.objects { fact ->
              this.put(row()
                .apply {
                  this.grow(label(fact.optString("title"), bold = true))
                  this.grow(label(fact.optString("value")))
                })
            }
        }
      else                               -> if (type.startsWith("Input.")) input(item) else item.optJSONObject("fallback")
        ?.let(::element) ?: label("")
    }
  }

  private fun input(item: JSONObject): View = with(context) {
    val key = state.key(item)
    val text = state.values[key].orEmpty()
    val type = item.optString("type")
    column()
      .apply {
        if (item.optString("label")
          .isNotBlank()) {
          this.put(label(item.optString("label")))
        }
        when (type) {
          "Input.Toggle"    -> this.put(CheckBox(context)
            .apply {
              this.textSize = 16f
              this.text = item.optString("title")
              this.isChecked = text == item.optString("valueOn", "true")
              this.setOnCheckedChangeListener { _, checked ->
                state.values[key] = if (checked) item.optString("valueOn", "true") else item.optString("valueOff", "false")
              }
            })
          "Input.ChoiceSet" -> {
            val selected = text.split(",")
              .filter(String::isNotEmpty)
              .toMutableSet()
            val multiple = item.optBoolean("isMultiSelect")
            val group = this.put(RadioGroup(context))
            item.optJSONArray("choices")
              ?.objects { choice ->
                val option = choice.optString("value")
                val button: CompoundButton = if (multiple) CheckBox(context) else RadioButton(context)
                button.textSize = 16f
                button.text = choice.optString("title")
                button.isChecked = option in selected
                button.setOnCheckedChangeListener { _, checked ->
                  if (!multiple && checked) {
                    selected.clear()
                  }
                  if (checked) {
                    selected.add(option)
                  } else {
                    selected.remove(option)
                  }
                  state.values[key] = selected.joinToString(",")
                }
                group.addView(button)
              }
          }
          else              -> {
            val kind = when (type) {
              "Input.Number" -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
              "Input.Date"   -> InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_DATE
              "Input.Time"   -> InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME
              else           -> InputType.TYPE_CLASS_TEXT
            }
            this.put(field(R.string.chat_placeholder, kind)
              .apply {
                this.hint = item.optString("placeholder")
                this.isSingleLine = !item.optBoolean("isMultiline")
                this.setText(text)
                this.doAfterTextChanged { state.values[key] = it.toString() }
              })
            item.optJSONObject("inlineAction")
              ?.let { buttons(this, JSONArray()
                .put(it)) }
          }
        }
        state.errors[key]?.let { this.put(label(it, 12, colors.error)) }
      }
  }

  private fun JSONArray.objects(block: (JSONObject) -> Unit) {
    for (index in 0 until length()) {
      optJSONObject(index)
        ?.let(block)
    }
  }
}

private const val SUPPORTED_CARD_MAJOR = 1
private const val SUPPORTED_CARD_MINOR = 5

private data class ParsedCard(val card: JSONObject?)

private fun parseCard(json: String): ParsedCard = ParsedCard(
  card = runCatching { JSONObject(json) }
    .getOrNull()
    ?.takeIf { it.optString("type") == "AdaptiveCard" }
)

private fun isSupportedCard(card: JSONObject): Boolean {
  val version = card.optString("version", "1.0")
    .split('.')
  val major = version.getOrNull(0)
    ?.toIntOrNull() ?: return false
  val minor = version.getOrNull(1)
    ?.toIntOrNull() ?: 0
  return major < SUPPORTED_CARD_MAJOR ||
    (major == SUPPORTED_CARD_MAJOR && minor <= SUPPORTED_CARD_MINOR)
}

private class CardRenderState(root: JSONObject) {
  val values = mutableMapOf<String, String>()
  val errors = mutableMapOf<String, String>()
  private val inputSpecs = linkedMapOf<String, JSONObject>()
  private val visibility = mutableMapOf<String, Boolean>()
  private val showCards = mutableMapOf<String, Boolean>()

  init {
    scanCard(root)
  }

  fun key(element: JSONObject): String = element.optString("id")
    .takeIf { it.isNotBlank() }
    ?: "anonymous-${System.identityHashCode(element)}"

  fun isVisible(element: JSONObject): Boolean = visibility[key(element)]
    ?: element.optBoolean("isVisible", true)

  fun isShowCardVisible(action: JSONObject): Boolean = showCards[key(action)] == true

  fun toggleShowCard(action: JSONObject) {
    val key = key(action)
    showCards[key] = showCards[key] != true
  }

  fun toggleVisibility(targets: JSONArray) {
    for (index in 0 until targets.length()) {
      when (val target = targets.opt(index)) {
        is String     -> visibility[target] = visibility[target] != true
        is JSONObject -> {
          val id = target.optString("elementId")
          if (id.isBlank()) {
            continue
          }
          visibility[id] = if (target.has("isVisible")) {
            target.optBoolean("isVisible")
          } else {
            visibility[id] != true
          }
        }
      }
    }
  }

  fun buildSubmitPayload(action: JSONObject, includeInputs: Boolean): JSONObject? {
    if (includeInputs && !validateInputs()) return null
    val data = action.opt("data")
    val payload = if (data is JSONObject) {
      JSONObject(data.toString())
    } else if (data is String) {
      runCatching { JSONObject(data) }
        .getOrElse {
          JSONObject()
            .put("data", data)
        }
    } else if (null == data || JSONObject.NULL == data) {
      JSONObject()
    } else {
      JSONObject()
        .put("data", data)
    }
    if (includeInputs) {
      inputSpecs.forEach { (key, spec) ->
        val id = spec.optString("id")
        if (id.isNotBlank()) {
          payload.put(id, values[key].orEmpty())
        }
      }
    }
    return payload
  }

  private fun validateInputs(): Boolean {
    errors.clear()
    inputSpecs.forEach { (key, spec) ->
      val value = values[key].orEmpty()
      val error = when {
        spec.optBoolean("isRequired") && value.isBlank()               -> requiredMessage(spec)
        spec.optString("type") == "Input.Text" &&
          spec.optInt("maxLength", 0) > 0 && value.length > spec.optInt("maxLength") ->
          spec.optString("errorMessage")
            .ifBlank { "Maximum length exceeded" }
        spec.optString("type") == "Input.Text" && spec.optString("regex")
          .isNotBlank() &&
          !runCatching { Regex(spec.optString("regex"))
            .matches(value) }
            .getOrDefault(false) ->
          spec.optString("errorMessage")
            .ifBlank { "Invalid value" }
        spec.optString("type") == "Input.Number" && value.isNotBlank() -> validateNumber(spec, value)
        else                                                           -> null
      }
      if (null != error) {
        errors[key] = error
      }
    }
    return errors.isEmpty()
  }

  private fun validateNumber(spec: JSONObject, value: String): String? {
    val number = value.toDoubleOrNull()
      ?: return spec.optString("errorMessage")
        .ifBlank { "Enter a valid number" }
    val belowMin = spec.has("min") && number < spec.optDouble("min")
    val aboveMax = spec.has("max") && number > spec.optDouble("max")
    return if (belowMin || aboveMax) {
      spec.optString("errorMessage")
        .ifBlank { "Number is outside the allowed range" }
    } else null
  }

  private fun requiredMessage(spec: JSONObject): String =
    spec.optString("errorMessage")
      .ifBlank { "This field is required" }

  private fun scanCard(card: JSONObject) {
    scanElements(card.optJSONArray("body"))
    scanActions(card.optJSONArray("actions"))
  }

  private fun scanElements(elements: JSONArray?) {
    if (null == elements) {
      return
    }
    for (index in 0 until elements.length()) {
      val element = elements.optJSONObject(index) ?: continue
      element.optString("id")
        .takeIf { it.isNotBlank() }
        ?.let {
          visibility[it] = element.optBoolean("isVisible", true)
        }
      if (element.optString("type")
        .startsWith("Input.")) {
        registerInput(element)
      }
      scanElements(element.optJSONArray("items"))
      scanElements(element.optJSONArray("columns"))
      scanElements(element.optJSONArray("images"))
      scanActions(element.optJSONArray("actions"))
      val rows = element.optJSONArray("rows")
      if (null != rows) {
        for (rowIndex in 0 until rows.length()) {
          val cells = rows.optJSONObject(rowIndex)
            ?.optJSONArray("cells") ?: continue
          for (cellIndex in 0 until cells.length()) {
            scanElements(cells.optJSONObject(cellIndex)
              ?.optJSONArray("items"))
          }
        }
      }
    }
  }

  private fun scanActions(actions: JSONArray?) {
    if (null == actions) {
      return
    }
    for (index in 0 until actions.length()) {
      val action = actions.optJSONObject(index) ?: continue
      action.optJSONObject("card")
        ?.let(::scanCard)
    }
  }

  private fun registerInput(input: JSONObject) {
    val key = key(input)
    inputSpecs[key] = input
    values[key] = when (input.optString("type")) {
      "Input.Toggle" -> input.optString("value")
        .ifBlank { input.optString("valueOff", "false") }
      else           -> input.optString("value")
    }
  }
}

private fun executeLocalAction(
  action: JSONObject,
  state: CardRenderState,
  onAction: (String, String) -> Unit,
  onOpenURL: (String) -> Unit,
  onOpenMiniApp: ((Int, String) -> Unit)?
) {
  when (action.optString("type")) {
    "Action.OpenUrl"                  -> onOpenURL(action.optString("url"))
    "Action.ShowCard"                 -> state.toggleShowCard(action)
    "Action.ToggleVisibility"         -> state.toggleVisibility(action.optJSONArray("targetElements") ?: JSONArray())
    "Action.OpenMiniApp"              -> {
      val data = action.optJSONObject("data")
      val agentUserId = action.optInt("agent_user_id")
        .takeIf { 0 < it }
        ?: data?.optInt("agent_user_id")
          ?.takeIf { 0 < it }
        ?: 0
      val startParam = action.optString("start_param")
        .ifBlank { data?.optString("start_param")
          .orEmpty() }
      onOpenMiniApp?.invoke(agentUserId, startParam)
    }
    "Action.Submit", "Action.Execute" -> {
      val includeInputs = action.optString("associatedInputs", "auto") != "none"
      val payload = state.buildSubmitPayload(action, includeInputs) ?: return
      val verb = action.optString("verb")
        .ifBlank { action.optString("id") }
        .ifBlank { payload.optString("verb") }
      if (verb == "open_mini_app" && null != onOpenMiniApp) {
        onOpenMiniApp(payload.optInt("agent_user_id"), payload.optString("start_param"))
      } else {
        onAction(verb, payload.toString())
      }
    }
  }
}

private fun isAllowedCardActionURL(value: String): Boolean {
  if (value.isBlank()) {
    return false
  }
  val scheme = runCatching { Uri.parse(value).scheme
    ?.lowercase() }
    .getOrNull()
  return scheme in setOf("https", "http", "mailto", "tel", "kerynex")
}
