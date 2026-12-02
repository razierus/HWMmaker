package com.example

import com.example.engine.CssThemeParser
import com.example.engine.FormulaEvaluator
import com.example.engine.TabularCodec
import com.example.model.ColumnType
import com.example.model.ParsedCssTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Модульные JVM-тесты ключевых движков WHM Maker (формулы, CSS-парсер, табличный кодек). */
class WhmEngineUnitTest {

  @Test
  fun formulaEvaluator_evaluatesArithmeticConditionalsAndFunctions() {
    val row = mapOf("qty" to "4", "unit_price" to "125.5", "sku" to "tsd", "discount" to "")
    assertEquals("502", FormulaEvaluator.evaluate("{qty} * {unit_price}", row))
    assertEquals("602.4", FormulaEvaluator.evaluate("ROUND({qty} * {unit_price} * 1.2, 2)", row))
    assertEquals("МАЛО", FormulaEvaluator.evaluate("IF({qty} < 5, 'МАЛО', 'ОК')", row))
    assertEquals("TSD-4", FormulaEvaluator.evaluate("UPPER({sku}) || '-' || {qty}", row))
    assertEquals("0", FormulaEvaluator.evaluate("COALESCE({discount}, 0)", row))
    assertEquals("3", FormulaEvaluator.evaluate("LEN({sku})", row))
    assertEquals(listOf("qty", "unit_price"), FormulaEvaluator.extractDependencies("{qty} * {unit_price}"))
    assertTrue(FormulaEvaluator.evaluate("UUID()", row).length == 36)
  }

  @Test
  fun cssThemeParser_roundTripsColorsAndRadius() {
    val css = CssThemeParser.buildCss(
      ParsedCssTheme(
        formBackgroundHex = 0xFF102030,
        accentColorHex = 0xFF0D9488,
        borderRadiusDp = 18,
      )
    )
    val parsed = CssThemeParser.parse(css)
    assertEquals(0xFF102030, parsed.formBackgroundHex)
    assertEquals(0xFF0D9488, parsed.accentColorHex)
    assertEquals(18, parsed.borderRadiusDp)

    // Проверка сокращённых hex-цветов и rgb(...)
    val customParsed = CssThemeParser.parse(
      ".whm-form { background-color: #abc; accent-color: rgb(16, 185, 129); }"
    )
    assertEquals(0xFFAABBCC, customParsed.formBackgroundHex)
    assertEquals(0xFF10B981, customParsed.accentColorHex)
  }

  @Test
  fun tabularCodec_csvGoogleUrlAndHtmlRoundTrip() {
    val headers = listOf("id", "name", "qty")
    val rows = listOf(
      mapOf("id" to "550e8400-e29b-41d4-a716-446655440000", "name" to "Scanner, Pro", "qty" to "7"),
      mapOf("id" to "660e8400-e29b-41d4-a716-446655440001", "name" to "Label \"58x40\"", "qty" to "12"),
    )
    val csv = String(TabularCodec.exportCsv(headers, rows), Charsets.UTF_8)
    val parsedCsv = TabularCodec.parseCsv(csv)
    assertEquals(headers, parsedCsv.headers)
    assertEquals(2, parsedCsv.rows.size)
    assertEquals("Scanner, Pro", parsedCsv.rows[0]["name"])
    assertEquals("Label \"58x40\"", parsedCsv.rows[1]["name"])

    // Проверка автоопределения типов столбцов (UUID, TEXT, INTEGER)
    val inferred = parsedCsv.inferColumns()
    assertEquals(ColumnType.UUID, inferred[0].type)
    assertEquals(ColumnType.TEXT, inferred[1].type)
    assertEquals(ColumnType.INTEGER, inferred[2].type)

    val html = String(TabularCodec.exportGoogleDocsHtml("Test", headers, rows), Charsets.UTF_8)
    val parsedHtml = TabularCodec.parseGoogleDocsHtmlTable(html)
    assertEquals(2, parsedHtml.rows.size)
    assertEquals("7", parsedHtml.rows[0]["qty"])

    assertEquals(
      "https://docs.google.com/spreadsheets/d/abc123/export?format=csv&gid=42",
      TabularCodec.buildGoogleSheetsExportCsvUrl("https://docs.google.com/spreadsheets/d/abc123/edit#gid=42"),
    )
  }
}
