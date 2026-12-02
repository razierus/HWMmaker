package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.WhmRepository
import com.example.data.local.CssSchemaEntity
import com.example.data.local.DatabaseProfileEntity
import com.example.data.local.InstalledAddonEntity
import com.example.data.local.LocalSqliteEngine
import com.example.engine.BarcodeEngine
import com.example.engine.NetworkPrintEngine
import com.example.engine.PackageInstallerEngine
import com.example.engine.ParsedPackageBundle
import com.example.engine.RemoteConnectionTestResult
import com.example.engine.ShortcutHelper
import com.example.engine.TabularCodec
import com.example.engine.TabularDataset
import com.example.model.BarcodeFormatType
import com.example.model.ColumnSpec
import com.example.model.DatabaseSourceType
import com.example.model.DeepLinkTarget
import com.example.model.FormDefinition
import com.example.model.PrinterProfile
import com.example.model.ReportAggregation
import com.example.model.ReportDefinition
import com.example.model.TableRelationship
import com.example.model.TableSchema
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** Разделы нижней / боковой навигации главного экрана WHM Maker. */
enum class MainSection(val route: String, val label: String) {
  DATABASES("databases", "Базы"),
  DESIGNER("designer", "Формы и CSS"),
  REPORTS("reports", "Отчёты"),
  BARCODES("barcodes", "Штрихкоды"),
  INSTALLER("installer", "Аддоны"),
}

/**
 * Главная ViewModel приложения WHM Maker: координирует локальные SQLite-базы,
 * удалённые источники, конструктор форм/CSS, отчёты, печать, штрихкоды и установщик аддонов.
 */
class WhmViewModel(application: Application) : AndroidViewModel(application) {

  private val repo = WhmRepository(application)

  val databases: StateFlow<List<DatabaseProfileEntity>> =
    repo.databases.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
  val forms: StateFlow<List<FormDefinition>> =
    repo.forms.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
  val cssSchemas: StateFlow<List<CssSchemaEntity>> =
    repo.cssSchemas.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
  val reports: StateFlow<List<ReportDefinition>> =
    repo.reports.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
  val relationships: StateFlow<List<TableRelationship>> =
    repo.relationships.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
  val printers: StateFlow<List<PrinterProfile>> =
    repo.printers.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
  val installedAddons: StateFlow<List<InstalledAddonEntity>> =
    repo.installedAddons.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  private val _selectedDatabaseId = MutableStateFlow<String?>(null)
  val selectedDatabaseId: StateFlow<String?> = _selectedDatabaseId.asStateFlow()

  private val _tables = MutableStateFlow<List<TableSchema>>(emptyList())
  val tables: StateFlow<List<TableSchema>> = _tables.asStateFlow()

  private val _selectedTableName = MutableStateFlow<String?>(null)
  val selectedTableName: StateFlow<String?> = _selectedTableName.asStateFlow()

  private val _tableRows = MutableStateFlow<List<Map<String, String>>>(emptyList())
  val tableRows: StateFlow<List<Map<String, String>>> = _tableRows.asStateFlow()

  private val _sqlResult = MutableStateFlow<LocalSqliteEngine.SqlExecutionResult?>(null)
  val sqlResult: StateFlow<LocalSqliteEngine.SqlExecutionResult?> = _sqlResult.asStateFlow()

  private val _statusMessage = MutableStateFlow<String?>(null)
  val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

  private val _pendingDeepLink = MutableStateFlow<DeepLinkTarget?>(null)
  val pendingDeepLink: StateFlow<DeepLinkTarget?> = _pendingDeepLink.asStateFlow()

  private val _remoteTestResult = MutableStateFlow<RemoteConnectionTestResult?>(null)
  val remoteTestResult: StateFlow<RemoteConnectionTestResult?> = _remoteTestResult.asStateFlow()

  private val _discoveredPrinters = MutableStateFlow<List<String>>(emptyList())
  val discoveredPrinters: StateFlow<List<String>> = _discoveredPrinters.asStateFlow()

  private val _isBusy = MutableStateFlow(false)
  val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

  init {
    viewModelScope.launch {
      repo.ensureStarterDataSeeded()
      val firstDb = repo.getDatabasesSnapshot().firstOrNull()
      if (firstDb != null && _selectedDatabaseId.value == null) {
        selectDatabase(firstDb.id)
      }
    }
    viewModelScope.launch {
      databases.collect { list ->
        if (list.isNotEmpty() && _selectedDatabaseId.value == null) {
          selectDatabase(list.first().id)
        }
      }
    }
  }

  fun consumeStatusMessage() {
    _statusMessage.value = null
  }

  fun postMessage(msg: String) {
    _statusMessage.value = msg
  }

  fun handleDeepLink(intent: Intent?) {
    val target = ShortcutHelper.parseIntentTarget(intent) ?: return
    _pendingDeepLink.value = target
  }

  fun clearDeepLink() {
    _pendingDeepLink.value = null
  }

  fun selectDatabase(databaseId: String, initialTable: String? = null) {
    _selectedDatabaseId.value = databaseId
    _tables.value = emptyList()
    _selectedTableName.value = null
    _tableRows.value = emptyList()
    viewModelScope.launch {
      refreshTables(databaseId, initialTable)
    }
  }

  suspend fun refreshTables(databaseId: String = _selectedDatabaseId.value.orEmpty(), preferTable: String? = null) {
    val db = repo.getDatabaseById(databaseId)
    if (db == null) {
      _tables.value = emptyList()
      _selectedTableName.value = null
      _tableRows.value = emptyList()
      return
    }
    runCatching {
      val list = repo.listTables(db.sqliteFileName)
      _tables.value = list
      val targetTbl = preferTable?.takeIf { t -> list.any { it.name == t } }
        ?: _selectedTableName.value?.takeIf { t -> list.any { it.name == t } }
        ?: list.firstOrNull()?.name
      _selectedTableName.value = targetTbl
      _tableRows.value = if (targetTbl != null) repo.queryRows(db.sqliteFileName, targetTbl) else emptyList()
    }.onFailure { e ->
      _statusMessage.value = "Ошибка чтения таблиц: ${e.message}"
    }
  }

  fun selectTable(tableName: String) {
    _selectedTableName.value = tableName
    val dbId = _selectedDatabaseId.value ?: return
    viewModelScope.launch {
      val db = repo.getDatabaseById(dbId) ?: return@launch
      runCatching {
        repo.queryRows(db.sqliteFileName, tableName)
      }.onSuccess { rows ->
        _tableRows.value = rows
      }.onFailure { e ->
        _statusMessage.value = "Ошибка чтения таблицы: ${e.message}"
      }
    }
  }

  suspend fun loadTableRowsSnapshot(databaseId: String, tableName: String): List<Map<String, String>> {
    val db = repo.getDatabaseById(databaseId) ?: return emptyList()
    return runCatching { repo.queryRows(db.sqliteFileName, tableName) }.getOrDefault(emptyList())
  }

  suspend fun loadTablesForDb(databaseId: String): List<TableSchema> {
    val db = repo.getDatabaseById(databaseId) ?: return emptyList()
    return runCatching { repo.listTables(db.sqliteFileName) }.getOrDefault(emptyList())
  }

  fun createLocalDatabase(name: String, description: String) {
    viewModelScope.launch {
      val db = repo.createLocalDatabase(name, description)
      selectDatabase(db.id)
      _statusMessage.value = "Создана локальная БД «${db.name}»"
    }
  }

  fun createRemoteDatabase(
    name: String,
    description: String,
    sourceType: DatabaseSourceType,
    remoteUrl: String,
    resourcePath: String,
    authHeader: String,
  ) {
    viewModelScope.launch {
      val db = repo.createRemoteDatabase(name, description, sourceType, remoteUrl, resourcePath, authHeader)
      selectDatabase(db.id)
      _statusMessage.value = "Добавлено подключение «${db.name}»"
    }
  }

  fun deleteDatabase(profile: DatabaseProfileEntity) {
    viewModelScope.launch {
      repo.deleteDatabase(profile)
      val remaining = repo.getDatabasesSnapshot()
      val nextId = remaining.firstOrNull()?.id
      if (_selectedDatabaseId.value == profile.id) {
        _selectedDatabaseId.value = nextId
        _tables.value = emptyList()
        _selectedTableName.value = null
        _tableRows.value = emptyList()
      }
      nextId?.let { refreshTables(it) }
      _statusMessage.value = "База «${profile.name}» удалена"
    }
  }

  fun testRemoteConnection(url: String, auth: String) {
    viewModelScope.launch {
      _isBusy.value = true
      _remoteTestResult.value = repo.testRemote(url, auth)
      _isBusy.value = false
    }
  }

  fun syncPullRemote(profile: DatabaseProfileEntity, targetTableName: String) {
    viewModelScope.launch {
      _isBusy.value = true
      runCatching {
        repo.syncPullRemote(profile, targetTableName)
      }.onSuccess { count ->
        refreshTables(profile.id, targetTableName)
        _statusMessage.value = "Загружено строк из источника: $count"
      }.onFailure { e ->
        _statusMessage.value = "Ошибка синхронизации: ${e.message}"
      }
      _isBusy.value = false
    }
  }

  fun syncPushRemote(profile: DatabaseProfileEntity, tableName: String) {
    viewModelScope.launch {
      _isBusy.value = true
      runCatching {
        repo.syncPushRemote(profile, tableName)
      }.onSuccess { msg ->
        _statusMessage.value = msg
      }.onFailure { e ->
        _statusMessage.value = "Ошибка отправки: ${e.message}"
      }
      _isBusy.value = false
    }
  }

  fun createTable(tableName: String, columns: List<ColumnSpec>) {
    val dbId = _selectedDatabaseId.value ?: return
    viewModelScope.launch {
      val db = repo.getDatabaseById(dbId) ?: return@launch
      runCatching {
        repo.createTable(db.id, db.sqliteFileName, tableName, columns)
      }.onSuccess {
        refreshTables(db.id, tableName)
        _statusMessage.value = "Таблица «$tableName» создана"
      }.onFailure { e ->
        _statusMessage.value = "Ошибка создания таблицы: ${e.message}"
      }
    }
  }

  fun addColumn(tableName: String, column: ColumnSpec) {
    val dbId = _selectedDatabaseId.value ?: return
    viewModelScope.launch {
      val db = repo.getDatabaseById(dbId) ?: return@launch
      runCatching {
        repo.addColumn(db.id, db.sqliteFileName, tableName, column)
      }.onSuccess {
        refreshTables(db.id, tableName)
        _statusMessage.value = "Столбец «${column.name}» добавлен"
      }.onFailure { e ->
        _statusMessage.value = "Ошибка добавления столбца: ${e.message}"
      }
    }
  }

  fun dropTable(tableName: String) {
    val dbId = _selectedDatabaseId.value ?: return
    viewModelScope.launch {
      val db = repo.getDatabaseById(dbId) ?: return@launch
      runCatching {
        repo.dropTable(db.sqliteFileName, tableName)
      }.onSuccess {
        refreshTables(db.id)
        _statusMessage.value = "Таблица «$tableName» удалена"
      }.onFailure { e ->
        _statusMessage.value = "Ошибка удаления таблицы: ${e.message}"
      }
    }
  }

  fun insertRow(databaseId: String, tableName: String, values: Map<String, String>) {
    viewModelScope.launch {
      val db = repo.getDatabaseById(databaseId) ?: return@launch
      runCatching {
        repo.insertRow(db.sqliteFileName, tableName, values)
      }.onSuccess {
        if (databaseId == _selectedDatabaseId.value) refreshTables(databaseId, tableName)
        _statusMessage.value = "Запись добавлена в «$tableName»"
      }.onFailure { e ->
        _statusMessage.value = "Ошибка вставки: ${e.message}"
      }
    }
  }

  fun updateRow(tableName: String, rowId: Long, values: Map<String, String>) {
    val dbId = _selectedDatabaseId.value ?: return
    viewModelScope.launch {
      val db = repo.getDatabaseById(dbId) ?: return@launch
      runCatching {
        repo.updateRow(db.sqliteFileName, tableName, rowId, values)
      }.onSuccess {
        refreshTables(dbId, tableName)
        _statusMessage.value = "Запись обновлена"
      }.onFailure { e ->
        _statusMessage.value = "Ошибка обновления: ${e.message}"
      }
    }
  }

  fun deleteRow(tableName: String, rowId: Long) {
    val dbId = _selectedDatabaseId.value ?: return
    viewModelScope.launch {
      val db = repo.getDatabaseById(dbId) ?: return@launch
      runCatching {
        repo.deleteRow(db.sqliteFileName, tableName, rowId)
      }.onSuccess {
        refreshTables(dbId, tableName)
        _statusMessage.value = "Запись удалена"
      }.onFailure { e ->
        _statusMessage.value = "Ошибка удаления записи: ${e.message}"
      }
    }
  }

  fun executeRawSql(sql: String) {
    val dbId = _selectedDatabaseId.value ?: return
    viewModelScope.launch {
      val db = repo.getDatabaseById(dbId) ?: return@launch
      runCatching {
        repo.executeRawSql(db.sqliteFileName, sql)
      }.onSuccess { result ->
        _sqlResult.value = result
        if (!result.isError) refreshTables(dbId)
      }.onFailure { e ->
        _statusMessage.value = "Ошибка SQL: ${e.message}"
      }
    }
  }

  // Import & Export: CSV, LibreOffice .ods, Google Docs / Sheets
  fun exportCurrentTableToUri(uri: Uri, format: String) {
    val tableName = _selectedTableName.value ?: return
    val schema = _tables.value.firstOrNull { it.name == tableName } ?: return
    val headers = schema.columns.map { it.name }
    val rows = _tableRows.value
    viewModelScope.launch(Dispatchers.IO) {
      runCatching {
        getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
          when (format) {
            "csv" -> out.write(TabularCodec.exportCsv(headers, rows, ','))
            "ods" -> TabularCodec.exportOds(tableName, headers, rows, out)
            "gdoc" -> out.write(
              TabularCodec.exportGoogleDocsHtml(
                title = "Таблица: $tableName",
                headers = headers,
                rows = rows,
                note = "Экспорт из WHM Maker для Google Документов",
              )
            )
          }
        }
      }.onSuccess {
        _statusMessage.value = "Экспорт ($format) завершён"
      }.onFailure { e ->
        _statusMessage.value = "Ошибка экспорта: ${e.message}"
      }
    }
  }

  fun importFileFromUri(uri: Uri, targetTableName: String, formatHint: String) {
    val dbId = _selectedDatabaseId.value ?: return
    viewModelScope.launch(Dispatchers.IO) {
      val db = repo.getDatabaseById(dbId) ?: return@launch
      _isBusy.value = true
      runCatching {
        val resolver = getApplication<Application>().contentResolver
        val dataset: TabularDataset = resolver.openInputStream(uri)?.use { stream ->
          when {
            formatHint == "ods" || uri.toString().endsWith(".ods", true) -> TabularCodec.importOds(stream)
            formatHint == "gdoc" || uri.toString().endsWith(".html", true) -> {
              val html = stream.bufferedReader().readText()
              TabularCodec.parseGoogleDocsHtmlTable(html)
            }
            else -> TabularCodec.parseCsv(stream.bufferedReader().readText())
          }
        } ?: throw IllegalStateException("Не удалось открыть файл")
        val finalName = targetTableName.ifBlank { "imported_${System.currentTimeMillis() % 10000}" }
        val count = repo.importTabularDataset(db.sqliteFileName, finalName, dataset, replaceExisting = false)
        finalName to count
      }.onSuccess { (tbl, count) ->
        refreshTables(db.id, tbl)
        _statusMessage.value = "Импортировано строк: $count в таблицу «$tbl»"
      }.onFailure { e ->
        _statusMessage.value = "Ошибка импорта: ${e.message}"
      }
      _isBusy.value = false
    }
  }

  fun importFromGoogleUrl(url: String, targetTableName: String) {
    val dbId = _selectedDatabaseId.value ?: return
    viewModelScope.launch {
      val db = repo.getDatabaseById(dbId) ?: return@launch
      _isBusy.value = true
      runCatching {
        val dataset = repo.remoteClient.fetchGoogleDocOrSheet(url)
        val finalName = targetTableName.ifBlank { "gsheet_${System.currentTimeMillis() % 10000}" }
        val count = repo.importTabularDataset(db.sqliteFileName, finalName, dataset, replaceExisting = false)
        finalName to count
      }.onSuccess { (tbl, count) ->
        refreshTables(db.id, tbl)
        _statusMessage.value = "Импортировано из Google: $count строк в «$tbl»"
      }.onFailure { e ->
        _statusMessage.value = "Ошибка загрузки Google Документа: ${e.message}"
      }
      _isBusy.value = false
    }
  }

  /** Экспортирует выбранную таблицу в HTML (для Google Документов) или CSV и открывает системный Share-диалог. */
  fun shareTableForGoogleDocsOrSheets(context: Context, asGoogleDocsHtml: Boolean) {
    val tableName = _selectedTableName.value ?: return
    val schema = _tables.value.firstOrNull { it.name == tableName } ?: return
    val headers = schema.columns.map { it.name }
    val rows = _tableRows.value
    viewModelScope.launch(Dispatchers.IO) {
      runCatching {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = tableName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val ext = if (asGoogleDocsHtml) "html" else "csv"
        val mime = if (asGoogleDocsHtml) "text/html" else "text/csv"
        val file = File(dir, "$safeName.$ext")
        val bytes = if (asGoogleDocsHtml) {
          TabularCodec.exportGoogleDocsHtml(tableName, headers, rows, "Открыть в Google Документах")
        } else {
          TabularCodec.exportCsv(headers, rows)
        }
        file.writeBytes(bytes)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        withContext(Dispatchers.Main) {
          val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "WHM Maker: $tableName")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
          }
          context.startActivity(Intent.createChooser(shareIntent, "Отправить в Google Документы / Таблицы"))
        }
      }.onFailure { e ->
        _statusMessage.value = "Не удалось открыть меню отправки: ${e.message}"
      }
    }
  }

  // Relationships
  fun addRelationship(rel: TableRelationship) {
    viewModelScope.launch {
      repo.addRelationship(rel)
      _statusMessage.value = "Связь ${rel.fromTable}.${rel.fromColumn} → ${rel.toTable}.${rel.toColumn} добавлена"
    }
  }

  fun deleteRelationship(id: String) {
    viewModelScope.launch { repo.deleteRelationship(id) }
  }

  // Forms & CSS
  fun saveForm(form: FormDefinition) {
    viewModelScope.launch {
      repo.saveForm(form)
      _statusMessage.value = "Форма «${form.name}» сохранена"
    }
  }

  fun deleteForm(id: String) {
    viewModelScope.launch {
      repo.deleteForm(id)
      _statusMessage.value = "Форма удалена"
    }
  }

  fun saveCssSchema(schema: CssSchemaEntity) {
    viewModelScope.launch {
      repo.saveCssSchema(schema)
      _statusMessage.value = "CSS-схема «${schema.name}» сохранена"
    }
  }

  fun deleteCssSchema(id: String) {
    viewModelScope.launch {
      repo.deleteCssSchema(id)
      _statusMessage.value = "CSS-схема удалена"
    }
  }

  // Reports & Printing
  fun saveReport(report: ReportDefinition) {
    viewModelScope.launch {
      repo.saveReport(report)
      _statusMessage.value = "Отчёт «${report.name}» сохранён"
    }
  }

  fun deleteReport(id: String) {
    viewModelScope.launch {
      repo.deleteReport(id)
      _statusMessage.value = "Отчёт удалён"
    }
  }

  fun savePrinter(printer: PrinterProfile) {
    viewModelScope.launch {
      repo.savePrinter(printer)
      _statusMessage.value = "Принтер «${printer.name}» сохранён"
    }
  }

  fun deletePrinter(id: String) {
    viewModelScope.launch { repo.deletePrinter(id) }
  }

  fun testTcpPrinter(host: String, port: Int) {
    viewModelScope.launch {
      _isBusy.value = true
      NetworkPrintEngine.testTcpPrinter(host, port)
        .onSuccess { ms -> _statusMessage.value = "Принтер $host:$port доступен ($ms мс)" }
        .onFailure { e -> _statusMessage.value = "Принтер недоступен: ${e.message}" }
      _isBusy.value = false
    }
  }

  fun discoverLanPrinters() {
    viewModelScope.launch {
      _isBusy.value = true
      val found = NetworkPrintEngine.discoverLanPrinters(9100)
      _discoveredPrinters.value = found
      _statusMessage.value = if (found.isEmpty()) "Принтеры с портом 9100 в LAN не найдены" else "Найдено принтеров: ${found.size}"
      _isBusy.value = false
    }
  }

  fun printReportToLanPrinter(
    printer: PrinterProfile,
    report: ReportDefinition,
    headers: List<String>,
    rows: List<Map<String, String>>,
    summaryText: String,
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      NetworkPrintEngine.sendToNetworkPrinter(printer, report.name, headers, rows, summaryText)
        .onSuccess { msg -> _statusMessage.value = msg }
        .onFailure { e -> _statusMessage.value = "Ошибка сетевой печати: ${e.message}" }
      _isBusy.value = false
    }
  }

  fun printReportSystem(
    context: Context,
    report: ReportDefinition,
    headers: List<String>,
    rows: List<Map<String, String>>,
    summaryText: String,
    cssCode: String,
  ) {
    NetworkPrintEngine.printReportDocument(
      context = context,
      jobName = report.name,
      title = report.name,
      subtitle = report.headerNote.ifBlank { "Таблица: ${report.tableName}" },
      headers = headers,
      rows = rows,
      summaryText = summaryText,
      cssCode = cssCode,
      includeQr = report.includeQrInHeader,
    ) { msg ->
      _statusMessage.value = msg
    }
  }

  /** Сохраняет сгенерированный штрихкод в PNG и открывает системный Share-диалог. */
  fun shareBarcodeBitmap(context: Context, bitmap: Bitmap, label: String) {
    viewModelScope.launch(Dispatchers.IO) {
      runCatching {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "barcode_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        withContext(Dispatchers.Main) {
          val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, label)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
          }
          context.startActivity(Intent.createChooser(intent, "Отправить штрихкод"))
        }
      }.onFailure { e ->
        _statusMessage.value = "Не удалось отправить изображение: ${e.message}"
      }
    }
  }

  /** Распознаёт штрихкод / QR / DataMatrix с изображения, выбранного пользователем через Photo Picker. */
  fun decodeBarcodeFromUri(uri: Uri, onDecoded: (String, String) -> Unit) {
    viewModelScope.launch(Dispatchers.IO) {
      runCatching {
        val stream = getApplication<Application>().contentResolver.openInputStream(uri)
        val bmp = BitmapFactory.decodeStream(stream)
        stream?.close()
        if (bmp != null) BarcodeEngine.decodeBitmap(bmp) else null
      }.onSuccess { res ->
        withContext(Dispatchers.Main) {
          if (res != null) {
            onDecoded(res.text, res.format)
            _statusMessage.value = "Распознан ${res.format}: ${res.text}"
          } else {
            _statusMessage.value = "Штрихкод на изображении не найден"
          }
        }
      }.onFailure { e ->
        _statusMessage.value = "Ошибка декодирования: ${e.message}"
      }
    }
  }

  // Упаковщик аддонов (.whmpkg.json)
  suspend fun buildFormAddonJson(form: FormDefinition): String {
    val css = cssSchemas.value.firstOrNull { it.id == form.cssSchemaId }
    val db = repo.getDatabaseById(form.databaseId)
    val cols = if (db != null && form.tableName.isNotBlank()) {
      runCatching { repo.getTableSchema(db.sqliteFileName, form.tableName).columns }.getOrDefault(emptyList())
    } else emptyList()
    return PackageInstallerEngine.exportFormAddon(
      name = "Аддон формы: ${form.name}",
      author = "WHM Maker",
      description = form.description.ifBlank { "Форма + CSS для таблицы ${form.tableName}" },
      form = form,
      cssSchema = css,
      tableColumns = cols,
    )
  }

  suspend fun buildReportAddonJson(report: ReportDefinition): String {
    val css = cssSchemas.value.firstOrNull { it.id == report.cssSchemaId }
    val db = repo.getDatabaseById(report.databaseId)
    val cols = if (db != null && report.tableName.isNotBlank()) {
      runCatching { repo.getTableSchema(db.sqliteFileName, report.tableName).columns }.getOrDefault(emptyList())
    } else emptyList()
    return PackageInstallerEngine.exportReportAddon(
      name = "Аддон отчёта: ${report.name}",
      author = "WHM Maker",
      description = report.description.ifBlank { "Отчёт + CSS для таблицы ${report.tableName}" },
      report = report,
      cssSchema = css,
      tableColumns = cols,
    )
  }

  suspend fun buildFullConfigPackageJson(name: String): String = repo.exportFullAppPackage(name)

  fun installParsedPackage(
    bundle: ParsedPackageBundle,
    targetDbId: String,
    targetTable: String,
    autoCreateColumns: Boolean,
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      runCatching {
        repo.installPackageBundle(bundle, targetDbId, targetTable, autoCreateColumns)
      }.onSuccess { msg ->
        refreshTables(targetDbId.ifBlank { _selectedDatabaseId.value.orEmpty() })
        _statusMessage.value = msg
      }.onFailure { e ->
        _statusMessage.value = "Ошибка установки аддона: ${e.message}"
      }
      _isBusy.value = false
    }
  }

  /**
   * Выполняет фильтрацию, сортировку (числовую или лексикографическую)
   * и расчёт итоговой агрегации (COUNT/SUM/AVG/MIN/MAX) для отчёта.
   */
  fun computeReportRows(
    report: ReportDefinition,
    rawRows: List<Map<String, String>>,
  ): Pair<List<Map<String, String>>, String> {
    var filtered = rawRows
    if (report.filterColumn.isNotBlank() && report.filterQuery.isNotBlank()) {
      filtered = filtered.filter { row ->
        (row[report.filterColumn] ?: "").contains(report.filterQuery, ignoreCase = true)
      }
    }
    if (report.sortColumn.isNotBlank() && filtered.isNotEmpty()) {
      val sortCol = report.sortColumn
      val isNumericColumn = filtered.all { row ->
        val raw = row[sortCol]?.trim().orEmpty()
        raw.isEmpty() || raw.replace(',', '.').toDoubleOrNull() != null
      }
      filtered = if (isNumericColumn) {
        if (report.sortAscending) {
          filtered.sortedBy { it[sortCol]?.trim()?.replace(',', '.')?.toDoubleOrNull() ?: Double.MAX_VALUE }
        } else {
          filtered.sortedByDescending { it[sortCol]?.trim()?.replace(',', '.')?.toDoubleOrNull() ?: -Double.MAX_VALUE }
        }
      } else {
        if (report.sortAscending) {
          filtered.sortedBy { (it[sortCol] ?: "").lowercase() }
        } else {
          filtered.sortedByDescending { (it[sortCol] ?: "").lowercase() }
        }
      }
    }
    val nums = if (report.aggregationColumn.isNotBlank()) {
      filtered.mapNotNull { it[report.aggregationColumn]?.replace(',', '.')?.toDoubleOrNull() }
    } else emptyList()

    val summary = when (report.aggregation) {
      ReportAggregation.NONE -> "Строк в отчёте: ${filtered.size}"
      ReportAggregation.COUNT -> "Количество записей (COUNT): ${filtered.size}"
      ReportAggregation.SUM -> "Сумма по «${report.aggregationColumn}»: ${"%.2f".format(nums.sum())}"
      ReportAggregation.AVG -> {
        val avg = if (nums.isEmpty()) 0.0 else nums.average()
        "Среднее по «${report.aggregationColumn}»: ${"%.2f".format(avg)}"
      }
      ReportAggregation.MIN -> "Минимум «${report.aggregationColumn}»: ${nums.minOrNull() ?: 0.0}"
      ReportAggregation.MAX -> "Максимум «${report.aggregationColumn}»: ${nums.maxOrNull() ?: 0.0}"
    }
    return filtered to summary
  }
}
