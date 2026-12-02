package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import com.example.model.BarcodeFormatType
import com.example.model.PrinterProfile
import com.example.model.PrinterProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

/**
 * Движок печати отчётов и этикеток:
 * 1) Системная служба Android Print (Wi-Fi, Mopria, сохранение в PDF) через нативный [PrintedPdfDocument]
 *    без запуска процесса WebView/Chromium.
 * 2) Прямая отправка в локальную сеть по TCP (RAW 9100, ESC/POS, ZPL) и быстрый поиск принтеров в подсети.
 */
object NetworkPrintEngine {

  /** Печатает этикетку со штрихкодом нативно через [PrintedPdfDocument] и системный [PrintManager]. */
  fun printBarcodeLabel(
    context: Context,
    jobName: String,
    formatLabel: String,
    bitmap: Bitmap,
    payload: String,
    onDone: (String) -> Unit,
  ) {
    startNativePrintJob(context, jobName, onDone) {
      BarcodeLabelPrintAdapter(context, jobName, formatLabel, bitmap, payload)
    }
  }

  /** Печатает табличный отчёт с CSS-оформлением и опциональным QR-кодом через нативный [PrintedPdfDocument]. */
  fun printReportDocument(
    context: Context,
    jobName: String,
    title: String,
    subtitle: String,
    headers: List<String>,
    rows: List<Map<String, String>>,
    summaryText: String,
    cssCode: String,
    includeQr: Boolean,
    onDone: (String) -> Unit,
  ) {
    val qrBitmap = if (includeQr) {
      runCatching {
        BarcodeEngine.generateBitmap("WHM:$title|rows=${rows.size}", BarcodeFormatType.QR_CODE, 180, 180)
      }.getOrNull()
    } else null
    val theme = CssThemeParser.parse(cssCode)

    startNativePrintJob(context, jobName, onDone) {
      ReportPdfPrintAdapter(
        context = context,
        jobName = jobName,
        title = title,
        subtitle = subtitle,
        headers = headers,
        rows = rows,
        summaryText = summaryText,
        accentColor = theme.accentColorHex.toInt(),
        qrBitmap = qrBitmap,
      )
    }
  }

  private fun startNativePrintJob(
    context: Context,
    jobName: String,
    onDone: (String) -> Unit,
    adapterFactory: () -> PrintDocumentAdapter,
  ) {
    val startPrint = Runnable {
      runCatching {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        if (printManager == null) {
          onDone("Системная служба печати недоступна на этом устройстве")
          return@runCatching
        }
        val safeName = jobName.ifBlank { "WHM Document" }
        printManager.print(safeName, adapterFactory(), PrintAttributes.Builder().build())
        onDone("Задание «$safeName» отправлено в системную службу печати / PDF")
      }.onFailure { e ->
        onDone("Ошибка системной печати: ${e.message ?: "неизвестно"}")
      }
    }

    if (Looper.myLooper() == Looper.getMainLooper()) {
      startPrint.run()
    } else {
      Handler(Looper.getMainLooper()).post(startPrint)
    }
  }

  /** Нативный адаптер печати этикетки со штрихкодом через PrintedPdfDocument (без WebView). */
  private class BarcodeLabelPrintAdapter(
    private val context: Context,
    private val jobName: String,
    private val formatLabel: String,
    private val bitmap: Bitmap,
    private val payload: String,
  ) : PrintDocumentAdapter() {

    private var printAttributes: PrintAttributes? = null

    override fun onLayout(
      oldAttributes: PrintAttributes?,
      newAttributes: PrintAttributes,
      cancellationSignal: CancellationSignal?,
      callback: LayoutResultCallback,
      extras: Bundle?,
    ) {
      if (cancellationSignal?.isCanceled == true) {
        callback.onLayoutCancelled()
        return
      }
      printAttributes = newAttributes
      val info = PrintDocumentInfo.Builder(jobName.ifBlank { "WHM Label" })
        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
        .setPageCount(1)
        .build()
      callback.onLayoutFinished(info, true)
    }

    override fun onWrite(
      pages: Array<out PageRange>,
      destination: ParcelFileDescriptor,
      cancellationSignal: CancellationSignal?,
      callback: WriteResultCallback,
    ) {
      val attrs = printAttributes ?: PrintAttributes.Builder().build()
      val pdf = PrintedPdfDocument(context, attrs)
      try {
        if (cancellationSignal?.isCanceled == true) {
          callback.onWriteCancelled()
          return
        }
        if (isPageInRanges(0, pages)) {
          val page = pdf.startPage(0)
          val canvas = page.canvas
          val pageW = page.info.pageWidth.toFloat()
          val pageH = page.info.pageHeight.toFloat()

          val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
          }
          val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            textSize = 13f
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
          }

          val maxBmpW = (pageW * 0.65f).coerceAtLeast(120f)
          val maxBmpH = (pageH * 0.45f).coerceAtLeast(120f)
          val aspect = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()
          var drawW = maxBmpW
          var drawH = drawW / aspect
          if (drawH > maxBmpH) {
            drawH = maxBmpH
            drawW = drawH * aspect
          }

          val centerX = pageW / 2f
          val startY = (pageH - (drawH + 90f)) / 2f
          canvas.drawText(formatLabel, centerX, startY.coerceAtLeast(48f), titlePaint)

          val top = startY.coerceAtLeast(48f) + 22f
          val dst = RectF(centerX - drawW / 2f, top, centerX + drawW / 2f, top + drawH)
          canvas.drawBitmap(bitmap, null, dst, null)
          canvas.drawText(payload.take(64), centerX, dst.bottom + 26f, codePaint)
          pdf.finishPage(page)
        }
        FileOutputStream(destination.fileDescriptor).use { out -> pdf.writeTo(out) }
        callback.onWriteFinished(pages)
      } catch (e: Exception) {
        callback.onWriteFailed(e.message)
      } finally {
        pdf.close()
      }
    }
  }

  /** Нативный многостраничный PDF-адаптер для отчётов WHM Maker. */
  private class ReportPdfPrintAdapter(
    private val context: Context,
    private val jobName: String,
    private val title: String,
    private val subtitle: String,
    private val headers: List<String>,
    private val rows: List<Map<String, String>>,
    private val summaryText: String,
    private val accentColor: Int,
    private val qrBitmap: Bitmap?,
  ) : PrintDocumentAdapter() {

    private var printAttributes: PrintAttributes? = null
    private var totalPages: Int = 1
    private var rowsPerPage: Int = 24

    override fun onLayout(
      oldAttributes: PrintAttributes?,
      newAttributes: PrintAttributes,
      cancellationSignal: CancellationSignal?,
      callback: LayoutResultCallback,
      extras: Bundle?,
    ) {
      if (cancellationSignal?.isCanceled == true) {
        callback.onLayoutCancelled()
        return
      }
      printAttributes = newAttributes
      val mediaSize = newAttributes.mediaSize ?: PrintAttributes.MediaSize.ISO_A4
      val pageHeightPt = (mediaSize.heightMils * 72f) / 1000f
      val availableTableHeight = (pageHeightPt - 190f).coerceAtLeast(120f)
      rowsPerPage = (availableTableHeight / 20f).toInt().coerceAtLeast(8)
      totalPages = if (rows.isEmpty()) 1 else ((rows.size + rowsPerPage - 1) / rowsPerPage)

      val info = PrintDocumentInfo.Builder(jobName.ifBlank { "WHM Report" })
        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
        .setPageCount(totalPages)
        .build()
      callback.onLayoutFinished(info, true)
    }

    override fun onWrite(
      pages: Array<out PageRange>,
      destination: ParcelFileDescriptor,
      cancellationSignal: CancellationSignal?,
      callback: WriteResultCallback,
    ) {
      val attrs = printAttributes ?: PrintAttributes.Builder().build()
      val pdf = PrintedPdfDocument(context, attrs)
      try {
        for (pageIndex in 0 until totalPages) {
          if (cancellationSignal?.isCanceled == true) {
            callback.onWriteCancelled()
            return
          }
          if (!isPageInRanges(pageIndex, pages)) continue
          val page = pdf.startPage(pageIndex)
          drawReportPage(page.canvas, page.info.pageWidth.toFloat(), page.info.pageHeight.toFloat(), pageIndex)
          pdf.finishPage(page)
        }
        FileOutputStream(destination.fileDescriptor).use { out -> pdf.writeTo(out) }
        callback.onWriteFinished(pages)
      } catch (e: Exception) {
        callback.onWriteFailed(e.message)
      } finally {
        pdf.close()
      }
    }

    private fun drawReportPage(canvas: Canvas, pageW: Float, pageH: Float, pageIndex: Int) {
      val margin = 28f
      val contentW = (pageW - margin * 2).coerceAtLeast(120f)
      var y = margin + 16f

      val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F172A")
        textSize = 15f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
      }
      val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#475569")
        textSize = 9.5f
      }
      val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        strokeWidth = 2f
      }
      val headerBgPaint = Paint().apply { color = Color.parseColor("#F1F5F9") }
      val altRowPaint = Paint().apply { color = Color.parseColor("#F8FAFC") }
      val borderPaint = Paint().apply {
        color = Color.parseColor("#CBD5E1")
        style = Paint.Style.STROKE
        strokeWidth = 0.8f
      }
      val cellHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F172A")
        textSize = 9f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
      }
      val cellTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        textSize = 8.5f
      }

      // Шапка отчёта на первой странице + QR-код
      if (pageIndex == 0) {
        val textMaxW = if (qrBitmap != null) contentW - 64f else contentW
        canvas.drawText(fitText(title, titlePaint, textMaxW), margin, y, titlePaint)
        canvas.drawText(fitText(subtitle, subPaint, textMaxW), margin, y + 14f, subPaint)
        if (qrBitmap != null) {
          val qrRect = RectF(pageW - margin - 52f, margin, pageW - margin, margin + 52f)
          canvas.drawBitmap(qrBitmap, null, qrRect, null)
          y = maxOf(y + 24f, qrRect.bottom + 8f)
        } else {
          y += 24f
        }
        canvas.drawLine(margin, y, pageW - margin, y, accentPaint)
        y += 12f

        if (summaryText.isNotBlank()) {
          val sumBg = Paint().apply { color = Color.parseColor("#EFF6FF") }
          val sumRect = RectF(margin, y, pageW - margin, y + 22f)
          canvas.drawRect(sumRect, sumBg)
          canvas.drawRect(sumRect, borderPaint)
          canvas.drawText(fitText(summaryText, cellHeaderPaint, contentW - 12f), margin + 6f, y + 14f, cellHeaderPaint)
          y += 30f
        }
      } else {
        canvas.drawText("$title — стр. ${pageIndex + 1}/$totalPages", margin, y, subPaint)
        y += 14f
      }

      if (headers.isEmpty()) return
      val colCount = headers.size
      val colW = contentW / colCount.toFloat()
      val rowH = 19f

      // Заголовок таблицы
      val hdrRect = RectF(margin, y, pageW - margin, y + rowH)
      canvas.drawRect(hdrRect, headerBgPaint)
      canvas.drawRect(hdrRect, borderPaint)
      headers.forEachIndexed { i, h ->
        val x = margin + i * colW
        if (i > 0) canvas.drawLine(x, y, x, y + rowH, borderPaint)
        canvas.drawText(fitText(h, cellHeaderPaint, colW - 8f), x + 4f, y + 13f, cellHeaderPaint)
      }
      y += rowH

      val fromIdx = pageIndex * rowsPerPage
      val toIdx = minOf(rows.size, fromIdx + rowsPerPage)
      for (rIdx in fromIdx until toIdx) {
        if (y + rowH > pageH - margin) break
        val row = rows[rIdx]
        val rowRect = RectF(margin, y, pageW - margin, y + rowH)
        if ((rIdx - fromIdx) % 2 == 1) canvas.drawRect(rowRect, altRowPaint)
        canvas.drawRect(rowRect, borderPaint)
        headers.forEachIndexed { i, h ->
          val x = margin + i * colW
          if (i > 0) canvas.drawLine(x, y, x, y + rowH, borderPaint)
          canvas.drawText(fitText(row[h] ?: "", cellTextPaint, colW - 8f), x + 4f, y + 13f, cellTextPaint)
        }
        y += rowH
      }
    }

    private fun fitText(text: String, paint: Paint, maxWidth: Float): String {
      if (maxWidth <= 8f) return ""
      val count = paint.breakText(text, true, maxWidth, null)
      return if (count < text.length && count > 2) text.substring(0, count - 1) + "…" else text.take(count)
    }
  }

  private fun isPageInRanges(pageIndex: Int, ranges: Array<out PageRange>): Boolean {
    return ranges.any { pageIndex in it.start..it.end }
  }

  /** Формирует HTML-разметку печатного отчёта с учётом CSS-темы и опционального QR-кода. */
  fun buildPrintableReportHtml(
    title: String,
    subtitle: String,
    headers: List<String>,
    rows: List<Map<String, String>>,
    summaryText: String,
    cssCode: String,
    includeQr: Boolean,
  ): String {
    val qrImgTag = if (includeQr) {
      val qrBitmap = BarcodeEngine.generateBitmap("WHM:$title|rows=${rows.size}", BarcodeFormatType.QR_CODE, 180, 180)
      val b64 = BarcodeEngine.bitmapToPngBase64(qrBitmap)
      "<img src=\"data:image/png;base64,$b64\" width=\"84\" height=\"84\" alt=\"QR\"/>"
    } else ""

    return buildString {
      append("<!DOCTYPE html><html><head><meta charset=\"UTF-8\"><style>")
      append("body{font-family:sans-serif;margin:20px;color:#0f172a;}")
      append(".hdr{display:flex;justify-content:space-between;align-items:center;border-bottom:2px solid #1e40af;padding-bottom:10px;margin-bottom:14px;}")
      append("h1{margin:0;font-size:20px;} .sub{color:#475569;font-size:12px;margin-top:4px;}")
      append(".sum{background:#eff6ff;border:1px solid #bfdbfe;padding:8px 12px;border-radius:6px;margin-bottom:14px;font-weight:bold;font-size:13px;}")
      append("table{border-collapse:collapse;width:100%;font-size:12px;}")
      append("th,td{border:1px solid #cbd5e1;padding:6px 8px;text-align:left;}")
      append("th{background:#f1f5f9;}")
      append(cssCode)
      append("</style></head><body>")
      append("<div class=\"hdr\"><div><h1>${escape(title)}</h1><div class=\"sub\">${escape(subtitle)}</div></div>$qrImgTag</div>")
      if (summaryText.isNotBlank()) {
        append("<div class=\"sum\">${escape(summaryText)}</div>")
      }
      append("<table><thead><tr>")
      headers.forEach { append("<th>${escape(it)}</th>") }
      append("</tr></thead><tbody>")
      rows.forEach { r ->
        append("<tr>")
        headers.forEach { h -> append("<td>${escape(r[h] ?: "")}</td>") }
        append("</tr>")
      }
      append("</tbody></table></body></html>")
    }
  }

  /** Проверяет доступность TCP-порта сетевого принтера и возвращает задержку отклика в миллисекундах. */
  suspend fun testTcpPrinter(host: String, port: Int): Result<Long> = withContext(Dispatchers.IO) {
    runCatching {
      val start = System.currentTimeMillis()
      Socket().use { socket ->
        socket.connect(InetSocketAddress(host.trim(), port), 2500)
      }
      System.currentTimeMillis() - start
    }
  }

  /** Отправляет задание печати напрямую на сетевой принтер по TCP (RAW 9100 / ESC/POS / ZPL). */
  suspend fun sendToNetworkPrinter(
    printer: PrinterProfile,
    title: String,
    headers: List<String>,
    rows: List<Map<String, String>>,
    summaryText: String,
  ): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val payload: ByteArray = when (printer.protocol) {
        PrinterProtocol.TCP_ESCPOS -> buildEscPosReceipt(title, headers, rows, summaryText)
        PrinterProtocol.TCP_ZPL -> buildZplLabels(title, headers, rows)
        PrinterProtocol.TCP_RAW_TEXT, PrinterProtocol.ANDROID_PRINT ->
          buildPlainTextReport(title, headers, rows, summaryText).toByteArray(Charsets.UTF_8)
      }
      Socket().use { socket ->
        socket.connect(InetSocketAddress(printer.host.trim(), printer.port), 3500)
        val out: OutputStream = socket.getOutputStream()
        out.write(payload)
        out.flush()
      }
      "Отправлено ${payload.size} байт на ${printer.host}:${printer.port} (${printer.protocol.name})"
    }
  }

  /**
   * Параллельно сканирует /24 подсеть локального Wi-Fi интерфейса на открытый порт печати (по умолчанию 9100).
   * Батчи по 32 хоста сокращают время полного сканирования примерно до 1 секунды.
   */
  suspend fun discoverLanPrinters(port: Int = 9100): List<String> = withContext(Dispatchers.IO) {
    val localIp = getLocalIpv4Address() ?: return@withContext emptyList()
    val prefix = localIp.substringBeforeLast('.')
    val candidates = (1..254).map { "$prefix.$it" }.filter { it != localIp }
    val found = mutableListOf<String>()
    coroutineScope {
      candidates.chunked(32).forEach { batch ->
        val results = batch.map { candidate ->
          async {
            val reachable = runCatching {
              Socket().use { s ->
                s.connect(InetSocketAddress(candidate, port), 120)
                true
              }
            }.getOrDefault(false)
            if (reachable) candidate else null
          }
        }.awaitAll()
        found.addAll(results.filterNotNull())
      }
    }
    found
  }

  /** Определяет локальный IPv4-адрес устройства в активной сетевой подсети. */
  fun getLocalIpv4Address(): String? {
    return runCatching {
      NetworkInterface.getNetworkInterfaces().toList()
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { !it.isLoopbackAddress && it is Inet4Address }
        ?.hostAddress
    }.getOrNull()
  }

  private fun buildPlainTextReport(
    title: String,
    headers: List<String>,
    rows: List<Map<String, String>>,
    summaryText: String,
  ): String = buildString {
    appendLine("========================================")
    appendLine(title)
    appendLine("========================================")
    if (summaryText.isNotBlank()) appendLine(summaryText)
    appendLine(headers.joinToString(" | "))
    appendLine("----------------------------------------")
    rows.forEach { row ->
      appendLine(headers.joinToString(" | ") { row[it] ?: "" })
    }
    appendLine("========================================")
    append("\u000C") // Form feed
  }

  private fun buildEscPosReceipt(
    title: String,
    headers: List<String>,
    rows: List<Map<String, String>>,
    summaryText: String,
  ): ByteArray {
    val out = mutableListOf<Byte>()
    // ESC @ init
    out.addAll(listOf(0x1B, 0x40).map { it.toByte() })
    // Center align + bold
    out.addAll(listOf(0x1B, 0x61, 0x01, 0x1B, 0x45, 0x01).map { it.toByte() })
    out.addAll("$title\n".toByteArray(Charsets.UTF_8).toList())
    // Left align + normal
    out.addAll(listOf(0x1B, 0x45, 0x00, 0x1B, 0x61, 0x00).map { it.toByte() })
    if (summaryText.isNotBlank()) {
      out.addAll("$summaryText\n".toByteArray(Charsets.UTF_8).toList())
    }
    out.addAll("--------------------------------\n".toByteArray(Charsets.UTF_8).toList())
    rows.take(50).forEach { row ->
      val line = headers.joinToString(" | ") { h -> "${h}: ${row[h] ?: ""}" }
      out.addAll("$line\n".toByteArray(Charsets.UTF_8).toList())
    }
    out.addAll("\n\n\n".toByteArray(Charsets.UTF_8).toList())
    // Partial cut GS V 1
    out.addAll(listOf(0x1D, 0x56, 0x01).map { it.toByte() })
    return out.toByteArray()
  }

  private fun buildZplLabels(
    title: String,
    headers: List<String>,
    rows: List<Map<String, String>>,
  ): ByteArray = buildString {
    rows.take(25).forEach { row ->
      val primaryVal = headers.firstOrNull()?.let { row[it] } ?: title
      val secondaryVal = headers.drop(1).take(2).joinToString(" - ") { row[it] ?: "" }
      appendLine("^XA")
      appendLine("^FO40,30^A0N,32,32^FD${title.take(32)}^FS")
      appendLine("^FO40,75^A0N,26,26^FD${secondaryVal.take(40)}^FS")
      appendLine("^FO40,120^BY2^BCN,70,Y,N,N^FD${primaryVal.take(24)}^FS")
      appendLine("^XZ")
    }
  }.toByteArray(Charsets.UTF_8)

  private fun escape(s: String): String =
    s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
