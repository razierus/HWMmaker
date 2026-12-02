package com.example.engine

import com.example.model.ParsedCssTheme

/**
 * Парсер и генератор CSS-схем оформления форм и HTML-отчётов WHM Maker.
 * Поддерживает классы `.whm-form`, `.whm-card`, `.whm-field`, `.whm-label`, `.whm-input`, `.whm-button`.
 */
object CssThemeParser {

  private val ruleBlockRegex = Regex("([^{]+)\\{([^}]*)\\}")
  private val declRegex = Regex("([a-zA-Z-]+)\\s*:\\s*([^;]+)")

  /** Разбирает CSS-текст в структуру [ParsedCssTheme] с безопасными ограничениями отступов и радиусов. */
  fun parse(css: String): ParsedCssTheme {
    var theme = ParsedCssTheme()
    val cleanCss = css.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")

    for (match in ruleBlockRegex.findAll(cleanCss)) {
      val selector = match.groupValues[1].trim().lowercase()
      val body = match.groupValues[2]
      val props = mutableMapOf<String, String>()
      for (decl in declRegex.findAll(body)) {
        props[decl.groupValues[1].trim().lowercase()] = decl.groupValues[2].trim()
      }

      when {
        selector.contains(".whm-form") || selector == ":root" || selector == "body" -> {
          props["background-color"]?.let { parseColorHex(it)?.let { c -> theme = theme.copy(formBackgroundHex = c) } }
          props["background"]?.let { parseColorHex(it)?.let { c -> theme = theme.copy(formBackgroundHex = c) } }
          props["color"]?.let { parseColorHex(it)?.let { c -> theme = theme.copy(textColorHex = c) } }
          props["padding"]?.let { parsePx(it)?.let { p -> theme = theme.copy(paddingDp = p.coerceIn(4, 36)) } }
          props["gap"]?.let { parsePx(it)?.let { g -> theme = theme.copy(gapDp = g.coerceIn(4, 28)) } }
          props["accent-color"]?.let { parseColorHex(it)?.let { c -> theme = theme.copy(accentColorHex = c) } }
        }
        selector.contains(".whm-card") || selector.contains(".whm-field") -> {
          props["background-color"]?.let { parseColorHex(it)?.let { c -> theme = theme.copy(cardBackgroundHex = c) } }
          props["border-color"]?.let { parseColorHex(it)?.let { c -> theme = theme.copy(borderColorHex = c) } }
          props["border-radius"]?.let { parsePx(it)?.let { r -> theme = theme.copy(borderRadiusDp = r.coerceIn(0, 32)) } }
          props["border-width"]?.let { parsePx(it)?.let { w -> theme = theme.copy(borderWidthDp = w.coerceIn(0, 6)) } }
        }
        selector.contains(".whm-label") -> {
          props["color"]?.let { parseColorHex(it)?.let { c -> theme = theme.copy(labelColorHex = c) } }
          props["font-size"]?.let { parsePx(it)?.let { s -> theme = theme.copy(fontSizeSp = s.coerceIn(11, 24)) } }
          props["font-weight"]?.let {
            theme = theme.copy(headerBold = it.contains("bold", true) || (it.toIntOrNull() ?: 400) >= 600)
          }
        }
        selector.contains(".whm-input") -> {
          props["background-color"]?.let { parseColorHex(it)?.let { c -> theme = theme.copy(inputBackgroundHex = c) } }
          props["border-color"]?.let { parseColorHex(it)?.let { c -> theme = theme.copy(borderColorHex = c) } }
          props["color"]?.let { parseColorHex(it)?.let { c -> theme = theme.copy(textColorHex = c) } }
        }
        selector.contains(".whm-button") -> {
          props["background-color"]?.let { parseColorHex(it)?.let { c -> theme = theme.copy(accentColorHex = c) } }
          props["color"]?.let { parseColorHex(it)?.let { c -> theme = theme.copy(buttonTextColorHex = c) } }
        }
      }
    }
    return theme
  }

  /** Формирует читаемый CSS-код по параметрам [ParsedCssTheme]. */
  fun buildCss(theme: ParsedCssTheme): String {
    fun hex(v: Long) = String.format("#%06X", v and 0xFFFFFF)
    return """
      /* WHM Maker Form & Report CSS Schema */
      .whm-form {
        background-color: ${hex(theme.formBackgroundHex)};
        color: ${hex(theme.textColorHex)};
        padding: ${theme.paddingDp}px;
        gap: ${theme.gapDp}px;
        accent-color: ${hex(theme.accentColorHex)};
      }
      .whm-card {
        background-color: ${hex(theme.cardBackgroundHex)};
        border-color: ${hex(theme.borderColorHex)};
        border-width: ${theme.borderWidthDp}px;
        border-radius: ${theme.borderRadiusDp}px;
      }
      .whm-label {
        color: ${hex(theme.labelColorHex)};
        font-size: ${theme.fontSizeSp}px;
        font-weight: ${if (theme.headerBold) "700" else "500"};
      }
      .whm-input {
        background-color: ${hex(theme.inputBackgroundHex)};
        border-color: ${hex(theme.borderColorHex)};
        color: ${hex(theme.textColorHex)};
      }
      .whm-button {
        background-color: ${hex(theme.accentColorHex)};
        color: ${hex(theme.buttonTextColorHex)};
        border-radius: ${theme.borderRadiusDp}px;
      }
    """.trimIndent()
  }

  private fun parsePx(raw: String): Int? =
    Regex("-?\\d+").find(raw)?.value?.toIntOrNull()

  private fun parseColorHex(raw: String): Long? {
    val s = raw.trim().lowercase()
    if (s.startsWith("#")) {
      val hex = s.removePrefix("#")
      return when (hex.length) {
        3 -> {
          val expanded = hex.map { "$it$it" }.joinToString("")
          ("FF$expanded").toLongOrNull(16)
        }
        6 -> ("FF$hex").toLongOrNull(16)
        8 -> hex.toLongOrNull(16)
        else -> null
      }
    }
    val rgbMatch = Regex("rgb\\((\\d+),\\s*(\\d+),\\s*(\\d+)\\)").find(s)
    if (rgbMatch != null) {
      val r = rgbMatch.groupValues[1].toInt().coerceIn(0, 255)
      val g = rgbMatch.groupValues[2].toInt().coerceIn(0, 255)
      val b = rgbMatch.groupValues[3].toInt().coerceIn(0, 255)
      return (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }
    return when (s) {
      "white" -> 0xFFFFFFFF
      "black" -> 0xFF000000
      "slate" -> 0xFF0F172A
      "blue" -> 0xFF2563EB
      "teal" -> 0xFF0D9488
      else -> null
    }
  }
}
