package com.example.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.example.engine.FormulaEvaluator
import com.example.model.ColumnSpec
import com.example.model.ColumnType
import com.example.model.TableSchema
import java.io.File
import java.util.UUID

/**
 * Движок работы с пользовательскими локальными базами SQLite.
 * Каждая БД хранится в отдельном `.db` файле внутри каталога `files/user_databases`.
 * Дополнительные метаданные столбцов (UUID-автогенерация, формулы COMPUTED, внешние ключи)
 * сохраняются в служебной таблице `_whm_column_meta` внутри той же базы.
 */
class LocalSqliteEngine(private val context: Context) {

  private val dbDir: File by lazy {
    File(context.filesDir, "user_databases").apply { mkdirs() }
  }

  /** Возвращает безопасный путь к файлу SQLite на диске приложения. */
  fun getDatabaseFile(sqliteFileName: String): File {
    val safeName = sqliteFileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
    val finalName = if (safeName.endsWith(".db")) safeName else "$safeName.db"
    return File(dbDir, finalName)
  }

  private fun openDb(sqliteFileName: String): SQLiteDatabase {
    val file = getDatabaseFile(sqliteFileName)
    val db = SQLiteDatabase.openOrCreateDatabase(file, null)
    ensureMetaTable(db)
    return db
  }

  /** Создаёт служебную таблицу метаданных столбцов, если она ещё не существует. */
  private fun ensureMetaTable(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE IF NOT EXISTS _whm_column_meta (
        table_name TEXT NOT NULL,
        col_name TEXT NOT NULL,
        col_type TEXT NOT NULL,
        is_pk INTEGER NOT NULL DEFAULT 0,
        auto_uuid INTEGER NOT NULL DEFAULT 0,
        is_not_null INTEGER NOT NULL DEFAULT 0,
        default_val TEXT NOT NULL DEFAULT '',
        formula TEXT NOT NULL DEFAULT '',
        ref_table TEXT,
        ref_col TEXT,
        col_order INTEGER NOT NULL DEFAULT 0,
        PRIMARY KEY (table_name, col_name)
      )
      """.trimIndent()
    )
  }

  fun deleteDatabaseFile(sqliteFileName: String) {
    val file = getDatabaseFile(sqliteFileName)
    if (file.exists()) file.delete()
  }

  /** Возвращает схемы всех пользовательских таблиц (исключая системные и служебные). */
  fun listTables(sqliteFileName: String): List<TableSchema> {
    val db = openDb(sqliteFileName)
    return db.use { database ->
      val names = mutableListOf<String>()
      database.rawQuery(
        "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%' AND name != '_whm_column_meta' ORDER BY name",
        null
      ).use { cursor ->
        while (cursor.moveToNext()) {
          names.add(cursor.getString(0))
        }
      }
      names.map { tableName -> getTableSchemaInternal(database, tableName) }
    }
  }

  fun getTableSchema(sqliteFileName: String, tableName: String): TableSchema {
    val db = openDb(sqliteFileName)
    return db.use { getTableSchemaInternal(it, tableName) }
  }

  /** Собирает схему таблицы из `PRAGMA table_info`, метаданных `_whm_column_meta` и виртуальных полей COMPUTED. */
  private fun getTableSchemaInternal(db: SQLiteDatabase, tableName: String): TableSchema {
    val metaMap = mutableMapOf<String, ColumnSpec>()
    val metaOrdered = mutableListOf<ColumnSpec>()
    db.rawQuery(
      "SELECT col_name, col_type, is_pk, auto_uuid, is_not_null, default_val, formula, ref_table, ref_col FROM _whm_column_meta WHERE table_name = ? ORDER BY col_order ASC",
      arrayOf(tableName)
    ).use { c ->
      while (c.moveToNext()) {
        val colName = c.getString(0)
        val type = runCatching { ColumnType.valueOf(c.getString(1)) }.getOrDefault(ColumnType.TEXT)
        val spec = ColumnSpec(
          name = colName,
          type = type,
          isPrimaryKey = c.getInt(2) == 1,
          autoGenerateUuid = c.getInt(3) == 1,
          isNotNull = c.getInt(4) == 1,
          defaultValue = c.getString(5) ?: "",
          formula = c.getString(6) ?: "",
          referencesTable = c.getString(7),
          referencesColumn = c.getString(8),
        )
        metaMap[colName] = spec
        metaOrdered.add(spec)
      }
    }

    val physicalCols = mutableListOf<ColumnSpec>()
    val safeTable = quoteIdent(tableName)
    db.rawQuery("PRAGMA table_info($safeTable)", null).use { c ->
      while (c.moveToNext()) {
        val name = c.getString(1)
        val sqlType = (c.getString(2) ?: "TEXT").uppercase()
        val notNull = c.getInt(3) == 1
        val defVal = c.getString(4) ?: ""
        val pk = c.getInt(5) > 0
        val meta = metaMap[name]
        physicalCols.add(
          meta ?: ColumnSpec(
            name = name,
            type = inferTypeFromSql(name, sqlType),
            isPrimaryKey = pk,
            autoGenerateUuid = name.equals("uuid", true) || (pk && sqlType == "TEXT"),
            isNotNull = notNull,
            defaultValue = defVal,
          )
        )
      }
    }

    // Добавляем виртуальные вычислимые столбцы (COMPUTED), которые не хранятся физически в таблице
    val computedCols = metaOrdered.filter { it.type == ColumnType.COMPUTED && physicalCols.none { p -> p.name == it.name } }
    val allCols = physicalCols + computedCols

    var rowCount = 0
    runCatching {
      db.rawQuery("SELECT COUNT(*) FROM $safeTable", null).use { c ->
        if (c.moveToFirst()) rowCount = c.getInt(0)
      }
    }
    return TableSchema(name = tableName, columns = allCols, rowCount = rowCount)
  }

  /** Создаёт новую таблицу SQLite и сохраняет расширенные метаданные столбцов (UUID, формулы, FK). */
  fun createTable(sqliteFileName: String, tableName: String, columns: List<ColumnSpec>) {
    val db = openDb(sqliteFileName)
    db.use { database ->
      createTableInternal(database, tableName, columns)
    }
  }

  /** Внутренняя реализация создания таблицы в уже открытом соединении (без повторного openDb). */
  private fun createTableInternal(database: SQLiteDatabase, tableName: String, columns: List<ColumnSpec>) {
    require(tableName.isNotBlank()) { "Имя таблицы не может быть пустым" }
    require(columns.isNotEmpty()) { "Добавьте хотя бы один столбец" }

    val physicalCols = columns.filter { it.type != ColumnType.COMPUTED }
    require(physicalCols.isNotEmpty()) { "Нужен хотя бы один хранимый столбец" }

    val colDefs = physicalCols.joinToString(", ") { col ->
      val sb = StringBuilder()
      sb.append(quoteIdent(col.name)).append(" ").append(col.type.sqlType)
      if (col.isPrimaryKey) {
        sb.append(" PRIMARY KEY")
        if (col.type == ColumnType.INTEGER && !col.autoGenerateUuid) {
          sb.append(" AUTOINCREMENT")
        }
      }
      if (col.isNotNull && !col.isPrimaryKey) {
        sb.append(" NOT NULL")
      }
      if (col.defaultValue.isNotBlank() && !col.autoGenerateUuid) {
        val esc = col.defaultValue.replace("'", "''")
        sb.append(" DEFAULT '$esc'")
      }
      sb.toString()
    }

    val fkDefs = physicalCols
      .filter { !it.referencesTable.isNullOrBlank() && !it.referencesColumn.isNullOrBlank() }
      .joinToString(", ") { col ->
        "FOREIGN KEY(${quoteIdent(col.name)}) REFERENCES ${quoteIdent(col.referencesTable!!)}(${quoteIdent(col.referencesColumn!!)})"
      }

    val fullDef = if (fkDefs.isNotEmpty()) "$colDefs, $fkDefs" else colDefs
    database.execSQL("CREATE TABLE IF NOT EXISTS ${quoteIdent(tableName)} ($fullDef)")

    saveColumnMetadata(database, tableName, columns)
  }

  /** Добавляет физический или виртуальный (COMPUTED) столбец в существующую таблицу. */
  fun addColumn(sqliteFileName: String, tableName: String, column: ColumnSpec) {
    val db = openDb(sqliteFileName)
    db.use { database ->
      if (!tableExists(database, tableName)) {
        throw IllegalStateException("Таблица «$tableName» не найдена в базе данных")
      }
      if (column.type != ColumnType.COMPUTED) {
        val defClause = if (column.defaultValue.isNotBlank()) {
          " DEFAULT '${column.defaultValue.replace("'", "''")}'"
        } else ""
        database.execSQL(
          "ALTER TABLE ${quoteIdent(tableName)} ADD COLUMN ${quoteIdent(column.name)} ${column.type.sqlType}$defClause"
        )
      }
      val existing = getTableSchemaInternal(database, tableName).columns.toMutableList()
      if (existing.none { it.name.equals(column.name, ignoreCase = true) }) {
        existing.add(column)
      }
      saveColumnMetadata(database, tableName, existing)
    }
  }

  fun updateComputedOrMetaColumn(sqliteFileName: String, tableName: String, column: ColumnSpec) {
    val db = openDb(sqliteFileName)
    db.use { database ->
      val existing = getTableSchemaInternal(database, tableName).columns.toMutableList()
      val idx = existing.indexOfFirst { it.name.equals(column.name, ignoreCase = true) }
      if (idx >= 0) existing[idx] = column else existing.add(column)
      saveColumnMetadata(database, tableName, existing)
    }
  }

  fun dropTable(sqliteFileName: String, tableName: String) {
    val db = openDb(sqliteFileName)
    db.use { database ->
      database.execSQL("DROP TABLE IF EXISTS ${quoteIdent(tableName)}")
      database.delete("_whm_column_meta", "table_name = ?", arrayOf(tableName))
    }
  }

  private fun saveColumnMetadata(db: SQLiteDatabase, tableName: String, columns: List<ColumnSpec>) {
    db.delete("_whm_column_meta", "table_name = ?", arrayOf(tableName))
    columns.forEachIndexed { index, col ->
      val cv = ContentValues().apply {
        put("table_name", tableName)
        put("col_name", col.name)
        put("col_type", col.type.name)
        put("is_pk", if (col.isPrimaryKey) 1 else 0)
        put("auto_uuid", if (col.autoGenerateUuid) 1 else 0)
        put("is_not_null", if (col.isNotNull) 1 else 0)
        put("default_val", col.defaultValue)
        put("formula", col.formula)
        put("ref_table", col.referencesTable)
        put("ref_col", col.referencesColumn)
        put("col_order", index)
      }
      db.insertWithOnConflict("_whm_column_meta", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }
  }

  private fun tableExists(db: SQLiteDatabase, tableName: String): Boolean {
    db.rawQuery(
      "SELECT 1 FROM sqlite_master WHERE type='table' AND name = ? LIMIT 1",
      arrayOf(tableName)
    ).use { cursor ->
      return cursor.moveToFirst()
    }
  }

  /** Читает строки таблицы и на лету вычисляет все поля типа `COMPUTED`. */
  fun queryRows(
    sqliteFileName: String,
    tableName: String,
    limit: Int = 500,
  ): List<Map<String, String>> {
    val db = openDb(sqliteFileName)
    return db.use { database ->
      if (!tableExists(database, tableName)) return@use emptyList()
      val schema = getTableSchemaInternal(database, tableName)
      val computedCols = schema.columns.filter { it.type == ColumnType.COMPUTED }
      val rows = mutableListOf<Map<String, String>>()
      database.rawQuery(
        "SELECT rowid AS _whm_rowid, * FROM ${quoteIdent(tableName)} LIMIT ?",
        arrayOf(limit.toString())
      ).use { cursor ->
        val colNames = cursor.columnNames
        while (cursor.moveToNext()) {
          val row = linkedMapOf<String, String>()
          for (i in colNames.indices) {
            val name = colNames[i]
            val value = when (cursor.getType(i)) {
              android.database.Cursor.FIELD_TYPE_NULL -> ""
              android.database.Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(i).toString()
              android.database.Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(i).toString()
              android.database.Cursor.FIELD_TYPE_BLOB -> "[BLOB]"
              else -> cursor.getString(i) ?: ""
            }
            row[name] = value
          }
          // Вычисляем формулы последовательно, чтобы одно вычислимое поле могло ссылаться на предыдущее
          for (comp in computedCols) {
            row[comp.name] = FormulaEvaluator.evaluate(comp.formula, row)
          }
          rows.add(row)
        }
      }
      rows
    }
  }

  /** Вставляет новую запись, автоматически генерируя UUID для соответствующих столбцов. */
  fun insertRow(
    sqliteFileName: String,
    tableName: String,
    values: Map<String, String>,
  ): Long {
    val db = openDb(sqliteFileName)
    return db.use { database ->
      if (!tableExists(database, tableName)) {
        throw IllegalStateException("Таблица «$tableName» не найдена в базе данных")
      }
      val schema = getTableSchemaInternal(database, tableName)
      val cv = ContentValues()
      for (col in schema.columns) {
        if (col.type == ColumnType.COMPUTED) continue
        val incoming = values[col.name]?.trim()
        when {
          col.type == ColumnType.UUID && (incoming.isNullOrEmpty() && (col.autoGenerateUuid || col.isPrimaryKey)) -> {
            cv.put(col.name, UUID.randomUUID().toString())
          }
          col.isPrimaryKey && col.type == ColumnType.INTEGER && incoming.isNullOrEmpty() -> {
            // Значение сгенерируется через SQLite AUTOINCREMENT
          }
          incoming != null -> {
            putTypedValue(cv, col, incoming)
          }
          col.defaultValue.isNotBlank() -> {
            putTypedValue(cv, col, col.defaultValue)
          }
        }
      }
      if (cv.size() == 0) {
        val fallbackCol = schema.columns.firstOrNull { it.type != ColumnType.COMPUTED }?.name
        database.insertOrThrow(quoteIdent(tableName), fallbackCol, cv)
      } else {
        database.insertOrThrow(quoteIdent(tableName), null, cv)
      }
    }
  }

  fun updateRowByRowId(
    sqliteFileName: String,
    tableName: String,
    rowId: Long,
    values: Map<String, String>,
  ): Int {
    val db = openDb(sqliteFileName)
    return db.use { database ->
      if (!tableExists(database, tableName)) return@use 0
      val schema = getTableSchemaInternal(database, tableName)
      val cv = ContentValues()
      for (col in schema.columns) {
        if (col.type == ColumnType.COMPUTED) continue
        if (values.containsKey(col.name)) {
          putTypedValue(cv, col, values[col.name] ?: "")
        }
      }
      if (cv.size() == 0) return@use 0
      database.update(quoteIdent(tableName), cv, "rowid = ?", arrayOf(rowId.toString()))
    }
  }

  fun deleteRowByRowId(sqliteFileName: String, tableName: String, rowId: Long): Int {
    val db = openDb(sqliteFileName)
    return db.use { database ->
      if (!tableExists(database, tableName)) return@use 0
      database.delete(quoteIdent(tableName), "rowid = ?", arrayOf(rowId.toString()))
    }
  }

  /**
   * Пакетно записывает строки в таблицу (используется при импорте CSV/ODS/Google,
   * синхронизации с REST API и восстановлении резервных копий `.whmpkg`).
   */
  fun replaceTableRows(
    sqliteFileName: String,
    tableName: String,
    columns: List<ColumnSpec>,
    rows: List<Map<String, String>>,
    clearExisting: Boolean = false,
  ) {
    val db = openDb(sqliteFileName)
    db.use { database ->
      if (!tableExists(database, tableName)) {
        createTableInternal(database, tableName, columns)
      }
      database.beginTransaction()
      try {
        if (clearExisting) {
          database.delete(quoteIdent(tableName), null, null)
        }
        val physicalCols = columns.filter { it.type != ColumnType.COMPUTED }
        for (row in rows) {
          val cv = ContentValues()
          for (col in physicalCols) {
            val raw = row[col.name] ?: ""
            if (col.type == ColumnType.UUID && raw.isBlank() && (col.autoGenerateUuid || col.isPrimaryKey)) {
              cv.put(col.name, UUID.randomUUID().toString())
            } else if (!(col.isPrimaryKey && col.type == ColumnType.INTEGER && raw.isBlank())) {
              putTypedValue(cv, col, raw)
            }
          }
          if (cv.size() > 0) {
            database.insertWithOnConflict(quoteIdent(tableName), null, cv, SQLiteDatabase.CONFLICT_REPLACE)
          }
        }
        database.setTransactionSuccessful()
      } finally {
        database.endTransaction()
      }
    }
  }

  data class SqlExecutionResult(
    val columns: List<String>,
    val rows: List<Map<String, String>>,
    val message: String,
    val isError: Boolean = false,
  )

  /** Выполняет произвольный SQL-запрос из встроенной SQL-консоли. */
  fun executeRawSql(sqliteFileName: String, sql: String): SqlExecutionResult {
    val trimmed = sql.trim()
    if (trimmed.isEmpty()) {
      return SqlExecutionResult(emptyList(), emptyList(), "Пустой SQL-запрос", isError = true)
    }
    val db = openDb(sqliteFileName)
    return db.use { database ->
      try {
        val upper = trimmed.uppercase()
        if (upper.startsWith("SELECT") || upper.startsWith("PRAGMA") || upper.startsWith("WITH") || upper.startsWith("EXPLAIN")) {
          val rows = mutableListOf<Map<String, String>>()
          var cols = emptyList<String>()
          database.rawQuery(trimmed, null).use { cursor ->
            cols = cursor.columnNames.toList()
            while (cursor.moveToNext()) {
              val map = linkedMapOf<String, String>()
              for (i in cols.indices) {
                map[cols[i]] = when (cursor.getType(i)) {
                  android.database.Cursor.FIELD_TYPE_NULL -> ""
                  android.database.Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(i).toString()
                  android.database.Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(i).toString()
                  else -> cursor.getString(i) ?: ""
                }
              }
              rows.add(map)
            }
          }
          SqlExecutionResult(cols, rows, "Найдено строк: ${rows.size}")
        } else {
          database.execSQL(trimmed)
          SqlExecutionResult(emptyList(), emptyList(), "SQL выполнен успешно")
        }
      } catch (e: Exception) {
        SqlExecutionResult(emptyList(), emptyList(), e.message ?: "Ошибка SQL", isError = true)
      }
    }
  }

  private fun putTypedValue(cv: ContentValues, col: ColumnSpec, raw: String) {
    when (col.type) {
      ColumnType.INTEGER -> cv.put(col.name, raw.toLongOrNull() ?: 0L)
      ColumnType.REAL -> cv.put(col.name, raw.replace(',', '.').toDoubleOrNull() ?: 0.0)
      ColumnType.BOOLEAN -> {
        val b = raw.equals("true", true) || raw == "1" || raw.equals("да", true)
        cv.put(col.name, if (b) 1 else 0)
      }
      else -> cv.put(col.name, raw)
    }
  }

  private fun inferTypeFromSql(name: String, sqlType: String): ColumnType = when {
    name.contains("uuid", ignoreCase = true) -> ColumnType.UUID
    name.contains("barcode", ignoreCase = true) || name.contains("qr", ignoreCase = true) -> ColumnType.BARCODE
    sqlType.contains("INT") -> ColumnType.INTEGER
    sqlType.contains("REAL") || sqlType.contains("FLOAT") || sqlType.contains("DOUBLE") -> ColumnType.REAL
    sqlType.contains("BOOL") -> ColumnType.BOOLEAN
    else -> ColumnType.TEXT
  }

  private fun quoteIdent(ident: String): String =
    "\"${ident.replace("\"", "\"\"")}\""
}
