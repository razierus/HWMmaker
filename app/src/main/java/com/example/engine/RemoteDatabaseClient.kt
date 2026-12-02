package com.example.engine

import com.example.model.ColumnSpec
import com.example.model.ColumnType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Результат проверки доступности удалённого HTTP/REST источника данных. */
data class RemoteConnectionTestResult(
  val success: Boolean,
  val statusCode: Int,
  val latencyMs: Long,
  val message: String,
)

/**
 * HTTP-клиент синхронизации с удалёнными источниками:
 * REST / PostgREST JSON API и публичными ссылками Google Таблиц / Google Документов.
 */
class RemoteDatabaseClient {

  private val client = OkHttpClient.Builder()
    .connectTimeout(12, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .followRedirects(true)
    .build()

  suspend fun testConnection(baseUrl: String, authHeader: String): RemoteConnectionTestResult =
    withContext(Dispatchers.IO) {
      val start = System.currentTimeMillis()
      try {
        val reqBuilder = Request.Builder().url(baseUrl.trim())
        applyAuth(reqBuilder, authHeader)
        client.newCall(reqBuilder.build()).execute().use { resp ->
          val latency = System.currentTimeMillis() - start
          RemoteConnectionTestResult(
            success = resp.isSuccessful,
            statusCode = resp.code,
            latencyMs = latency,
            message = if (resp.isSuccessful) "HTTP ${resp.code} OK (${latency} мс)" else "HTTP ${resp.code}: ${resp.message}",
          )
        }
      } catch (e: Exception) {
        RemoteConnectionTestResult(
          success = false,
          statusCode = 0,
          latencyMs = System.currentTimeMillis() - start,
          message = e.message ?: "Ошибка сети",
        )
      }
    }

  /** Загружает и парсит таблицу по URL Google Sheets (CSV) или Google Docs (HTML). */
  suspend fun fetchGoogleDocOrSheet(url: String): TabularDataset = withContext(Dispatchers.IO) {
    val trimmed = url.trim()
    val sheetCsvUrl = TabularCodec.buildGoogleSheetsExportCsvUrl(trimmed)
    val docHtmlUrl = TabularCodec.buildGoogleDocsExportHtmlUrl(trimmed)
    val targetUrl = sheetCsvUrl ?: docHtmlUrl ?: trimmed

    val req = Request.Builder().url(targetUrl).build()
    client.newCall(req).execute().use { resp ->
      if (!resp.isSuccessful) {
        throw IllegalStateException("HTTP ${resp.code}: проверьте доступность ссылки Google Документа")
      }
      val body = resp.body?.string() ?: ""
      if (docHtmlUrl != null || body.trimStart().startsWith("<", ignoreCase = true)) {
        TabularCodec.parseGoogleDocsHtmlTable(body)
      } else {
        TabularCodec.parseCsv(body)
      }
    }
  }

  suspend fun pullJsonTable(
    baseUrl: String,
    resourcePath: String,
    authHeader: String,
  ): Pair<List<ColumnSpec>, List<Map<String, String>>> = withContext(Dispatchers.IO) {
    val fullUrl = buildResourceUrl(baseUrl, resourcePath)
    val reqBuilder = Request.Builder().url(fullUrl).header("Accept", "application/json")
    applyAuth(reqBuilder, authHeader)

    client.newCall(reqBuilder.build()).execute().use { resp ->
      if (!resp.isSuccessful) {
        throw IllegalStateException("HTTP ${resp.code}: ${resp.message}")
      }
      val body = resp.body?.string()?.trim() ?: "[]"
      val array = when {
        body.startsWith("[") -> JSONArray(body)
        body.startsWith("{") -> {
          val obj = JSONObject(body)
          obj.optJSONArray("data")
            ?: obj.optJSONArray("rows")
            ?: obj.optJSONArray("items")
            ?: obj.optJSONArray("results")
            ?: JSONArray().apply { put(obj) }
        }
        else -> throw IllegalStateException("Ответ сервера не является JSON")
      }

      val headers = linkedSetOf<String>()
      val rows = mutableListOf<Map<String, String>>()
      for (i in 0 until array.length()) {
        val obj = array.optJSONObject(i) ?: continue
        val map = linkedMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
          val k = keys.next()
          headers.add(k)
          val v = obj.opt(k)
          map[k] = if (v == null || v == JSONObject.NULL) "" else v.toString()
        }
        rows.add(map)
      }
      val dataset = TabularDataset(headers.toList(), rows)
      val columns = dataset.inferColumns()
      columns to rows
    }
  }

  suspend fun pushRowsJson(
    baseUrl: String,
    resourcePath: String,
    authHeader: String,
    rows: List<Map<String, String>>,
  ): String = withContext(Dispatchers.IO) {
    val fullUrl = buildResourceUrl(baseUrl, resourcePath)
    val payload = JSONArray().apply {
      rows.forEach { row ->
        val obj = JSONObject()
        row.forEach { (k, v) -> if (k != "_whm_rowid") obj.put(k, v) }
        put(obj)
      }
    }.toString()

    val reqBuilder = Request.Builder()
      .url(fullUrl)
      .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
      .header("Prefer", "resolution=merge-duplicates")
    applyAuth(reqBuilder, authHeader)

    client.newCall(reqBuilder.build()).execute().use { resp ->
      if (!resp.isSuccessful) {
        throw IllegalStateException("HTTP ${resp.code}: ${resp.message}")
      }
      "Отправлено записей: ${rows.size} (HTTP ${resp.code})"
    }
  }

  private fun buildResourceUrl(baseUrl: String, resourcePath: String): String {
    val b = baseUrl.trim().trimEnd('/')
    val r = resourcePath.trim().trimStart('/')
    return if (r.isEmpty()) b else "$b/$r"
  }

  private fun applyAuth(builder: Request.Builder, authHeader: String) {
    val clean = authHeader.trim()
    if (clean.isNotEmpty()) {
      if (clean.contains(':')) {
        val parts = clean.split(':', limit = 2)
        builder.header(parts[0].trim(), parts[1].trim())
      } else {
        val value = if (clean.startsWith("Bearer ", ignoreCase = true)) clean else "Bearer $clean"
        builder.header("Authorization", value)
      }
    }
  }
}
