package com.example.engine

import android.util.Xml
import com.example.model.ColumnSpec
import com.example.model.ColumnType
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Табличный набор данных с заголовками и строками, полученный при импорте или подготовленный к экспорту. */
data class TabularDataset(
  val headers: List<String>,
  val rows: List<Map<String, String>>,
) {
  /** Автоматически определяет типы столбцов (UUID, BARCODE, INTEGER, REAL, BOOLEAN, TEXT) по первым 25 строкам. */
  fun inferColumns(): List<ColumnSpec> {
    return headers.mapIndexed { idx, header ->
      val sampleValues = rows.mapNotNull { it[header]?.takeIf { v -> v.isNotBlank() } }.take(25)
      val uuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
      val inferredType = when {
        header.equals("uuid", true) || (sampleValues.isNotEmpty() && sampleValues.all { uuidRegex.matches(it) }) -> ColumnType.UUID
        header.contains("barcode", true) || header.contains("qr", true) -> ColumnType.BARCODE
        sampleValues.isNotEmpty() && sampleValues.all { it.toLongOrNull() != null } -> ColumnType.INTEGER
        sampleValues.isNotEmpty() && sampleValues.all { it.replace(',', '.').toDoubleOrNull() != null } -> ColumnType.REAL
        sampleValues.isNotEmpty() && sampleValues.all { it.equals("true", true) || it.equals("false", true) } -> ColumnType.BOOLEAN
        else -> ColumnType.TEXT
      }
      ColumnSpec(
        name = header,
        type = inferredType,
        isPrimaryKey = idx == 0 && (header.equals("id", true) || inferredType == ColumnType.UUID),
        autoGenerateUuid = inferredType == ColumnType.UUID,
      )
    }
  }
}

/**
 * Кодек импорта/экспорта табличных данных: CSV (RFC 4180 + UTF-8 BOM),
 * LibreOffice Calc (.ods OpenDocument) и HTML/CSV для Google Документов и Таблиц.
 */
object TabularCodec {

  // --- CSV (RFC 4180) ---

  /** Экспортирует строки в CSV (UTF-8 с BOM для корректного открытия кириллицы в LibreOffice/Excel). */
  fun exportCsv(headers: List<String>, rows: List<Map<String, String>>, delimiter: Char = ','): ByteArray {
    val sb = StringBuilder()
    // UTF-8 BOM for LibreOffice / Excel compatibility
    sb.append('\uFEFF')
    sb.append(headers.joinToString(delimiter.toString()) { escapeCsv(it, delimiter) }).append("\r\n")
    for (row in rows) {
      sb.append(
        headers.joinToString(delimiter.toString()) { h ->
          escapeCsv(row[h] ?: "", delimiter)
        }
      ).append("\r\n")
    }
    return sb.toString().toByteArray(StandardCharsets.UTF_8)
  }

  fun parseCsv(rawText: String, preferredDelimiter: Char? = null): TabularDataset {
    val clean = rawText.removePrefix("\uFEFF")
    val firstLine = clean.lineSequence().firstOrNull { it.isNotBlank() } ?: ""
    val delimiter = preferredDelimiter ?: when {
      firstLine.count { it == ';' } > firstLine.count { it == ',' } -> ';'
      firstLine.count { it == '\t' } > firstLine.count { it == ',' } -> '\t'
      else -> ','
    }

    val records = mutableListOf<List<String>>()
    val currentRow = mutableListOf<String>()
    val currentCell = StringBuilder()
    var inQuotes = false
    var i = 0
    while (i < clean.length) {
      val ch = clean[i]
      if (inQuotes) {
        if (ch == '"') {
          if (i + 1 < clean.length && clean[i + 1] == '"') {
            currentCell.append('"')
            i += 2
            continue
          } else {
            inQuotes = false
          }
        } else {
          currentCell.append(ch)
        }
      } else {
        when (ch) {
          '"' -> inQuotes = true
          delimiter -> {
            currentRow.add(currentCell.toString())
            currentCell.clear()
          }
          '\r' -> {
            if (i + 1 < clean.length && clean[i + 1] == '\n') i++
            currentRow.add(currentCell.toString())
            currentCell.clear()
            if (currentRow.any { it.isNotBlank() }) records.add(currentRow.toList())
            currentRow.clear()
          }
          '\n' -> {
            currentRow.add(currentCell.toString())
            currentCell.clear()
            if (currentRow.any { it.isNotBlank() }) records.add(currentRow.toList())
            currentRow.clear()
          }
          else -> currentCell.append(ch)
        }
      }
      i++
    }
    if (currentCell.isNotEmpty() || currentRow.isNotEmpty()) {
      currentRow.add(currentCell.toString())
      if (currentRow.any { it.isNotBlank() }) records.add(currentRow.toList())
    }

    if (records.isEmpty()) return TabularDataset(emptyList(), emptyList())
    val headers = records.first().mapIndexed { idx, h ->
      h.trim().ifBlank { "col_${idx + 1}" }
    }
    val rows = records.drop(1).map { line ->
      val map = linkedMapOf<String, String>()
      headers.forEachIndexed { idx, h ->
        map[h] = line.getOrElse(idx) { "" }
      }
      map
    }
    return TabularDataset(headers, rows)
  }

  private fun escapeCsv(value: String, delimiter: Char): String {
    val needsQuotes = value.contains(delimiter) || value.contains('"') || value.contains('\n') || value.contains('\r')
    return if (needsQuotes) "\"${value.replace("\"", "\"\"")}\"" else value
  }

  // --- LibreOffice Calc (.ods OpenDocument Spreadsheet) ---

  /** Экспортирует таблицу в валидный ZIP-архив OpenDocument (.ods) с несжатым первым файлом mimetype. */
  fun exportOds(sheetName: String, headers: List<String>, rows: List<Map<String, String>>, out: OutputStream) {
    val safeSheet = xmlEscape(sheetName.ifBlank { "Table1" })
    val mimetypeBytes = "application/vnd.oasis.opendocument.spreadsheet".toByteArray(StandardCharsets.US_ASCII)

    val manifestXml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <manifest:manifest xmlns:manifest="urn:oasis:names:tc:opendocument:xmlns:manifest:1.0" manifest:version="1.2">
        <manifest:file-entry manifest:full-path="/" manifest:version="1.2" manifest:media-type="application/vnd.oasis.opendocument.spreadsheet"/>
        <manifest:file-entry manifest:full-path="content.xml" manifest:media-type="text/xml"/>
        <manifest:file-entry manifest:full-path="styles.xml" manifest:media-type="text/xml"/>
      </manifest:manifest>
    """.trimIndent().toByteArray(StandardCharsets.UTF_8)

    val stylesXml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <office:document-styles xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" office:version="1.2"/>
    """.trimIndent().toByteArray(StandardCharsets.UTF_8)

    val contentBuilder = StringBuilder()
    contentBuilder.append(
      """<?xml version="1.0" encoding="UTF-8"?>
      <office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
        xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0"
        xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0"
        office:version="1.2">
        <office:body><office:spreadsheet><table:table table:name="$safeSheet">
      """.trimIndent()
    )

    // Строка заголовков
    contentBuilder.append("<table:table-row>")
    headers.forEach { h ->
      contentBuilder.append("""<table:table-cell office:value-type="string"><text:p>${xmlEscape(h)}</text:p></table:table-cell>""")
    }
    contentBuilder.append("</table:table-row>")

    // Строки данных: сохраняем ведущие нули (например, штрихкоды) как строки, а числа пишем как float
    rows.forEach { row ->
      contentBuilder.append("<table:table-row>")
      headers.forEach { h ->
        val v = row[h] ?: ""
        val trimmed = v.trim()
        val num = trimmed.replace(',', '.').toDoubleOrNull()
        val hasLeadingZeroCode = trimmed.startsWith("0") && trimmed.length > 1 &&
          !trimmed.startsWith("0.") && !trimmed.startsWith("0,")
        val isNumeric = num != null && !num.isNaN() && !num.isInfinite() &&
          trimmed.isNotEmpty() && !hasLeadingZeroCode
        if (isNumeric) {
          contentBuilder.append("""<table:table-cell office:value-type="float" office:value="$num"><text:p>${xmlEscape(v)}</text:p></table:table-cell>""")
        } else {
          contentBuilder.append("""<table:table-cell office:value-type="string"><text:p>${xmlEscape(v)}</text:p></table:table-cell>""")
        }
      }
      contentBuilder.append("</table:table-row>")
    }
    contentBuilder.append("</table:table></office:spreadsheet></office:body></office:document-content>")
    val contentBytes = contentBuilder.toString().toByteArray(StandardCharsets.UTF_8)

    ZipOutputStream(out).use { zos ->
      // Стандарт ODF требует, чтобы первым элементом архива шёл несжатый mimetype (STORED)
      val mimeEntry = ZipEntry("mimetype").apply {
        method = ZipEntry.STORED
        size = mimetypeBytes.size.toLong()
        compressedSize = mimetypeBytes.size.toLong()
        crc = CRC32().apply { update(mimetypeBytes) }.value
      }
      zos.putNextEntry(mimeEntry)
      zos.write(mimetypeBytes)
      zos.closeEntry()

      zos.putNextEntry(ZipEntry("META-INF/manifest.xml"))
      zos.write(manifestXml)
      zos.closeEntry()

      zos.putNextEntry(ZipEntry("styles.xml"))
      zos.write(stylesXml)
      zos.closeEntry()

      zos.putNextEntry(ZipEntry("content.xml"))
      zos.write(contentBytes)
      zos.closeEntry()
    }
  }

  /** Импортирует лист LibreOffice Calc (.ods), извлекая `content.xml` из ZIP-контейнера. */
  fun importOds(input: InputStream): TabularDataset {
    var contentBytes: ByteArray? = null
    ZipInputStream(input).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        if (entry.name == "content.xml") {
          val baos = ByteArrayOutputStream()
          zis.copyTo(baos)
          contentBytes = baos.toByteArray()
          break
        }
        entry = zis.nextEntry
      }
    }
    val xmlBytes = contentBytes ?: throw IllegalArgumentException("Файл .ods не содержит content.xml")
    val parser = Xml.newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
    parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

    val allRows = mutableListOf<List<String>>()
    var currentRow: MutableList<String>? = null
    var inCell = false
    var inParagraph = false
    val cellBuffer = StringBuilder()
    var attrFallbackValue: String? = null
    var repeatCount = 1

    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      when (event) {
        XmlPullParser.START_TAG -> {
          val tag = parser.name
          when {
            tag.endsWith("table-row") -> currentRow = mutableListOf()
            tag.endsWith("table-cell") -> {
              inCell = true
              cellBuffer.clear()
              attrFallbackValue = parser.getAttributeValue(null, "office:value")
                ?: parser.getAttributeValue(null, "office:date-value")
                ?: parser.getAttributeValue(null, "office:string-value")
              repeatCount = parser.getAttributeValue(null, "table:number-columns-repeated")?.toIntOrNull()?.coerceAtMost(50) ?: 1
            }
            inCell && (tag.endsWith(":p") || tag == "text:p" || tag == "p") -> inParagraph = true
          }
        }
        XmlPullParser.TEXT -> {
          if (inCell && inParagraph) {
            cellBuffer.append(parser.text ?: "")
          }
        }
        XmlPullParser.END_TAG -> {
          val tag = parser.name
          when {
            inCell && (tag.endsWith(":p") || tag == "text:p" || tag == "p") -> inParagraph = false
            tag.endsWith("table-cell") -> {
              val value = cellBuffer.toString().ifEmpty { attrFallbackValue.orEmpty() }
              repeat(repeatCount) { currentRow?.add(value) }
              inCell = false
              attrFallbackValue = null
            }
            tag.endsWith("table-row") -> {
              val r = currentRow
              if (r != null && r.any { it.isNotBlank() }) {
                allRows.add(r.dropLastWhile { it.isEmpty() }.ifEmpty { r })
              }
              currentRow = null
            }
          }
        }
      }
      event = parser.next()
    }

    if (allRows.isEmpty()) return TabularDataset(emptyList(), emptyList())
    val headers = allRows.first().mapIndexed { idx, h -> h.trim().ifBlank { "col_${idx + 1}" } }
    val dataRows = allRows.drop(1).map { line ->
      val map = linkedMapOf<String, String>()
      headers.forEachIndexed { idx, h -> map[h] = line.getOrElse(idx) { "" } }
      map
    }
    return TabularDataset(headers, dataRows)
  }

  // --- Google Docs / Rich HTML Document Export & Import ---

  fun exportGoogleDocsHtml(
    title: String,
    headers: List<String>,
    rows: List<Map<String, String>>,
    note: String = "",
    cssCode: String = "",
  ): ByteArray {
    val html = buildString {
      append("<!DOCTYPE html><html lang=\"ru\"><head><meta charset=\"UTF-8\">")
      append("<title>${xmlEscape(title)}</title>")
      append("<style>")
      append("body{font-family:Arial,sans-serif;margin:24px;color:#0f172a;}")
      append("h1{font-size:20px;color:#1e3a8a;margin-bottom:6px;}")
      append("p.note{color:#475569;font-size:13px;margin-bottom:16px;}")
      append("table{border-collapse:collapse;width:100%;font-size:13px;}")
      append("th,td{border:1px solid #cbd5e1;padding:8px 10px;text-align:left;}")
      append("th{background:#e2e8f0;font-weight:bold;}")
      append("tr:nth-child(even) td{background:#f8fafc;}")
      append(cssCode)
      append("</style></head><body>")
      append("<h1>${xmlEscape(title)}</h1>")
      if (note.isNotBlank()) append("<p class=\"note\">${xmlEscape(note)}</p>")
      append("<table><thead><tr>")
      headers.forEach { append("<th>${xmlEscape(it)}</th>") }
      append("</tr></thead><tbody>")
      rows.forEach { row ->
        append("<tr>")
        headers.forEach { h -> append("<td>${xmlEscape(row[h] ?: "")}</td>") }
        append("</tr>")
      }
      append("</tbody></table></body></html>")
    }
    return html.toByteArray(StandardCharsets.UTF_8)
  }

  fun parseGoogleDocsHtmlTable(html: String): TabularDataset {
    val rowRegex = Regex("<tr[^>]*>(.*?)</tr>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val cellRegex = Regex("<t[hd][^>]*>(.*?)</t[hd]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val tagRegex = Regex("<[^>]+>")

    val extracted = rowRegex.findAll(html).map { rMatch ->
      cellRegex.findAll(rMatch.groupValues[1]).map { cMatch ->
        cMatch.groupValues[1].replace(tagRegex, "")
          .replace("&amp;", "&")
          .replace("&lt;", "<")
          .replace("&gt;", ">")
          .replace("&quot;", "\"")
          .replace("&nbsp;", " ")
          .trim()
      }.toList()
    }.filter { it.isNotEmpty() }.toList()

    if (extracted.isEmpty()) return TabularDataset(emptyList(), emptyList())
    val headers = extracted.first().mapIndexed { idx, h -> h.ifBlank { "col_${idx + 1}" } }
    val rows = extracted.drop(1).map { line ->
      val map = linkedMapOf<String, String>()
      headers.forEachIndexed { idx, h -> map[h] = line.getOrElse(idx) { "" } }
      map
    }
    return TabularDataset(headers, rows)
  }

  fun buildGoogleSheetsExportCsvUrl(inputUrl: String): String? {
    val idMatch = Regex("/spreadsheets/d/([a-zA-Z0-9-_]+)").find(inputUrl) ?: return null
    val docId = idMatch.groupValues[1]
    val gidMatch = Regex("gid=(\\d+)").find(inputUrl)
    val gid = gidMatch?.groupValues?.get(1) ?: "0"
    return "https://docs.google.com/spreadsheets/d/$docId/export?format=csv&gid=$gid"
  }

  fun buildGoogleDocsExportHtmlUrl(inputUrl: String): String? {
    val idMatch = Regex("/document/d/([a-zA-Z0-9-_]+)").find(inputUrl) ?: return null
    val docId = idMatch.groupValues[1]
    return "https://docs.google.com/document/d/$docId/export?format=html"
  }

  private fun xmlEscape(s: String): String =
    s.replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
      .replace("'", "&apos;")
}
