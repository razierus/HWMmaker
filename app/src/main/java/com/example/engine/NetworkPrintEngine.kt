package com.example.engine

import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.model.BarcodeFormatType
import com.example.model.PrinterProfile
import com.example.model.PrinterProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

object NetworkPrintEngine {

  fun printHtmlDocument(
    context: Context,
    jobName: String,
    htmlBody: String,
    onDone: (String) -> Unit,
  ) {
    val webView = WebView(context)
    webView.webViewClient = object : WebViewClient() {
      override fun onPageFinished(view: WebView, url: String?) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        val adapter = view.createPrintDocumentAdapter(jobName)
        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
        onDone("Задание «$jobName» отправлено в системную службу печати / PDF")
      }
    }
    webView.loadDataWithBaseURL(null, htmlBody, "text/html", "UTF-8", null)
  }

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

  suspend fun testTcpPrinter(host: String, port: Int): Result<Long> = withContext(Dispatchers.IO) {
    runCatching {
      val start = System.currentTimeMillis()
      Socket().use { socket ->
        socket.connect(InetSocketAddress(host.trim(), port), 2500)
      }
      System.currentTimeMillis() - start
    }
  }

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

  suspend fun discoverLanPrinters(port: Int = 9100): List<String> = withContext(Dispatchers.IO) {
    val localIp = getLocalIpv4Address() ?: return@withContext emptyList()
    val prefix = localIp.substringBeforeLast('.')
    val found = mutableListOf<String>()
    // Fast scan of common printer host range (.1..254 in small batches)
    for (i in 1..254) {
      val candidate = "$prefix.$i"
      if (candidate == localIp) continue
      runCatching {
        Socket().use { s ->
          s.connect(InetSocketAddress(candidate, port), 80)
          found.add(candidate)
        }
      }
    }
    found
  }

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
