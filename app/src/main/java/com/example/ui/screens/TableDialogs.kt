package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.engine.FormulaEvaluator
import com.example.model.ColumnSpec
import com.example.model.ColumnType
import com.example.model.DatabaseSourceType
import com.example.model.TableSchema
import java.util.UUID

/** Диалог создания новой локальной SQLite БД или подключения к удалённому REST/Google источнику. */
@Composable
fun CreateDatabaseDialog(
  onDismiss: () -> Unit,
  onCreateLocal: (name: String, desc: String) -> Unit,
  onCreateRemote: (name: String, desc: String, type: DatabaseSourceType, url: String, resource: String, auth: String) -> Unit,
  onTestRemote: (url: String, auth: String) -> Unit,
  testResultText: String?,
) {
  var name by remember { mutableStateOf("") }
  var description by remember { mutableStateOf("") }
  var sourceType by remember { mutableStateOf(DatabaseSourceType.LOCAL_SQLITE) }
  var remoteUrl by remember { mutableStateOf("https://") }
  var resourcePath by remember { mutableStateOf("") }
  var authHeader by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Новая база данных") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          DatabaseSourceType.entries.forEach { t ->
            FilterChip(
              selected = sourceType == t,
              onClick = { sourceType = t },
              label = { Text(t.displayLabel) },
            )
          }
        }
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Название БД") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("new_db_name_input"),
        )
        OutlinedTextField(
          value = description,
          onValueChange = { description = it },
          label = { Text("Описание") },
          modifier = Modifier.fillMaxWidth(),
        )
        if (sourceType != DatabaseSourceType.LOCAL_SQLITE) {
          OutlinedTextField(
            value = remoteUrl,
            onValueChange = { remoteUrl = it },
            label = {
              Text(
                if (sourceType == DatabaseSourceType.GOOGLE_SHEET) "Ссылка на Google Таблицу / Документ"
                else "URL REST / PostgREST / API"
              )
            },
            modifier = Modifier.fillMaxWidth(),
          )
          if (sourceType == DatabaseSourceType.REMOTE_REST) {
            OutlinedTextField(
              value = resourcePath,
              onValueChange = { resourcePath = it },
              label = { Text("Ресурс / таблица (напр. products)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = authHeader,
              onValueChange = { authHeader = it },
              label = { Text("Токен / Заголовок (Bearer ... или X-Api-Key: ...)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
              onClick = { onTestRemote(remoteUrl, authHeader) },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text("Проверить соединение")
            }
            if (!testResultText.isNullOrBlank()) {
              Text(testResultText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        enabled = name.isNotBlank(),
        onClick = {
          if (sourceType == DatabaseSourceType.LOCAL_SQLITE) {
            onCreateLocal(name, description)
          } else {
            onCreateRemote(name, description, sourceType, remoteUrl, resourcePath, authHeader)
          }
          onDismiss()
        },
        modifier = Modifier.testTag("confirm_create_db_btn"),
      ) { Text("Создать") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Отмена") }
    },
  )
}

/** Диалог визуального конструирования новой таблицы с поддержкой UUID, вычисляемых полей и связей FK. */
@Composable
fun CreateTableDialog(
  existingTables: List<TableSchema>,
  onDismiss: () -> Unit,
  onCreateTable: (tableName: String, columns: List<ColumnSpec>) -> Unit,
) {
  var tableName by remember { mutableStateOf("") }
  val columns = remember {
    mutableStateListOf(
      ColumnSpec("id", ColumnType.UUID, isPrimaryKey = true, autoGenerateUuid = true, isNotNull = true),
      ColumnSpec("name", ColumnType.TEXT, isNotNull = true),
    )
  }
  var newColName by remember { mutableStateOf("") }
  var newColType by remember { mutableStateOf(ColumnType.TEXT) }
  var newColFormula by remember { mutableStateOf("") }
  var newColRefTable by remember { mutableStateOf("") }
  var newColRefCol by remember { mutableStateOf("") }
  var autoUuid by remember { mutableStateOf(true) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Конструктор таблицы") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = tableName,
          onValueChange = { tableName = it },
          label = { Text("Имя таблицы (лат. без пробелов)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("new_table_name_input"),
        )
        Text("Столбцы (${columns.size}):", style = MaterialTheme.typography.labelLarge)
        columns.forEachIndexed { idx, col ->
          Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  "${col.name} (${col.type.displayLabel})${if (col.isPrimaryKey) " [PK]" else ""}",
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = FontWeight.Medium,
                )
                if (col.formula.isNotBlank()) {
                  Text("f(x) = ${col.formula}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                }
                if (!col.referencesTable.isNullOrBlank()) {
                  Text("FK → ${col.referencesTable}.${col.referencesColumn}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                }
              }
              if (columns.size > 1) {
                IconButton(onClick = { columns.removeAt(idx) }) {
                  Icon(Icons.Default.Delete, contentDescription = "Удалить столбец")
                }
              }
            }
          }
        }

        Spacer(Modifier.height(4.dp))
        Text("Добавить столбец:", style = MaterialTheme.typography.labelLarge)
        OutlinedTextField(
          value = newColName,
          onValueChange = { newColName = it },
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
              selected = newColType == t,
              onClick = { newColType = t },
              label = { Text(t.displayLabel) },
            )
          }
        }
        if (newColType == ColumnType.UUID) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = autoUuid, onCheckedChange = { autoUuid = it })
            Text("Автогенерация UUID при вставке", style = MaterialTheme.typography.bodyMedium)
          }
        }
        if (newColType == ColumnType.COMPUTED) {
          OutlinedTextField(
            value = newColFormula,
            onValueChange = { newColFormula = it },
            label = { Text("Формула (напр. ROUND({qty}*{price}, 2))") },
            modifier = Modifier.fillMaxWidth(),
          )
        }
        if (existingTables.isNotEmpty() && newColType != ColumnType.COMPUTED) {
          Text("Внешний ключ (опционально):", style = MaterialTheme.typography.labelSmall)
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            FilterChip(
              selected = newColRefTable.isEmpty(),
              onClick = { newColRefTable = ""; newColRefCol = "" },
              label = { Text("Нет связи") },
            )
            existingTables.forEach { tbl ->
              FilterChip(
                selected = newColRefTable == tbl.name,
                onClick = {
                  newColRefTable = tbl.name
                  newColRefCol = tbl.columns.firstOrNull { it.isPrimaryKey }?.name ?: tbl.columns.firstOrNull()?.name.orEmpty()
                },
                label = { Text("→ ${tbl.name}") },
              )
            }
          }
        }
        OutlinedButton(
          enabled = newColName.isNotBlank(),
          onClick = {
            columns.add(
              ColumnSpec(
                name = newColName.trim(),
                type = newColType,
                autoGenerateUuid = newColType == ColumnType.UUID && autoUuid,
                formula = if (newColType == ColumnType.COMPUTED) newColFormula else "",
                referencesTable = newColRefTable.takeIf { it.isNotBlank() },
                referencesColumn = newColRefCol.takeIf { it.isNotBlank() },
              )
            )
            newColName = ""
            newColFormula = ""
          },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(Icons.Default.Add, contentDescription = null)
          Spacer(Modifier.width(6.dp))
          Text("Добавить столбец")
        }
      }
    },
    confirmButton = {
      Button(
        enabled = tableName.isNotBlank() && columns.isNotEmpty(),
        onClick = {
          onCreateTable(tableName.trim(), columns.toList())
          onDismiss()
        },
        modifier = Modifier.testTag("confirm_create_table_btn"),
      ) { Text("Создать таблицу") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
  )
}

/**
 * Диалог добавления или редактирования строки таблицы:
 * автоматически подставляет UUID, пересчитывает `COMPUTED` поля на лету и поддерживает сканер ШК.
 */
@Composable
fun RowEditorDialog(
  schema: TableSchema,
  initialRow: Map<String, String>?,
  onDismiss: () -> Unit,
  onSave: (Map<String, String>) -> Unit,
  onRequestScan: ((String) -> Unit) -> Unit,
) {
  val values = remember(schema.name, initialRow) {
    mutableMapOf<String, String>().apply {
      schema.columns.forEach { col ->
        val existing = initialRow?.get(col.name)
        this[col.name] = when {
          existing != null -> existing
          col.type == ColumnType.UUID && (col.autoGenerateUuid || col.isPrimaryKey) -> UUID.randomUUID().toString()
          else -> col.defaultValue
        }
      }
    }
  }
  var revision by remember { mutableStateOf(0) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (initialRow == null) "Новая запись: ${schema.name}" else "Редактировать запись") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        // Trigger recomposition on revision
        val currentMap = remember(revision) { values.toMap() }
        schema.columns.forEach { col ->
          if (col.type == ColumnType.COMPUTED) {
            val computed = FormulaEvaluator.evaluate(col.formula, currentMap)
            Surface(
              color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
              shape = MaterialTheme.shapes.small,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(10.dp)) {
                Text("${col.name} (вычисл.): $computed", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("f(x) = ${col.formula}", style = MaterialTheme.typography.labelSmall)
              }
            }
          } else {
            val currentVal = values[col.name] ?: ""
            OutlinedTextField(
              value = currentVal,
              onValueChange = {
                values[col.name] = it
                revision++
              },
              label = { Text("${col.name} (${col.type.displayLabel})") },
              singleLine = true,
              trailingIcon = {
                when (col.type) {
                  ColumnType.UUID -> IconButton(onClick = {
                    values[col.name] = UUID.randomUUID().toString()
                    revision++
                  }) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = "Сгенерировать UUID")
                  }
                  ColumnType.BARCODE -> IconButton(onClick = {
                    onRequestScan { scanned ->
                      values[col.name] = scanned
                      revision++
                    }
                  }) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = "Сканировать штрихкод")
                  }
                  else -> {}
                }
              },
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(values.toMap())
          onDismiss()
        },
        modifier = Modifier.testTag("save_row_btn"),
      ) { Text("Сохранить") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
  )
}
