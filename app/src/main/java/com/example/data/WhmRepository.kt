package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.local.CssSchemaEntity
import com.example.data.local.DatabaseProfileEntity
import com.example.data.local.FormEntity
import com.example.data.local.InstalledAddonEntity
import com.example.data.local.JsonSerializers
import com.example.data.local.LocalSqliteEngine
import com.example.data.local.PrinterProfileEntity
import com.example.data.local.RelationshipEntity
import com.example.data.local.ReportEntity
import com.example.data.local.WhmMetadataDatabase
import com.example.engine.CssThemeParser
import com.example.engine.DatabaseBackupEntry
import com.example.engine.PackageInstallerEngine
import com.example.engine.ParsedPackageBundle
import com.example.engine.RemoteConnectionTestResult
import com.example.engine.RemoteDatabaseClient
import com.example.engine.TableBackupEntry
import com.example.engine.TabularDataset
import com.example.model.ColumnSpec
import com.example.model.ColumnType
import com.example.model.DatabaseSourceType
import com.example.model.FormDefinition
import com.example.model.FormFieldSpec
import com.example.model.FormWidgetType
import com.example.model.ParsedCssTheme
import com.example.model.PrinterProfile
import com.example.model.PrinterProtocol
import com.example.model.RelationCardinality
import com.example.model.ReportAggregation
import com.example.model.ReportDefinition
import com.example.model.TableRelationship
import com.example.model.TableSchema
import com.example.model.WhmPackageType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID

private val Context.whmPrefs by preferencesDataStore(name = "whm_maker_prefs")

/**
 * Единый репозиторий данных WHM Maker.
 * Объединяет метаданные Room (профили БД, формы, CSS, отчёты, связи, принтеры, журнал аддонов),
 * динамический SQLite-движок пользовательских баз и клиент удалённых REST/Google источников.
 */
class WhmRepository(private val context: Context) {

  private val dao = WhmMetadataDatabase.getInstance(context).whmDao()
  val sqliteEngine = LocalSqliteEngine(context)
  val remoteClient = RemoteDatabaseClient()

  private val KEY_SEEDED = booleanPreferencesKey("starter_seeded_v1")

  val databases: Flow<List<DatabaseProfileEntity>> = dao.observeDatabases()
  val forms: Flow<List<FormDefinition>> = dao.observeForms().map { list ->
    list.map { e ->
      FormDefinition(
        id = e.id,
        name = e.name,
        description = e.description,
        databaseId = e.databaseId,
        tableName = e.tableName,
        cssSchemaId = e.cssSchemaId,
        fields = JsonSerializers.formFieldsFromJson(e.fieldsJson),
        updatedAt = e.updatedAt,
      )
    }
  }
  val cssSchemas: Flow<List<CssSchemaEntity>> = dao.observeCssSchemas()
  val reports: Flow<List<ReportDefinition>> = dao.observeReports().map { list ->
    list.map { JsonSerializers.reportFromEntity(it) }
  }
  val relationships: Flow<List<TableRelationship>> = dao.observeRelationships().map { list ->
    list.map { e ->
      TableRelationship(
        id = e.id,
        databaseId = e.databaseId,
        fromTable = e.fromTable,
        fromColumn = e.fromColumn,
        toTable = e.toTable,
        toColumn = e.toColumn,
        cardinality = runCatching { RelationCardinality.valueOf(e.cardinality) }
          .getOrDefault(RelationCardinality.ONE_TO_MANY),
      )
    }
  }
  val printers: Flow<List<PrinterProfile>> = dao.observePrinters().map { list ->
    list.map { e ->
      PrinterProfile(
        id = e.id,
        name = e.name,
        host = e.host,
        port = e.port,
        protocol = runCatching { PrinterProtocol.valueOf(e.protocol) }
          .getOrDefault(PrinterProtocol.TCP_RAW_TEXT),
        isDefault = e.isDefault,
      )
    }
  }
  val installedAddons: Flow<List<InstalledAddonEntity>> = dao.observeInstalledAddons()

  /**
   * Однократно создаёт демонстрационную складскую БД с тремя связанными таблицами,
   * двумя CSS-темами, визуальной формой, отчётом и профилем LAN-принтера.
   */
  suspend fun ensureStarterDataSeeded() = withContext(Dispatchers.IO) {
    val prefs = context.whmPrefs.data.first()
    if (prefs[KEY_SEEDED] == true) return@withContext

    val dbId = "whm_warehouse_db"
    val fileName = "whm_warehouse.db"
    val now = System.currentTimeMillis()

    dao.upsertDatabase(
      DatabaseProfileEntity(
        id = dbId,
        name = "Склад WHM (Локальная)",
        description = "Демонстрационная база с UUID, связями FK, штрихкодами и вычислимыми полями",
        sourceType = DatabaseSourceType.LOCAL_SQLITE.name,
        sqliteFileName = fileName,
        remoteUrl = "",
        authHeader = "",
        remoteResourcePath = "",
        lastSyncAt = now,
        createdAt = now,
      )
    )

    // Tables
    val catCols = listOf(
      ColumnSpec("id", ColumnType.UUID, isPrimaryKey = true, autoGenerateUuid = true, isNotNull = true),
      ColumnSpec("name", ColumnType.TEXT, isNotNull = true),
      ColumnSpec("zone_code", ColumnType.TEXT),
    )
    sqliteEngine.createTable(fileName, "categories", catCols)
    val catElectronics = UUID.randomUUID().toString()
    val catPackaging = UUID.randomUUID().toString()
    val catTools = UUID.randomUUID().toString()
    sqliteEngine.replaceTableRows(
      fileName,
      "categories",
      catCols,
      listOf(
        mapOf("id" to catElectronics, "name" to "Электроника и ТСД", "zone_code" to "A-01"),
        mapOf("id" to catPackaging, "name" to "Упаковка и маркировка", "zone_code" to "B-04"),
        mapOf("id" to catTools, "name" to "Оборудование склада", "zone_code" to "C-12"),
      ),
      clearExisting = true,
    )

    val prodCols = listOf(
      ColumnSpec("id", ColumnType.UUID, isPrimaryKey = true, autoGenerateUuid = true, isNotNull = true),
      ColumnSpec("sku", ColumnType.TEXT, isNotNull = true),
      ColumnSpec("title", ColumnType.TEXT, isNotNull = true),
      ColumnSpec("category_id", ColumnType.UUID, referencesTable = "categories", referencesColumn = "id"),
      ColumnSpec("barcode", ColumnType.BARCODE),
      ColumnSpec("qty", ColumnType.INTEGER, defaultValue = "1"),
      ColumnSpec("unit_price", ColumnType.REAL, defaultValue = "0"),
      ColumnSpec("total_value", ColumnType.COMPUTED, formula = "ROUND({qty} * {unit_price}, 2)"),
      ColumnSpec("stock_status", ColumnType.COMPUTED, formula = "IF({qty} < 5, 'МАЛО', 'В НАЛИЧИИ')"),
    )
    sqliteEngine.createTable(fileName, "products", prodCols)
    val p1 = UUID.randomUUID().toString()
    val p2 = UUID.randomUUID().toString()
    val p3 = UUID.randomUUID().toString()
    sqliteEngine.replaceTableRows(
      fileName,
      "products",
      prodCols,
      listOf(
        mapOf(
          "id" to p1,
          "sku" to "TSD-400",
          "title" to "Терминал сбора данных Zebra",
          "category_id" to catElectronics,
          "barcode" to "4607001234567",
          "qty" to "8",
          "unit_price" to "28500",
        ),
        mapOf(
          "id" to p2,
          "sku" to "LBL-5840",
          "title" to "Термоэтикетки 58x40 (рулон)",
          "category_id" to catPackaging,
          "barcode" to "WHM-LBL-5840",
          "qty" to "3",
          "unit_price" to "420",
        ),
        mapOf(
          "id" to p3,
          "sku" to "PRT-9100",
          "title" to "Сетевой принтер этикеток LAN",
          "category_id" to catTools,
          "barcode" to "QR-PRT-9100-A1",
          "qty" to "6",
          "unit_price" to "14900",
        ),
      ),
      clearExisting = true,
    )

    val orderCols = listOf(
      ColumnSpec("id", ColumnType.UUID, isPrimaryKey = true, autoGenerateUuid = true, isNotNull = true),
      ColumnSpec("product_id", ColumnType.UUID, referencesTable = "products", referencesColumn = "id"),
      ColumnSpec("doc_number", ColumnType.TEXT, isNotNull = true),
      ColumnSpec("quantity", ColumnType.INTEGER, defaultValue = "1"),
      ColumnSpec("doc_date", ColumnType.DATE),
      ColumnSpec("confirmed", ColumnType.BOOLEAN, defaultValue = "1"),
    )
    sqliteEngine.createTable(fileName, "shipments", orderCols)
    sqliteEngine.replaceTableRows(
      fileName,
      "shipments",
      orderCols,
      listOf(
        mapOf("id" to UUID.randomUUID().toString(), "product_id" to p1, "doc_number" to "WH-2026-001", "quantity" to "2", "doc_date" to "2026-12-01", "confirmed" to "1"),
        mapOf("id" to UUID.randomUUID().toString(), "product_id" to p2, "doc_number" to "WH-2026-002", "quantity" to "10", "doc_date" to "2026-12-02", "confirmed" to "1"),
      ),
      clearExisting = true,
    )

    // Relationships
    dao.upsertRelationship(
      RelationshipEntity(
        id = "rel_prod_cat",
        databaseId = dbId,
        fromTable = "products",
        fromColumn = "category_id",
        toTable = "categories",
        toColumn = "id",
        cardinality = RelationCardinality.ONE_TO_MANY.name,
      )
    )
    dao.upsertRelationship(
      RelationshipEntity(
        id = "rel_ship_prod",
        databaseId = dbId,
        fromTable = "shipments",
        fromColumn = "product_id",
        toTable = "products",
        toColumn = "id",
        cardinality = RelationCardinality.ONE_TO_MANY.name,
      )
    )

    // CSS Themes
    val cssCobalt = CssSchemaEntity(
      id = "css_cobalt_studio",
      name = "Cobalt Industrial",
      description = "Контрастная тёмно-синяя схема для ТСД и складских форм",
      cssCode = CssThemeParser.buildCss(ParsedCssTheme()),
      updatedAt = now,
    )
    val cssBlueprint = CssSchemaEntity(
      id = "css_blueprint_light",
      name = "Blueprint Paper",
      description = "Светлая инженерная схема с чёткими границами для печати и планшетов",
      cssCode = CssThemeParser.buildCss(
        ParsedCssTheme(
          formBackgroundHex = 0xFFF8FAFC,
          cardBackgroundHex = 0xFFFFFFFF,
          textColorHex = 0xFF0F172A,
          labelColorHex = 0xFF334155,
          inputBackgroundHex = 0xFFF1F5F9,
          borderColorHex = 0xFFCBD5E1,
          accentColorHex = 0xFF0F766E,
          buttonTextColorHex = 0xFFFFFFFF,
          borderRadiusDp = 10,
          borderWidthDp = 1,
          paddingDp = 16,
          gapDp = 10,
          fontSizeSp = 15,
          headerBold = true,
        )
      ),
      updatedAt = now,
    )
    dao.upsertCssSchema(cssCobalt)
    dao.upsertCssSchema(cssBlueprint)

    // Visual Form
    val formFields = listOf(
      FormFieldSpec(columnName = "", label = "Карточка товара (WHM)", widgetType = FormWidgetType.SECTION_HEADER),
      FormFieldSpec(columnName = "id", label = "UUID товара", widgetType = FormWidgetType.UUID_GENERATOR, readOnly = true, widthPercent = 100),
      FormFieldSpec(columnName = "sku", label = "Артикул (SKU)", widgetType = FormWidgetType.TEXT_INPUT, placeholder = "Напр. TSD-400", required = true, widthPercent = 50),
      FormFieldSpec(columnName = "qty", label = "Остаток (шт.)", widgetType = FormWidgetType.NUMBER_INPUT, defaultValue = "1", widthPercent = 50),
      FormFieldSpec(columnName = "title", label = "Наименование", widgetType = FormWidgetType.TEXT_INPUT, placeholder = "Название позиции", required = true),
      FormFieldSpec(columnName = "category_id", label = "Категория", widgetType = FormWidgetType.DROPDOWN_FK, fkTable = "categories", fkColumn = "id"),
      FormFieldSpec(columnName = "barcode", label = "Штрихкод / QR / DataMatrix", widgetType = FormWidgetType.BARCODE_SCAN_INPUT, placeholder = "Сканируйте или введите"),
      FormFieldSpec(columnName = "unit_price", label = "Цена за ед.", widgetType = FormWidgetType.NUMBER_INPUT, defaultValue = "0", widthPercent = 50),
      FormFieldSpec(columnName = "total_value", label = "Сумма (вычисл.)", widgetType = FormWidgetType.COMPUTED_DISPLAY, formula = "ROUND({qty} * {unit_price}, 2)", readOnly = true, widthPercent = 50),
      FormFieldSpec(columnName = "stock_status", label = "Статус запаса", widgetType = FormWidgetType.COMPUTED_DISPLAY, formula = "IF({qty} < 5, 'МАЛО', 'В НАЛИЧИИ')", readOnly = true),
      FormFieldSpec(columnName = "", label = "Сохранить запись в БД", widgetType = FormWidgetType.ACTION_BUTTON),
    )
    dao.upsertForm(
      FormEntity(
        id = "form_product_card",
        name = "Приёмка товара на склад",
        description = "Форма с авто-UUID, сканером штрихкодов, FK-списком категорий и расчётом суммы",
        databaseId = dbId,
        tableName = "products",
        cssSchemaId = cssCobalt.id,
        fieldsJson = JsonSerializers.formFieldsToJson(formFields),
        updatedAt = now,
      )
    )

    // Report
    val starterReport = ReportDefinition(
      id = "rep_stock_valuation",
      name = "Остатки и оценка склада",
      description = "Сводный отчёт по номенклатуре с вычислимыми суммами и QR-меткой",
      databaseId = dbId,
      tableName = "products",
      selectedColumns = listOf("sku", "title", "qty", "unit_price", "total_value", "stock_status"),
      sortColumn = "title",
      sortAscending = true,
      aggregationColumn = "total_value",
      aggregation = ReportAggregation.SUM,
      cssSchemaId = cssBlueprint.id,
      includeQrInHeader = true,
      headerNote = "Сформировано в WHM Maker • Локальный склад",
      updatedAt = now,
    )
    dao.upsertReport(
      ReportEntity(
        id = starterReport.id,
        name = starterReport.name,
        description = starterReport.description,
        databaseId = starterReport.databaseId,
        tableName = starterReport.tableName,
        configJson = JsonSerializers.reportConfigToJson(starterReport),
        updatedAt = now,
      )
    )

    // Default LAN Printer profile
    dao.upsertPrinter(
      PrinterProfileEntity(
        id = "printer_lan_default",
        name = "Сетевой принтер этикеток (RAW 9100)",
        host = "192.168.1.50",
        port = 9100,
        protocol = PrinterProtocol.TCP_RAW_TEXT.name,
        isDefault = true,
      )
    )

    context.whmPrefs.edit { it[KEY_SEEDED] = true }
  }

  // Database operations
  suspend fun getDatabaseById(id: String): DatabaseProfileEntity? = withContext(Dispatchers.IO) {
    dao.getDatabaseById(id)
  }

  suspend fun getDatabasesSnapshot(): List<DatabaseProfileEntity> = withContext(Dispatchers.IO) {
    dao.getDatabasesSnapshot()
  }

  suspend fun createLocalDatabase(name: String, description: String): DatabaseProfileEntity {
    val id = "db_${UUID.randomUUID().toString().take(8)}"
    val fileName = "${id}.db"
    val entity = DatabaseProfileEntity(
      id = id,
      name = name.trim(),
      description = description.trim(),
      sourceType = DatabaseSourceType.LOCAL_SQLITE.name,
      sqliteFileName = fileName,
      remoteUrl = "",
      authHeader = "",
      remoteResourcePath = "",
      lastSyncAt = System.currentTimeMillis(),
      createdAt = System.currentTimeMillis(),
    )
    // Touch file so it exists
    sqliteEngine.listTables(fileName)
    dao.upsertDatabase(entity)
    return entity
  }

  suspend fun createRemoteDatabase(
    name: String,
    description: String,
    sourceType: DatabaseSourceType,
    remoteUrl: String,
    resourcePath: String,
    authHeader: String,
  ): DatabaseProfileEntity {
    val id = "rdb_${UUID.randomUUID().toString().take(8)}"
    val entity = DatabaseProfileEntity(
      id = id,
      name = name.trim(),
      description = description.trim(),
      sourceType = sourceType.name,
      sqliteFileName = "${id}_cache.db",
      remoteUrl = remoteUrl.trim(),
      authHeader = authHeader.trim(),
      remoteResourcePath = resourcePath.trim(),
      lastSyncAt = 0L,
      createdAt = System.currentTimeMillis(),
    )
    sqliteEngine.listTables(entity.sqliteFileName)
    dao.upsertDatabase(entity)
    return entity
  }

  suspend fun deleteDatabase(profile: DatabaseProfileEntity) {
    sqliteEngine.deleteDatabaseFile(profile.sqliteFileName)
    dao.deleteRelationshipsForDb(profile.id)
    dao.deleteDatabase(profile.id)
  }

  suspend fun listTables(sqliteFileName: String): List<TableSchema> = withContext(Dispatchers.IO) {
    sqliteEngine.listTables(sqliteFileName)
  }

  suspend fun getTableSchema(sqliteFileName: String, tableName: String): TableSchema =
    withContext(Dispatchers.IO) { sqliteEngine.getTableSchema(sqliteFileName, tableName) }

  suspend fun createTable(databaseId: String, sqliteFileName: String, tableName: String, columns: List<ColumnSpec>) =
    withContext(Dispatchers.IO) {
      sqliteEngine.createTable(sqliteFileName, tableName, columns)
      columns.filter { !it.referencesTable.isNullOrBlank() && !it.referencesColumn.isNullOrBlank() }
        .forEach { col ->
          dao.upsertRelationship(
            RelationshipEntity(
              id = UUID.randomUUID().toString(),
              databaseId = databaseId,
              fromTable = tableName,
              fromColumn = col.name,
              toTable = col.referencesTable!!,
              toColumn = col.referencesColumn!!,
              cardinality = RelationCardinality.ONE_TO_MANY.name,
            )
          )
        }
    }

  suspend fun addColumn(databaseId: String, sqliteFileName: String, tableName: String, column: ColumnSpec) =
    withContext(Dispatchers.IO) {
      sqliteEngine.addColumn(sqliteFileName, tableName, column)
      if (!column.referencesTable.isNullOrBlank() && !column.referencesColumn.isNullOrBlank()) {
        dao.upsertRelationship(
          RelationshipEntity(
            id = UUID.randomUUID().toString(),
            databaseId = databaseId,
            fromTable = tableName,
            fromColumn = column.name,
            toTable = column.referencesTable,
            toColumn = column.referencesColumn,
            cardinality = RelationCardinality.ONE_TO_MANY.name,
          )
        )
      }
    }

  suspend fun dropTable(sqliteFileName: String, tableName: String) = withContext(Dispatchers.IO) {
    sqliteEngine.dropTable(sqliteFileName, tableName)
  }

  suspend fun queryRows(sqliteFileName: String, tableName: String): List<Map<String, String>> =
    withContext(Dispatchers.IO) { sqliteEngine.queryRows(sqliteFileName, tableName) }

  suspend fun insertRow(sqliteFileName: String, tableName: String, values: Map<String, String>): Long =
    withContext(Dispatchers.IO) { sqliteEngine.insertRow(sqliteFileName, tableName, values) }

  suspend fun updateRow(sqliteFileName: String, tableName: String, rowId: Long, values: Map<String, String>) =
    withContext(Dispatchers.IO) { sqliteEngine.updateRowByRowId(sqliteFileName, tableName, rowId, values) }

  suspend fun deleteRow(sqliteFileName: String, tableName: String, rowId: Long) =
    withContext(Dispatchers.IO) { sqliteEngine.deleteRowByRowId(sqliteFileName, tableName, rowId) }

  suspend fun executeRawSql(sqliteFileName: String, sql: String): LocalSqliteEngine.SqlExecutionResult =
    withContext(Dispatchers.IO) { sqliteEngine.executeRawSql(sqliteFileName, sql) }

  suspend fun importTabularDataset(
    sqliteFileName: String,
    targetTableName: String,
    dataset: TabularDataset,
    replaceExisting: Boolean,
  ): Int = withContext(Dispatchers.IO) {
    if (dataset.headers.isEmpty()) return@withContext 0
    val existing = sqliteEngine.listTables(sqliteFileName).firstOrNull { it.name.equals(targetTableName, true) }
    val cols = existing?.columns ?: dataset.inferColumns()
    sqliteEngine.replaceTableRows(sqliteFileName, targetTableName, cols, dataset.rows, clearExisting = replaceExisting)
    dataset.rows.size
  }

  // Remote Sync
  suspend fun testRemote(url: String, auth: String): RemoteConnectionTestResult =
    remoteClient.testConnection(url, auth)

  /** Синхронизирует (Pull) данные из Google Таблицы/Документа или REST API в локальный SQLite-кэш. */
  suspend fun syncPullRemote(profile: DatabaseProfileEntity, targetTableName: String): Int =
    withContext(Dispatchers.IO) {
      val sourceType = runCatching { DatabaseSourceType.valueOf(profile.sourceType) }
        .getOrDefault(DatabaseSourceType.REMOTE_REST)
      if (sourceType == DatabaseSourceType.GOOGLE_SHEET) {
        val dataset = remoteClient.fetchGoogleDocOrSheet(profile.remoteUrl)
        val count = importTabularDataset(profile.sqliteFileName, targetTableName, dataset, replaceExisting = true)
        dao.upsertDatabase(profile.copy(lastSyncAt = System.currentTimeMillis()))
        count
      } else {
        val (cols, rows) = remoteClient.pullJsonTable(profile.remoteUrl, profile.remoteResourcePath, profile.authHeader)
        if (cols.isNotEmpty()) {
          sqliteEngine.replaceTableRows(profile.sqliteFileName, targetTableName, cols, rows, clearExisting = true)
        }
        dao.upsertDatabase(profile.copy(lastSyncAt = System.currentTimeMillis()))
        rows.size
      }
    }

  suspend fun syncPushRemote(profile: DatabaseProfileEntity, tableName: String): String =
    withContext(Dispatchers.IO) {
      val rows = sqliteEngine.queryRows(profile.sqliteFileName, tableName)
      val msg = remoteClient.pushRowsJson(profile.remoteUrl, profile.remoteResourcePath, profile.authHeader, rows)
      dao.upsertDatabase(profile.copy(lastSyncAt = System.currentTimeMillis()))
      msg
    }

  // Relationships
  suspend fun addRelationship(rel: TableRelationship) {
    dao.upsertRelationship(
      RelationshipEntity(
        id = rel.id,
        databaseId = rel.databaseId,
        fromTable = rel.fromTable,
        fromColumn = rel.fromColumn,
        toTable = rel.toTable,
        toColumn = rel.toColumn,
        cardinality = rel.cardinality.name,
      )
    )
  }

  suspend fun deleteRelationship(id: String) = dao.deleteRelationship(id)

  // Forms & CSS
  suspend fun saveForm(form: FormDefinition) {
    dao.upsertForm(
      FormEntity(
        id = form.id,
        name = form.name,
        description = form.description,
        databaseId = form.databaseId,
        tableName = form.tableName,
        cssSchemaId = form.cssSchemaId,
        fieldsJson = JsonSerializers.formFieldsToJson(form.fields),
        updatedAt = System.currentTimeMillis(),
      )
    )
  }

  suspend fun deleteForm(id: String) = dao.deleteForm(id)

  suspend fun saveCssSchema(schema: CssSchemaEntity) {
    dao.upsertCssSchema(schema.copy(updatedAt = System.currentTimeMillis()))
  }

  suspend fun deleteCssSchema(id: String) = dao.deleteCssSchema(id)

  // Reports
  suspend fun saveReport(report: ReportDefinition) {
    dao.upsertReport(
      ReportEntity(
        id = report.id,
        name = report.name,
        description = report.description,
        databaseId = report.databaseId,
        tableName = report.tableName,
        configJson = JsonSerializers.reportConfigToJson(report),
        updatedAt = System.currentTimeMillis(),
      )
    )
  }

  suspend fun deleteReport(id: String) = dao.deleteReport(id)

  // Printers
  suspend fun savePrinter(printer: PrinterProfile) {
    dao.upsertPrinter(
      PrinterProfileEntity(
        id = printer.id,
        name = printer.name,
        host = printer.host,
        port = printer.port,
        protocol = printer.protocol.name,
        isDefault = printer.isDefault,
      )
    )
  }

  suspend fun deletePrinter(id: String) = dao.deletePrinter(id)

  // Addon Packaging & Installation
  /** Экспортирует полную конфигурацию (формы, CSS, отчёты, все БД и связи) в единый JSON-пакет. */
  suspend fun exportFullAppPackage(name: String): String = withContext(Dispatchers.IO) {
    val dbs = dao.getDatabasesSnapshot().map { profile ->
      val tables = sqliteEngine.listTables(profile.sqliteFileName).map { schema ->
        val rows = sqliteEngine.queryRows(profile.sqliteFileName, schema.name, limit = 5000)
        TableBackupEntry(schema, rows)
      }
      val rels = dao.getRelationshipsForDb(profile.id).map { r ->
        TableRelationship(
          id = r.id,
          databaseId = r.databaseId,
          fromTable = r.fromTable,
          fromColumn = r.fromColumn,
          toTable = r.toTable,
          toColumn = r.toColumn,
          cardinality = runCatching { RelationCardinality.valueOf(r.cardinality) }
            .getOrDefault(RelationCardinality.ONE_TO_MANY),
        )
      }
      DatabaseBackupEntry(profile, tables, rels)
    }
    PackageInstallerEngine.exportFullConfiguration(
      name = name,
      cssSchemas = dao.getCssSchemasSnapshot(),
      forms = dao.getFormsSnapshot(),
      reports = dao.getReportsSnapshot(),
      databases = dbs,
    )
  }

  /**
   * Устанавливает разобранный пакет `.whmpkg.json`: устанавливает CSS-схемы,
   * при необходимости добавляет недостающие столбцы в целевую таблицу и регистрирует формы/отчёты.
   */
  suspend fun installPackageBundle(
    bundle: ParsedPackageBundle,
    targetDatabaseId: String,
    targetTableName: String,
    autoCreateMissingColumns: Boolean,
  ): String = withContext(Dispatchers.IO) {
    val dbSnapshots = dao.getDatabasesSnapshot()
    val targetDb = dbSnapshots.firstOrNull { it.id == targetDatabaseId }

    // 1. Install CSS schemas
    val cssIdRemap = mutableMapOf<String, String>()
    bundle.cssSchemas.forEach { css ->
      dao.upsertCssSchema(css.copy(updatedAt = System.currentTimeMillis()))
      cssIdRemap[css.id] = css.id
    }

    // 2. If FULL_APP_BACKUP, restore databases & relationships
    if (bundle.manifest.packageType == WhmPackageType.FULL_APP_BACKUP && bundle.databases.isNotEmpty()) {
      bundle.databases.forEach { dbBackup ->
        dao.upsertDatabase(dbBackup.profile)
        dbBackup.tables.forEach { tbl ->
          sqliteEngine.replaceTableRows(
            dbBackup.profile.sqliteFileName,
            tbl.schema.name,
            tbl.schema.columns,
            tbl.rows,
            clearExisting = true,
          )
        }
        dbBackup.relationships.forEach { rel -> addRelationship(rel) }
      }
    }

    // 3. Auto-create missing columns if requested when installing a Form/Report onto a target table
    if (autoCreateMissingColumns && targetDb != null && targetTableName.isNotBlank() && bundle.manifest.requiredColumns.isNotEmpty()) {
      val existingCols = runCatching {
        sqliteEngine.getTableSchema(targetDb.sqliteFileName, targetTableName).columns.map { it.name.lowercase() }
      }.getOrDefault(emptyList())

      if (existingCols.isEmpty()) {
        sqliteEngine.createTable(targetDb.sqliteFileName, targetTableName, bundle.manifest.requiredColumns)
      } else {
        bundle.manifest.requiredColumns.forEach { reqCol ->
          if (reqCol.name.lowercase() !in existingCols) {
            runCatching { sqliteEngine.addColumn(targetDb.sqliteFileName, targetTableName, reqCol) }
          }
        }
      }
    }

    // 4. Install Forms bound to target DB/Table (or original if full backup)
    bundle.forms.forEach { form ->
      val finalDbId = if (bundle.manifest.packageType == WhmPackageType.FULL_APP_BACKUP) form.databaseId else targetDatabaseId.ifBlank { form.databaseId }
      val finalTable = if (bundle.manifest.packageType == WhmPackageType.FULL_APP_BACKUP) form.tableName else targetTableName.ifBlank { form.tableName }
      saveForm(
        form.copy(
          id = if (bundle.manifest.packageType == WhmPackageType.FULL_APP_BACKUP) form.id else UUID.randomUUID().toString(),
          databaseId = finalDbId,
          tableName = finalTable,
          cssSchemaId = cssIdRemap[form.cssSchemaId] ?: form.cssSchemaId,
        )
      )
    }

    // 5. Install Reports bound to target DB/Table
    bundle.reports.forEach { rep ->
      val finalDbId = if (bundle.manifest.packageType == WhmPackageType.FULL_APP_BACKUP) rep.databaseId else targetDatabaseId.ifBlank { rep.databaseId }
      val finalTable = if (bundle.manifest.packageType == WhmPackageType.FULL_APP_BACKUP) rep.tableName else targetTableName.ifBlank { rep.tableName }
      saveReport(
        rep.copy(
          id = if (bundle.manifest.packageType == WhmPackageType.FULL_APP_BACKUP) rep.id else UUID.randomUUID().toString(),
          databaseId = finalDbId,
          tableName = finalTable,
          cssSchemaId = cssIdRemap[rep.cssSchemaId] ?: rep.cssSchemaId,
        )
      )
    }

    // 6. Record in installed_addons log
    dao.upsertInstalledAddon(
      InstalledAddonEntity(
        packageId = bundle.manifest.packageId,
        name = bundle.manifest.name,
        version = bundle.manifest.version,
        author = bundle.manifest.author,
        description = bundle.manifest.description,
        packageType = bundle.manifest.packageType.name,
        targetDatabaseId = targetDatabaseId,
        targetTableName = targetTableName,
        installedAt = System.currentTimeMillis(),
        rawPackageJson = bundle.manifest.rawJson,
      )
    )

    "Пакет «${bundle.manifest.name}» установлен (форм: ${bundle.forms.size}, отчётов: ${bundle.reports.size}, тем CSS: ${bundle.cssSchemas.size}, БД: ${bundle.databases.size})"
  }
}
