package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DatabaseProfileEntity
import com.example.data.local.LocalSqliteEngine
import com.example.engine.RemoteConnectionTestResult
import com.example.engine.ShortcutHelper
import com.example.model.ColumnSpec
import com.example.model.ColumnType
import com.example.model.DatabaseSourceType
import com.example.model.TableSchema

/**
 * Главный экран управления базами данных, таблицами и строками:
 * выбор локальной/удалённой БД, просмотр записей, схема столбцов (UUID, FK, f(x)),
 * импорт/экспорт (CSV, LibreOffice .ods, Google Docs/Sheets) и встроенная SQL-консоль.
 */
@Composable
fun DatabasesScreen(
  databases: List<DatabaseProfileEntity>,
  selectedDatabaseId: String?,
  tables: List<TableSchema>,
  selectedTableName: String?,
  tableRows: List<Map<String, String>>,
  sqlResult: LocalSqliteEngine.SqlExecutionResult?,
  remoteTestResult: RemoteConnectionTestResult?,
  onSelectDatabase: (String) -> Unit,
  onSelectTable: (String) -> Unit,
  onCreateLocalDb: (String, String) -> Unit,
  onCreateRemoteDb: (String, String, DatabaseSourceType, String, String, String) -> Unit,
  onDeleteDb: (DatabaseProfileEntity) -> Unit,
  onTestRemote: (String, String) -> Unit,
  onSyncPullRemote: (DatabaseProfileEntity, String) -> Unit,
  onSyncPushRemote: (DatabaseProfileEntity, String) -> Unit,
  onCreateTable: (String, List<ColumnSpec>) -> Unit,
  onAddColumn: (String, ColumnSpec) -> Unit,
  onDropTable: (String) -> Unit,
  onInsertRow: (String, String, Map<String, String>) -> Unit,
  onUpdateRow: (String, Long, Map<String, String>) -> Unit,
  onDeleteRow: (String, Long) -> Unit,
  onExecuteSql: (String) -> Unit,
  onExportUri: (Uri, String) -> Unit,
  onImportUri: (Uri, String, String) -> Unit,
  onImportGoogleUrl: (String, String) -> Unit,
  onShareGoogle: (Boolean) -> Unit,
  onOpenRelationships: () -> Unit,
  onRequestBarcodeScan: ((String) -> Unit) -> Unit,
  onNotify: (String) -> Unit,
) {
  val context = LocalContext.current
  val currentDb = databases.firstOrNull { it.id == selectedDatabaseId }
  val currentSchema = tables.firstOrNull { it.name == selectedTableName }

  var showCreateDbDialog by remember { mutableStateOf(false) }
  var showCreateTableDialog by remember { mutableStateOf(false) }
  var showAddComputedDialog by remember { mutableStateOf(false) }
  var editingRow by remember { mutableStateOf<Map<String, String>?>(null) }
  var showRowEditor by remember { mutableStateOf(false) }
  var activeSubTab by remember { mutableIntStateOf(0) }

  var pendingExportFormat by remember { mutableStateOf("csv") }
  val exportLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("*/*")
  ) { uri ->
    if (uri != null) onExportUri(uri, pendingExportFormat)
  }

  var pendingImportFormat by remember { mutableStateOf("csv") }
  var importTargetTable by remember { mutableStateOf("") }
  val importLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument()
  ) { uri ->
    if (uri != null) {
      val target = importTargetTable.ifBlank { selectedTableName ?: "imported_table" }
      onImportUri(uri, target, pendingImportFormat)
    }
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      WorkbenchHeroBanner(
        title = "WHM Базы данных",
        subtitle = "Локальные SQLite и удалённые REST/Google источники • UUID • f(x)",
      )
    }

    // Databases Strip
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Базы данных (${databases.size})", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(
            onClick = onOpenRelationships,
            modifier = Modifier.testTag("open_er_btn"),
          ) {
            Icon(Icons.Default.AccountTree, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Связи")
          }
          Button(
            onClick = { showCreateDbDialog = true },
            modifier = Modifier.testTag("create_db_btn"),
          ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("БД")
          }
        }
      }
      Spacer(Modifier.height(8.dp))
      Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        databases.forEach { db ->
          val selected = db.id == selectedDatabaseId
          FilterChip(
            selected = selected,
            onClick = { onSelectDatabase(db.id) },
            leadingIcon = {
              Icon(
                Icons.Default.Storage,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
            },
            label = { Text(db.name) },
          )
        }
      }
    }

    // Active DB Details + Remote Sync + Shortcut
    if (currentDb != null) {
      item {
        val srcType = runCatching { DatabaseSourceType.valueOf(currentDb.sourceType) }
          .getOrDefault(DatabaseSourceType.LOCAL_SQLITE)
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(currentDb.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (currentDb.description.isNotBlank()) {
                  Text(currentDb.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
              }
              Row {
                IconButton(
                  onClick = {
                    val msg = ShortcutHelper.pinDatabaseShortcut(context, currentDb.id, currentDb.name)
                    onNotify(msg)
                  },
                  modifier = Modifier.testTag("pin_db_shortcut_btn"),
                ) {
                  Icon(Icons.Default.PushPin, contentDescription = "Ярлык БД на рабочий стол")
                }
                if (databases.size > 1) {
                  IconButton(onClick = { onDeleteDb(currentDb) }) {
                    Icon(Icons.Default.Delete, contentDescription = "Удалить БД")
                  }
                }
              }
            }

            Row(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              WhmBadgeChip(srcType.displayLabel)
              WhmBadgeChip(
                text = "Таблиц: ${tables.size}",
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
              )
            }

            if (srcType != DatabaseSourceType.LOCAL_SQLITE) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                FilledTonalButton(
                  onClick = {
                    val tbl = selectedTableName ?: currentDb.remoteResourcePath.ifBlank { "remote_data" }
                    onSyncPullRemote(currentDb, tbl)
                  },
                  modifier = Modifier.weight(1f),
                ) {
                  Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Загрузить")
                }
                if (srcType == DatabaseSourceType.REMOTE_REST && selectedTableName != null) {
                  OutlinedButton(
                    onClick = { onSyncPushRemote(currentDb, selectedTableName) },
                    modifier = Modifier.weight(1f),
                  ) {
                    Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Отправить")
                  }
                }
              }
            }
          }
        }
      }

      // Tables Strip
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Таблицы", style = MaterialTheme.typography.titleMedium)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (selectedTableName != null) {
              IconButton(
                onClick = {
                  val msg = ShortcutHelper.pinTableShortcut(context, currentDb.id, selectedTableName)
                  onNotify(msg)
                },
                modifier = Modifier.testTag("pin_table_shortcut_btn"),
              ) {
                Icon(Icons.Default.PushPin, contentDescription = "Ярлык таблицы на экран")
              }
            }
            FilledTonalButton(
              onClick = { showCreateTableDialog = true },
              modifier = Modifier.testTag("create_table_btn"),
            ) {
              Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Новая таблица")
            }
          }
        }
        Spacer(Modifier.height(6.dp))
        if (tables.isEmpty()) {
          EmptyStateCard(
            title = "В этой БД пока нет таблиц",
            message = "Создайте таблицу с UUID и вычислимыми полями или импортируйте CSV / LibreOffice (.ods) / Google Таблицы.",
            actionLabel = "Создать таблицу",
            onAction = { showCreateTableDialog = true },
          )
        } else {
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            tables.forEach { tbl ->
              FilterChip(
                selected = tbl.name == selectedTableName,
                onClick = { onSelectTable(tbl.name) },
                label = { Text("${tbl.name} (${tbl.rowCount})") },
              )
            }
          }
        }
      }

      // Sub-tabs for active table / DB
      item {
        TabRow(selectedTabIndex = activeSubTab) {
          Tab(selected = activeSubTab == 0, onClick = { activeSubTab = 0 }, text = { Text("Данные") })
          Tab(selected = activeSubTab == 1, onClick = { activeSubTab = 1 }, text = { Text("Поля") })
          Tab(selected = activeSubTab == 2, onClick = { activeSubTab = 2 }, text = { Text("Импорт/Экспорт") })
          Tab(selected = activeSubTab == 3, onClick = { activeSubTab = 3 }, text = { Text("SQL") })
        }
      }

      when (activeSubTab) {
        0 -> {
          if (currentSchema != null) {
            item {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  "Записи: ${tableRows.size}",
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                  onClick = {
                    editingRow = null
                    showRowEditor = true
                  },
                  modifier = Modifier.testTag("add_row_btn"),
                ) {
                  Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Запись")
                }
              }
            }

            if (tableRows.isEmpty()) {
              item {
                EmptyStateCard(
                  title = "Таблица «${currentSchema.name}» пуста",
                  message = "Добавьте новую строку — UUID сгенерируется автоматически, а вычислимые поля пересчитаются на лету.",
                )
              }
            } else {
              items(tableRows, key = { it["_whm_rowid"] ?: it.hashCode().toString() }) { row ->
                val rowId = row["_whm_rowid"]?.toLongOrNull() ?: 0L
                Card(
                  colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                  border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      val firstCol = currentSchema.columns.firstOrNull()
                      val headline = firstCol?.let { row[it.name] }.orEmpty().ifBlank { "#$rowId" }
                      Text(
                        headline,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                      )
                      Row {
                        IconButton(onClick = {
                          editingRow = row
                          showRowEditor = true
                        }) {
                          Icon(Icons.Default.Edit, contentDescription = "Изменить", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onDeleteRow(currentSchema.name, rowId) }) {
                          Icon(Icons.Default.Delete, contentDescription = "Удалить", modifier = Modifier.size(18.dp))
                        }
                      }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    currentSchema.columns.forEach { col ->
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                      ) {
                        Text(
                          text = if (col.type == ColumnType.COMPUTED) "${col.name} [f(x)]" else col.name,
                          style = MaterialTheme.typography.labelMedium,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                          modifier = Modifier.weight(0.42f),
                        )
                        Text(
                          text = row[col.name] ?: "",
                          style = MaterialTheme.typography.bodyMedium,
                          fontWeight = if (col.type == ColumnType.COMPUTED) FontWeight.SemiBold else FontWeight.Normal,
                          color = if (col.type == ColumnType.COMPUTED) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                          maxLines = 2,
                          overflow = TextOverflow.Ellipsis,
                          modifier = Modifier.weight(0.58f),
                        )
                      }
                    }
                  }
                }
              }
            }
          }
        }

        1 -> {
          if (currentSchema != null) {
            item {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                FilledTonalButton(
                  onClick = { showAddComputedDialog = true },
                  modifier = Modifier.weight(1f).testTag("add_computed_col_btn"),
                ) {
                  Icon(Icons.Default.Functions, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("+ Вычислимое / Поле")
                }
                OutlinedButton(
                  onClick = { onDropTable(currentSchema.name) },
                ) {
                  Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Удалить")
                }
              }
            }
            items(currentSchema.columns, key = { it.name }) { col ->
              Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(col.name, style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                      WhmBadgeChip(col.type.displayLabel)
                      if (col.isPrimaryKey) {
                        WhmBadgeChip("PK", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                      }
                      if (col.autoGenerateUuid) {
                        WhmBadgeChip("AUTO-UUID", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                      }
                    }
                  }
                  if (col.formula.isNotBlank()) {
                    Text("Формула: ${col.formula}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                  }
                  if (!col.referencesTable.isNullOrBlank()) {
                    Text("Связь FK → ${col.referencesTable}.${col.referencesColumn}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                  }
                }
              }
            }
          }
        }

        2 -> {
          item {
            ImportExportPanel(
              selectedTableName = selectedTableName,
              onExport = { fmt, fileName ->
                pendingExportFormat = fmt
                exportLauncher.launch(fileName)
              },
              onImport = { fmt, tblName, mimes ->
                pendingImportFormat = fmt
                importTargetTable = tblName
                importLauncher.launch(mimes)
              },
              onImportGoogleUrl = onImportGoogleUrl,
              onShareGoogle = onShareGoogle,
            )
          }
        }

        3 -> {
          item {
            SqlConsolePanel(
              selectedTableName = selectedTableName,
              sqlResult = sqlResult,
              onExecuteSql = onExecuteSql,
            )
          }
        }
      }
    }
  }

  if (showCreateDbDialog) {
    CreateDatabaseDialog(
      onDismiss = { showCreateDbDialog = false },
      onCreateLocal = onCreateLocalDb,
      onCreateRemote = onCreateRemoteDb,
      onTestRemote = onTestRemote,
      testResultText = remoteTestResult?.message,
    )
  }

  if (showCreateTableDialog) {
    CreateTableDialog(
      existingTables = tables,
      onDismiss = { showCreateTableDialog = false },
      onCreateTable = onCreateTable,
    )
  }

  if (showRowEditor && currentSchema != null && currentDb != null) {
    RowEditorDialog(
      schema = currentSchema,
      initialRow = editingRow,
      onDismiss = { showRowEditor = false },
      onSave = { values ->
        val rowId = editingRow?.get("_whm_rowid")?.toLongOrNull()
        if (rowId != null) {
          onUpdateRow(currentSchema.name, rowId, values)
        } else {
          onInsertRow(currentDb.id, currentSchema.name, values)
        }
      },
      onRequestScan = onRequestBarcodeScan,
    )
  }

  if (showAddComputedDialog && currentSchema != null) {
    AddColumnDialog(
      existingTables = tables,
      onDismiss = { showAddComputedDialog = false },
      onAddColumn = { col -> onAddColumn(currentSchema.name, col) },
    )
  }
}

/** Панель импорта и экспорта табличных данных в CSV, LibreOffice .ods и Google Документы/Таблицы. */
@Composable
private fun ImportExportPanel(
  selectedTableName: String?,
  onExport: (format: String, suggestedFileName: String) -> Unit,
  onImport: (format: String, targetTable: String, mimeTypes: Array<String>) -> Unit,
  onImportGoogleUrl: (url: String, targetTable: String) -> Unit,
  onShareGoogle: (asGoogleDocsHtml: Boolean) -> Unit,
) {
  var targetTable by remember(selectedTableName) { mutableStateOf(selectedTableName ?: "") }
  var googleUrl by remember { mutableStateOf("") }

  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Экспорт таблицы «${selectedTableName ?: "—"}»", style = MaterialTheme.typography.titleMedium)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FilledTonalButton(
            enabled = selectedTableName != null,
            onClick = { onExport("csv", "${selectedTableName}.csv") },
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("CSV")
          }
          FilledTonalButton(
            enabled = selectedTableName != null,
            onClick = { onExport("ods", "${selectedTableName}.ods") },
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("LibreOffice .ods")
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            enabled = selectedTableName != null,
            onClick = { onExport("gdoc", "${selectedTableName}_gdoc.html") },
            modifier = Modifier.weight(1f),
          ) {
            Text("Google Doc (.html)")
          }
          OutlinedButton(
            enabled = selectedTableName != null,
            onClick = { onShareGoogle(true) },
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("В Google Доки")
          }
        }
      }
    }

    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Импорт таблиц (CSV, LibreOffice .ods, Google)", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
          value = targetTable,
          onValueChange = { targetTable = it },
          label = { Text("Целевая таблица (новая или существующая)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = { onImport("csv", targetTable, arrayOf("text/*", "text/csv", "text/comma-separated-values")) },
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Файл CSV")
          }
          Button(
            onClick = { onImport("ods", targetTable, arrayOf("application/vnd.oasis.opendocument.spreadsheet", "*/*")) },
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("LibreOffice .ods")
          }
        }
        OutlinedTextField(
          value = googleUrl,
          onValueChange = { googleUrl = it },
          label = { Text("Ссылка на Google Таблицу или Google Документ") },
          placeholder = { Text("https://docs.google.com/spreadsheets/d/...") },
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FilledTonalButton(
            enabled = googleUrl.isNotBlank(),
            onClick = { onImportGoogleUrl(googleUrl, targetTable) },
            modifier = Modifier.weight(1f),
          ) {
            Text("Загрузить по URL")
          }
          OutlinedButton(
            onClick = { onImport("gdoc", targetTable, arrayOf("text/html", "*/*")) },
            modifier = Modifier.weight(1f),
          ) {
            Text("Файл HTML/Doc")
          }
        }
      }
    }
  }
}

/** Интерактивная консоль выполнения произвольных запросов SQLite. */
@Composable
private fun SqlConsolePanel(
  selectedTableName: String?,
  sqlResult: LocalSqliteEngine.SqlExecutionResult?,
  onExecuteSql: (String) -> Unit,
) {
  var sqlText by remember(selectedTableName) {
    mutableStateOf(
      if (selectedTableName != null) "SELECT * FROM \"$selectedTableName\" LIMIT 50;"
      else "SELECT name FROM sqlite_master WHERE type='table';"
    )
  }

  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    OutlinedTextField(
      value = sqlText,
      onValueChange = { sqlText = it },
      label = { Text("SQLite запрос") },
      minLines = 3,
      maxLines = 6,
      textStyle = MaterialTheme.typography.labelMedium,
      modifier = Modifier.fillMaxWidth().testTag("sql_query_input"),
    )
    Button(
      onClick = { onExecuteSql(sqlText) },
      modifier = Modifier.fillMaxWidth().testTag("execute_sql_btn"),
    ) {
      Icon(Icons.Default.Code, contentDescription = null)
      Spacer(Modifier.width(6.dp))
      Text("Выполнить SQL")
    }
    if (sqlResult != null) {
      Card(
        colors = CardDefaults.cardColors(
          containerColor = if (sqlResult.isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surface
        ),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            sqlResult.message,
            style = MaterialTheme.typography.labelLarge,
            color = if (sqlResult.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.primary,
          )
          if (sqlResult.rows.isNotEmpty()) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            ) {
              Row(
                modifier = Modifier
                  .background(MaterialTheme.colorScheme.surfaceVariant)
                  .padding(6.dp),
              ) {
                sqlResult.columns.forEach { col ->
                  Text(
                    col,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(120.dp).padding(horizontal = 4.dp),
                  )
                }
              }
              sqlResult.rows.take(30).forEach { row ->
                Row(
                  modifier = Modifier
                    .border(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    .padding(6.dp),
                ) {
                  sqlResult.columns.forEach { col ->
                    Text(
                      row[col] ?: "",
                      style = MaterialTheme.typography.bodyMedium,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.width(120.dp).padding(horizontal = 4.dp),
                    )
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

/** Диалог добавления нового столбца, включая вычислимые поля `f(x)` и внешние ключи `FK`. */
@Composable
private fun AddColumnDialog(
  existingTables: List<TableSchema>,
  onDismiss: () -> Unit,
  onAddColumn: (ColumnSpec) -> Unit,
) {
  var name by remember { mutableStateOf("") }
  var type by remember { mutableStateOf(ColumnType.COMPUTED) }
  var formula by remember { mutableStateOf("{qty} * {unit_price}") }
  var refTable by remember { mutableStateOf("") }
  var refCol by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Добавить столбец / вычислимое поле") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Имя столбца") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          ColumnType.entries.forEach { t ->
            FilterChip(
              selected = type == t,
              onClick = { type = t },
              label = { Text(t.displayLabel) },
            )
          }
        }
        if (type == ColumnType.COMPUTED) {
          OutlinedTextField(
            value = formula,
            onValueChange = { formula = it },
            label = { Text("Формула f(x)") },
            modifier = Modifier.fillMaxWidth(),
          )
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            listOf("ROUND(x,2)", "IF(a>0,'OK','0')", "UPPER(s)", "UUID()", "NOW()").forEach { ex ->
              WhmBadgeChip(
                text = ex,
                modifier = Modifier.clickable { formula = ex },
              )
            }
          }
        } else if (existingTables.isNotEmpty()) {
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            FilterChip(
              selected = refTable.isEmpty(),
              onClick = { refTable = ""; refCol = "" },
              label = { Text("Без FK") },
            )
            existingTables.forEach { t ->
              FilterChip(
                selected = refTable == t.name,
                onClick = {
                  refTable = t.name
                  refCol = t.columns.firstOrNull { it.isPrimaryKey }?.name ?: t.columns.firstOrNull()?.name.orEmpty()
                },
                label = { Text("FK→${t.name}") },
              )
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        enabled = name.isNotBlank(),
        onClick = {
          onAddColumn(
            ColumnSpec(
              name = name.trim(),
              type = type,
              autoGenerateUuid = type == ColumnType.UUID,
              formula = if (type == ColumnType.COMPUTED) formula else "",
              referencesTable = refTable.takeIf { it.isNotBlank() },
              referencesColumn = refCol.takeIf { it.isNotBlank() },
            )
          )
          onDismiss()
        },
      ) { Text("Добавить") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
  )
}
