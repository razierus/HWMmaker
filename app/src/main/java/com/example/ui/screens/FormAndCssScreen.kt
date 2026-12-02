package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.CssSchemaEntity
import com.example.data.local.DatabaseProfileEntity
import com.example.engine.CssThemeParser
import com.example.engine.FormulaEvaluator
import com.example.engine.ShortcutHelper
import com.example.model.FormDefinition
import com.example.model.FormFieldSpec
import com.example.model.FormWidgetType
import com.example.model.ParsedCssTheme
import com.example.model.TableSchema
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Экран работы с формами и стилями оформления:
 * 1) Визуальный конструктор виджетов формы и привязка к таблице БД.
 * 2) Живой запуск формы (FormRunner) с применением CSS-темы, расчётом формул и 2-колоночной сеткой.
 * 3) Редактор CSS-схем (`.whm-form`, `.whm-card`, `.whm-label`, `.whm-input`, `.whm-button`).
 */
@Composable
fun FormAndCssScreen(
  databases: List<DatabaseProfileEntity>,
  forms: List<FormDefinition>,
  cssSchemas: List<CssSchemaEntity>,
  initialFormId: String?,
  loadTables: suspend (String) -> List<TableSchema>,
  loadTableRows: suspend (String, String) -> List<Map<String, String>>,
  onSaveForm: (FormDefinition) -> Unit,
  onDeleteForm: (String) -> Unit,
  onSaveCss: (CssSchemaEntity) -> Unit,
  onDeleteCss: (String) -> Unit,
  onSubmitFormRow: (databaseId: String, tableName: String, values: Map<String, String>) -> Unit,
  onExportFormAddon: suspend (FormDefinition) -> String,
  onShareAddonJson: (title: String, json: String) -> Unit,
  onRequestBarcodeScan: ((String) -> Unit) -> Unit,
  onNotify: (String) -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var subTab by remember { mutableIntStateOf(if (initialFormId != null) 1 else 0) }
  var selectedFormId by remember { mutableStateOf(initialFormId ?: forms.firstOrNull()?.id) }

  LaunchedEffect(initialFormId) {
    if (initialFormId != null) {
      selectedFormId = initialFormId
      subTab = 1
    }
  }
  LaunchedEffect(forms) {
    if (selectedFormId == null || forms.none { it.id == selectedFormId }) {
      selectedFormId = forms.firstOrNull()?.id
    }
  }

  val activeForm = forms.firstOrNull { it.id == selectedFormId } ?: forms.firstOrNull()

  Column(modifier = Modifier.fillMaxSize()) {
    TabRow(selectedTabIndex = subTab) {
      Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("Конструктор") })
      Tab(selected = subTab == 1, onClick = { subTab = 1 }, text = { Text("Запуск формы") })
      Tab(selected = subTab == 2, onClick = { subTab = 2 }, text = { Text("CSS-схемы") })
    }

    when (subTab) {
      0 -> FormBuilderTab(
        databases = databases,
        forms = forms,
        cssSchemas = cssSchemas,
        activeForm = activeForm,
        loadTables = loadTables,
        onSelectForm = { selectedFormId = it },
        onSaveForm = { saved ->
          onSaveForm(saved)
          selectedFormId = saved.id
        },
        onDeleteForm = onDeleteForm,
        onRunForm = { subTab = 1 },
        onPinShortcut = { form ->
          onNotify(ShortcutHelper.pinFormShortcut(context, form.id, form.name))
        },
        onExportAddon = { form ->
          scope.launch {
            val json = onExportFormAddon(form)
            onShareAddonJson("${form.name}.whmpkg.json", json)
          }
        },
      )

      1 -> FormRunnerTab(
        forms = forms,
        cssSchemas = cssSchemas,
        activeForm = activeForm,
        loadTableRows = loadTableRows,
        onSelectForm = { selectedFormId = it },
        onSubmitRow = onSubmitFormRow,
        onRequestBarcodeScan = onRequestBarcodeScan,
        onNotify = onNotify,
      )

      2 -> CssSchemaEditorTab(
        cssSchemas = cssSchemas,
        onSaveCss = onSaveCss,
        onDeleteCss = onDeleteCss,
      )
    }
  }
}

@Composable
private fun FormBuilderTab(
  databases: List<DatabaseProfileEntity>,
  forms: List<FormDefinition>,
  cssSchemas: List<CssSchemaEntity>,
  activeForm: FormDefinition?,
  loadTables: suspend (String) -> List<TableSchema>,
  onSelectForm: (String) -> Unit,
  onSaveForm: (FormDefinition) -> Unit,
  onDeleteForm: (String) -> Unit,
  onRunForm: () -> Unit,
  onPinShortcut: (FormDefinition) -> Unit,
  onExportAddon: (FormDefinition) -> Unit,
) {
  var editingId by remember(activeForm?.id) { mutableStateOf(activeForm?.id ?: UUID.randomUUID().toString()) }
  var formName by remember(activeForm?.id) { mutableStateOf(activeForm?.name ?: "Новая форма") }
  var formDesc by remember(activeForm?.id) { mutableStateOf(activeForm?.description ?: "") }
  var targetDbId by remember(activeForm?.id, databases) {
    mutableStateOf(activeForm?.databaseId?.takeIf { id -> databases.any { it.id == id } } ?: databases.firstOrNull()?.id.orEmpty())
  }
  var targetTable by remember(activeForm?.id) { mutableStateOf(activeForm?.tableName.orEmpty()) }
  var cssId by remember(activeForm?.id, cssSchemas) {
    mutableStateOf(activeForm?.cssSchemaId?.takeIf { id -> cssSchemas.any { it.id == id } } ?: cssSchemas.firstOrNull()?.id.orEmpty())
  }
  val fields = remember(activeForm?.id) {
    mutableStateListOf<FormFieldSpec>().apply {
      addAll(activeForm?.fields.orEmpty())
    }
  }
  var availableTables by remember { mutableStateOf<List<TableSchema>>(emptyList()) }
  var showAddFieldDialog by remember { mutableStateOf(false) }

  LaunchedEffect(targetDbId) {
    if (targetDbId.isNotBlank()) {
      availableTables = loadTables(targetDbId)
      if (targetTable.isBlank() || availableTables.none { it.name == targetTable }) {
        targetTable = availableTables.firstOrNull()?.name.orEmpty()
      }
    }
  }

  val currentTableSchema = availableTables.firstOrNull { it.name == targetTable }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Сохранённые формы (${forms.size})", style = MaterialTheme.typography.titleMedium)
        FilledTonalButton(
          onClick = {
            editingId = UUID.randomUUID().toString()
            formName = "Новая форма"
            formDesc = ""
            fields.clear()
            fields.add(FormFieldSpec(columnName = "", label = "Новая форма ввода", widgetType = FormWidgetType.SECTION_HEADER))
            fields.add(FormFieldSpec(columnName = "", label = "Сохранить", widgetType = FormWidgetType.ACTION_BUTTON))
          },
          modifier = Modifier.testTag("new_form_btn"),
        ) {
          Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Создать")
        }
      }
      Spacer(Modifier.height(6.dp))
      Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        forms.forEach { f ->
          FilterChip(
            selected = f.id == activeForm?.id && editingId == f.id,
            onClick = { onSelectForm(f.id) },
            label = { Text(f.name) },
          )
        }
      }
    }

    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedTextField(
            value = formName,
            onValueChange = { formName = it },
            label = { Text("Название формы") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = formDesc,
            onValueChange = { formDesc = it },
            label = { Text("Описание") },
            modifier = Modifier.fillMaxWidth(),
          )

          Text("Целевая БД и таблица:", style = MaterialTheme.typography.labelLarge)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            databases.forEach { db ->
              FilterChip(
                selected = targetDbId == db.id,
                onClick = { targetDbId = db.id },
                label = { Text(db.name) },
              )
            }
          }
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            availableTables.forEach { tbl ->
              FilterChip(
                selected = targetTable == tbl.name,
                onClick = { targetTable = tbl.name },
                label = { Text(tbl.name) },
              )
            }
          }

          Text("CSS-схема оформления:", style = MaterialTheme.typography.labelLarge)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            cssSchemas.forEach { css ->
              FilterChip(
                selected = cssId == css.id,
                onClick = { cssId = css.id },
                leadingIcon = { Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(15.dp)) },
                label = { Text(css.name) },
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              enabled = currentTableSchema != null,
              onClick = {
                val cols = currentTableSchema?.columns.orEmpty()
                fields.clear()
                fields.add(FormFieldSpec(columnName = "", label = formName, widgetType = FormWidgetType.SECTION_HEADER))
                cols.forEach { c ->
                  val widget = when {
                    c.type == com.example.model.ColumnType.UUID -> FormWidgetType.UUID_GENERATOR
                    c.type == com.example.model.ColumnType.COMPUTED -> FormWidgetType.COMPUTED_DISPLAY
                    c.type == com.example.model.ColumnType.BARCODE -> FormWidgetType.BARCODE_SCAN_INPUT
                    c.type == com.example.model.ColumnType.BOOLEAN -> FormWidgetType.CHECKBOX
                    c.type == com.example.model.ColumnType.DATE -> FormWidgetType.DATE_PICKER
                    !c.referencesTable.isNullOrBlank() -> FormWidgetType.DROPDOWN_FK
                    c.type == com.example.model.ColumnType.INTEGER || c.type == com.example.model.ColumnType.REAL -> FormWidgetType.NUMBER_INPUT
                    else -> FormWidgetType.TEXT_INPUT
                  }
                  fields.add(
                    FormFieldSpec(
                      columnName = c.name,
                      label = c.name,
                      widgetType = widget,
                      formula = c.formula,
                      fkTable = c.referencesTable,
                      fkColumn = c.referencesColumn,
                      readOnly = c.type == com.example.model.ColumnType.COMPUTED || c.autoGenerateUuid,
                    )
                  )
                }
                fields.add(FormFieldSpec(columnName = "", label = "Сохранить запись", widgetType = FormWidgetType.ACTION_BUTTON))
              },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Авто из таблицы")
            }

            FilledTonalButton(
              onClick = { showAddFieldDialog = true },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Виджет")
            }
          }
        }
      }
    }

    // Visual Widget List (Reorderable)
    item {
      Text("Визуальные элементы формы (${fields.size})", style = MaterialTheme.typography.titleMedium)
    }

    items(fields.size) { index ->
      val f = fields[index]
      Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.padding(10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(f.label, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              WhmBadgeChip(f.widgetType.displayLabel)
              if (f.columnName.isNotBlank()) {
                WhmBadgeChip("col: ${f.columnName}", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
              }
              WhmBadgeChip("${f.widthPercent}%", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
            }
            if (f.formula.isNotBlank()) {
              Text("f(x) = ${f.formula}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            }
          }
          IconButton(onClick = {
            fields[index] = f.copy(widthPercent = if (f.widthPercent == 100) 50 else 100)
          }) {
            Text(if (f.widthPercent == 100) "1/1" else "1/2", style = MaterialTheme.typography.labelMedium)
          }
          IconButton(
            enabled = index > 0,
            onClick = {
              val item = fields.removeAt(index)
              fields.add(index - 1, item)
            },
          ) { Icon(Icons.Default.ArrowUpward, contentDescription = "Вверх", modifier = Modifier.size(18.dp)) }
          IconButton(
            enabled = index < fields.lastIndex,
            onClick = {
              val item = fields.removeAt(index)
              fields.add(index + 1, item)
            },
          ) { Icon(Icons.Default.ArrowDownward, contentDescription = "Вниз", modifier = Modifier.size(18.dp)) }
          IconButton(onClick = { fields.removeAt(index) }) {
            Icon(Icons.Default.Delete, contentDescription = "Удалить", modifier = Modifier.size(18.dp))
          }
        }
      }
    }

    // Actions bar
    item {
      val builtForm = FormDefinition(
        id = editingId,
        name = formName.ifBlank { "Форма" },
        description = formDesc,
        databaseId = targetDbId,
        tableName = targetTable,
        cssSchemaId = cssId,
        fields = fields.toList(),
      )
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(
            onClick = { onSaveForm(builtForm) },
            modifier = Modifier.weight(1f).testTag("save_form_btn"),
          ) {
            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Сохранить")
          }
          FilledTonalButton(
            onClick = {
              onSaveForm(builtForm)
              onRunForm()
            },
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Открыть форму")
          }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(
            onClick = { onPinShortcut(builtForm) },
            modifier = Modifier.weight(1f).testTag("pin_form_shortcut_btn"),
          ) {
            Icon(Icons.Default.PushPin, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Ярлык на экран")
          }
          OutlinedButton(
            onClick = { onExportAddon(builtForm) },
            modifier = Modifier.weight(1f).testTag("export_form_addon_btn"),
          ) {
            Icon(Icons.Default.Extension, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Аддон .whmpkg")
          }
          if (forms.any { it.id == editingId } && forms.size > 1) {
            IconButton(onClick = { onDeleteForm(editingId) }) {
              Icon(Icons.Default.Delete, contentDescription = "Удалить форму")
            }
          }
        }
      }
    }
  }

  if (showAddFieldDialog) {
    var label by remember { mutableStateOf("") }
    var colName by remember { mutableStateOf(currentTableSchema?.columns?.firstOrNull()?.name.orEmpty()) }
    var widgetType by remember { mutableStateOf(FormWidgetType.TEXT_INPUT) }
    var formula by remember { mutableStateOf("") }

    AlertDialog(
      onDismissRequest = { showAddFieldDialog = false },
      title = { Text("Добавить виджет на форму") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = label,
            onValueChange = { label = it },
            label = { Text("Подпись поля") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          Text("Тип виджета:", style = MaterialTheme.typography.labelMedium)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FormWidgetType.entries.forEach { w ->
              FilterChip(selected = widgetType == w, onClick = { widgetType = w }, label = { Text(w.displayLabel) })
            }
          }
          if (widgetType != FormWidgetType.SECTION_HEADER && widgetType != FormWidgetType.ACTION_BUTTON) {
            val cols = currentTableSchema?.columns.orEmpty()
            if (cols.isNotEmpty()) {
              Text("Привязать к столбцу:", style = MaterialTheme.typography.labelMedium)
              Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                cols.forEach { c ->
                  FilterChip(
                    selected = colName == c.name,
                    onClick = {
                      colName = c.name
                      if (label.isBlank()) label = c.name
                      if (c.formula.isNotBlank()) formula = c.formula
                    },
                    label = { Text(c.name) },
                  )
                }
              }
            } else {
              OutlinedTextField(
                value = colName,
                onValueChange = { colName = it },
                label = { Text("Имя столбца БД") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
          if (widgetType == FormWidgetType.COMPUTED_DISPLAY) {
            OutlinedTextField(
              value = formula,
              onValueChange = { formula = it },
              label = { Text("Формула (напр. {qty} * {unit_price})") },
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            fields.add(
              FormFieldSpec(
                columnName = colName,
                label = label.ifBlank { colName.ifBlank { widgetType.displayLabel } },
                widgetType = widgetType,
                formula = formula,
                readOnly = widgetType == FormWidgetType.COMPUTED_DISPLAY,
              )
            )
            showAddFieldDialog = false
          },
        ) { Text("Добавить") }
      },
      dismissButton = { TextButton(onClick = { showAddFieldDialog = false }) { Text("Отмена") } },
    )
  }
}

/** Исполнитель (раннер) пользовательской формы с применением CSS-схемы и живыми формулами. */
@Composable
private fun FormRunnerTab(
  forms: List<FormDefinition>,
  cssSchemas: List<CssSchemaEntity>,
  activeForm: FormDefinition?,
  loadTableRows: suspend (String, String) -> List<Map<String, String>>,
  onSelectForm: (String) -> Unit,
  onSubmitRow: (String, String, Map<String, String>) -> Unit,
  onRequestBarcodeScan: ((String) -> Unit) -> Unit,
  onNotify: (String) -> Unit,
) {
  if (activeForm == null) {
    Box(Modifier.fillMaxSize().padding(16.dp)) {
      EmptyStateCard(
        title = "Нет доступных форм",
        message = "Создайте форму в конструкторе или установите аддон из раздела «Аддоны».",
      )
    }
    return
  }

  val cssEntity = cssSchemas.firstOrNull { it.id == activeForm.cssSchemaId }
  val parsedTheme = remember(cssEntity?.cssCode) {
    CssThemeParser.parse(cssEntity?.cssCode.orEmpty())
  }
  val formValues = remember(activeForm.id) {
    mutableMapOf<String, String>().apply {
      activeForm.fields.forEach { f ->
        if (f.columnName.isNotBlank()) {
          this[f.columnName] = when (f.widgetType) {
            FormWidgetType.UUID_GENERATOR -> UUID.randomUUID().toString()
            FormWidgetType.DATE_PICKER -> SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            FormWidgetType.CHECKBOX -> f.defaultValue.ifBlank { "1" }
            else -> f.defaultValue
          }
        }
      }
    }
  }
  var revision by remember(activeForm.id) { mutableIntStateOf(0) }
  var fkOptionsMap by remember { mutableStateOf<Map<String, List<Pair<String, String>>>>(emptyMap()) }

  LaunchedEffect(activeForm.id, activeForm.databaseId) {
    val loaded = mutableMapOf<String, List<Pair<String, String>>>()
    activeForm.fields.filter { it.widgetType == FormWidgetType.DROPDOWN_FK && !it.fkTable.isNullOrBlank() }
      .forEach { f ->
        val rows = loadTableRows(activeForm.databaseId, f.fkTable!!)
        val fkKey = f.fkColumn ?: "id"
        loaded[f.id] = rows.map { r ->
          val keyVal = r[fkKey] ?: ""
          val display = r["name"] ?: r["title"] ?: r["sku"] ?: keyVal
          keyVal to display
        }
      }
    fkOptionsMap = loaded
  }

  val bgColor = Color(parsedTheme.formBackgroundHex)
  val cardColor = Color(parsedTheme.cardBackgroundHex)
  val textColor = Color(parsedTheme.textColorHex)
  val labelColor = Color(parsedTheme.labelColorHex)
  val inputBgColor = Color(parsedTheme.inputBackgroundHex)
  val borderColor = Color(parsedTheme.borderColorHex)
  val accentColor = Color(parsedTheme.accentColorHex)
  val btnTextColor = Color(parsedTheme.buttonTextColorHex)
  val radius = parsedTheme.borderRadiusDp.dp

  // Явно задаём цвета полей ввода из CSS-схемы, чтобы текст не сливался при смене темы приложения
  val cssInputColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = textColor,
    unfocusedTextColor = textColor,
    focusedContainerColor = inputBgColor,
    unfocusedContainerColor = inputBgColor,
    focusedBorderColor = accentColor,
    unfocusedBorderColor = borderColor,
    focusedLabelColor = labelColor,
    unfocusedLabelColor = labelColor,
    focusedPlaceholderColor = labelColor.copy(alpha = 0.7f),
    unfocusedPlaceholderColor = labelColor.copy(alpha = 0.7f),
    focusedTrailingIconColor = accentColor,
    unfocusedTrailingIconColor = labelColor,
    cursorColor = accentColor,
  )

  // Группируем соседние поля с шириной 50% попарно в горизонтальные строки
  val fieldRows = remember(activeForm.fields) {
    val result = mutableListOf<List<FormFieldSpec>>()
    var i = 0
    while (i < activeForm.fields.size) {
      val current = activeForm.fields[i]
      val next = activeForm.fields.getOrNull(i + 1)
      val canPairCurrent = current.widthPercent <= 50 &&
        current.widgetType != FormWidgetType.SECTION_HEADER &&
        current.widgetType != FormWidgetType.ACTION_BUTTON
      val canPairNext = next != null && next.widthPercent <= 50 &&
        next.widgetType != FormWidgetType.SECTION_HEADER &&
        next.widgetType != FormWidgetType.ACTION_BUTTON
      if (canPairCurrent && canPairNext && next != null) {
        result.add(listOf(current, next))
        i += 2
      } else {
        result.add(listOf(current))
        i += 1
      }
    }
    result
  }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .background(bgColor),
    contentPadding = PaddingValues(parsedTheme.paddingDp.dp),
    verticalArrangement = Arrangement.spacedBy(parsedTheme.gapDp.dp),
  ) {
    item {
      Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        forms.forEach { f ->
          FilterChip(
            selected = f.id == activeForm.id,
            onClick = { onSelectForm(f.id) },
            label = { Text(f.name) },
          )
        }
      }
    }

    item {
      val currentMap = remember(activeForm.id, revision) { formValues.toMap() }
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(radius))
          .background(cardColor)
          .border(parsedTheme.borderWidthDp.dp, borderColor, RoundedCornerShape(radius))
          .padding(parsedTheme.paddingDp.dp),
        verticalArrangement = Arrangement.spacedBy(parsedTheme.gapDp.dp),
      ) {
        fieldRows.forEach { rowFields ->
          if (rowFields.size == 2) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(parsedTheme.gapDp.dp),
              verticalAlignment = Alignment.Top,
            ) {
              rowFields.forEach { field ->
                Box(modifier = Modifier.weight(1f)) {
                  RenderRunnerField(
                    field = field,
                    activeForm = activeForm,
                    parsedTheme = parsedTheme,
                    formValues = formValues,
                    currentMap = currentMap,
                    fkOptionsMap = fkOptionsMap,
                    inputColors = cssInputColors,
                    textColor = textColor,
                    labelColor = labelColor,
                    accentColor = accentColor,
                    btnTextColor = btnTextColor,
                    onRevisionIncrement = { revision++ },
                    onSubmitRow = onSubmitRow,
                    onRequestBarcodeScan = onRequestBarcodeScan,
                    onNotify = onNotify,
                  )
                }
              }
            }
          } else {
            RenderRunnerField(
              field = rowFields.first(),
              activeForm = activeForm,
              parsedTheme = parsedTheme,
              formValues = formValues,
              currentMap = currentMap,
              fkOptionsMap = fkOptionsMap,
              inputColors = cssInputColors,
              textColor = textColor,
              labelColor = labelColor,
              accentColor = accentColor,
              btnTextColor = btnTextColor,
              onRevisionIncrement = { revision++ },
              onSubmitRow = onSubmitRow,
              onRequestBarcodeScan = onRequestBarcodeScan,
              onNotify = onNotify,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun RenderRunnerField(
  field: FormFieldSpec,
  activeForm: FormDefinition,
  parsedTheme: ParsedCssTheme,
  formValues: MutableMap<String, String>,
  currentMap: Map<String, String>,
  fkOptionsMap: Map<String, List<Pair<String, String>>>,
  inputColors: TextFieldColors,
  textColor: Color,
  labelColor: Color,
  accentColor: Color,
  btnTextColor: Color,
  onRevisionIncrement: () -> Unit,
  onSubmitRow: (String, String, Map<String, String>) -> Unit,
  onRequestBarcodeScan: ((String) -> Unit) -> Unit,
  onNotify: (String) -> Unit,
) {
  val radius = parsedTheme.borderRadiusDp.dp
  when (field.widgetType) {
    FormWidgetType.SECTION_HEADER -> {
      Text(
        text = field.label,
        color = textColor,
        fontSize = (parsedTheme.fontSizeSp + 4).sp,
        fontWeight = if (parsedTheme.headerBold) FontWeight.Bold else FontWeight.SemiBold,
      )
    }

    FormWidgetType.COMPUTED_DISPLAY -> {
      val computed = FormulaEvaluator.evaluate(field.formula, currentMap)
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(radius))
          .background(accentColor.copy(alpha = 0.14f))
          .border(1.dp, accentColor.copy(alpha = 0.5f), RoundedCornerShape(radius))
          .padding(12.dp),
      ) {
        Text(field.label, color = labelColor, fontSize = 12.sp)
        Text(computed, color = textColor, fontSize = (parsedTheme.fontSizeSp + 2).sp, fontWeight = FontWeight.Bold)
      }
    }

    FormWidgetType.CHECKBOX -> {
      val checked = (formValues[field.columnName] ?: "0").let { it == "1" || it.equals("true", true) }
      Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
          checked = checked,
          onCheckedChange = {
            formValues[field.columnName] = if (it) "1" else "0"
            onRevisionIncrement()
          },
        )
        Text(field.label, color = textColor, fontSize = parsedTheme.fontSizeSp.sp)
      }
    }

    FormWidgetType.DROPDOWN_FK -> {
      val options = fkOptionsMap[field.id].orEmpty()
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(field.label, color = labelColor, fontSize = 13.sp)
        if (options.isEmpty()) {
          OutlinedTextField(
            value = formValues[field.columnName] ?: "",
            onValueChange = { formValues[field.columnName] = it; onRevisionIncrement() },
            placeholder = { Text("Введите FK вручную") },
            colors = inputColors,
            modifier = Modifier.fillMaxWidth(),
          )
        } else {
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            options.forEach { (idVal, titleVal) ->
              FilterChip(
                selected = formValues[field.columnName] == idVal,
                onClick = { formValues[field.columnName] = idVal; onRevisionIncrement() },
                label = { Text(titleVal) },
              )
            }
          }
        }
      }
    }

    FormWidgetType.ACTION_BUTTON -> {
      Button(
        onClick = {
          val missing = activeForm.fields
            .filter { it.required && it.columnName.isNotBlank() && formValues[it.columnName].isNullOrBlank() }
            .map { it.label }
          if (missing.isNotEmpty()) {
            onNotify("Заполните обязательные поля: ${missing.joinToString(", ")}")
            return@Button
          }
          onSubmitRow(activeForm.databaseId, activeForm.tableName, formValues.toMap())
          // Генерируем свежий UUID для следующей записи
          activeForm.fields.forEach { f ->
            if (f.widgetType == FormWidgetType.UUID_GENERATOR && f.columnName.isNotBlank()) {
              formValues[f.columnName] = UUID.randomUUID().toString()
            }
          }
          onRevisionIncrement()
        },
        colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = btnTextColor),
        shape = RoundedCornerShape(radius),
        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("submit_dynamic_form_btn"),
      ) {
        Text(field.label, fontWeight = FontWeight.Bold)
      }
    }

    else -> {
      val value = formValues[field.columnName] ?: ""
      val labelText = if (field.required) "${field.label} *" else field.label
      OutlinedTextField(
        value = value,
        onValueChange = {
          formValues[field.columnName] = it
          onRevisionIncrement()
        },
        label = { Text(labelText) },
        placeholder = if (field.placeholder.isNotBlank()) ({ Text(field.placeholder) }) else null,
        singleLine = true,
        colors = inputColors,
        trailingIcon = {
          when (field.widgetType) {
            FormWidgetType.UUID_GENERATOR -> IconButton(onClick = {
              formValues[field.columnName] = UUID.randomUUID().toString()
              onRevisionIncrement()
            }) {
              Icon(Icons.Default.AutoAwesome, contentDescription = "Новый UUID")
            }
            FormWidgetType.DATE_PICKER -> IconButton(onClick = {
              formValues[field.columnName] = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
              onRevisionIncrement()
            }) {
              Icon(Icons.Default.AutoAwesome, contentDescription = "Текущая дата и время")
            }
            FormWidgetType.BARCODE_SCAN_INPUT -> IconButton(onClick = {
              onRequestBarcodeScan { scanned ->
                formValues[field.columnName] = scanned
                onRevisionIncrement()
              }
            }) {
              Icon(Icons.Default.QrCodeScanner, contentDescription = "Сканировать")
            }
            else -> {}
          }
        },
        modifier = Modifier.fillMaxWidth(),
      )
    }
  }
}

/** Визуальный и текстовый редактор CSS-схем оформления форм и печатных отчётов. */
@Composable
private fun CssSchemaEditorTab(
  cssSchemas: List<CssSchemaEntity>,
  onSaveCss: (CssSchemaEntity) -> Unit,
  onDeleteCss: (String) -> Unit,
) {
  var selectedId by remember { mutableStateOf(cssSchemas.firstOrNull()?.id) }
  var isCreatingNew by remember { mutableStateOf(false) }

  LaunchedEffect(cssSchemas) {
    if (!isCreatingNew && (selectedId == null || cssSchemas.none { it.id == selectedId })) {
      selectedId = cssSchemas.firstOrNull()?.id
    }
  }

  val activeCss = if (isCreatingNew) null else cssSchemas.firstOrNull { it.id == selectedId }

  var name by remember(activeCss?.id, isCreatingNew) {
    mutableStateOf(activeCss?.name ?: "Custom CSS ${cssSchemas.size + 1}")
  }
  var cssCode by remember(activeCss?.id, isCreatingNew) {
    mutableStateOf(
      activeCss?.cssCode ?: CssThemeParser.buildCss(
        ParsedCssTheme(
          formBackgroundHex = 0xFF1E1B4B,
          cardBackgroundHex = 0xFF312E81,
          accentColorHex = 0xFF14B8A6,
          borderRadiusDp = 16,
        )
      )
    )
  }
  val parsed = remember(cssCode) { CssThemeParser.parse(cssCode) }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Схемы оформления (CSS)", style = MaterialTheme.typography.titleMedium)
        FilledTonalButton(onClick = {
          isCreatingNew = true
          selectedId = "css_${UUID.randomUUID().toString().take(8)}"
          name = "Custom CSS ${cssSchemas.size + 1}"
          cssCode = CssThemeParser.buildCss(
            ParsedCssTheme(
              formBackgroundHex = 0xFF1E1B4B,
              cardBackgroundHex = 0xFF312E81,
              accentColorHex = 0xFF14B8A6,
              borderRadiusDp = 16,
            )
          )
        }) {
          Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Новая тема")
        }
      }
      Spacer(Modifier.height(6.dp))
      Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        cssSchemas.forEach { css ->
          FilterChip(
            selected = !isCreatingNew && css.id == activeCss?.id,
            onClick = {
              isCreatingNew = false
              selectedId = css.id
            },
            label = { Text(css.name) },
          )
        }
      }
    }

    // Карточка живого предпросмотра CSS-темы
    item {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(parsed.borderRadiusDp.dp))
          .background(Color(parsed.formBackgroundHex))
          .padding(parsed.paddingDp.dp),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(parsed.borderRadiusDp.dp))
            .background(Color(parsed.cardBackgroundHex))
            .border(parsed.borderWidthDp.dp, Color(parsed.borderColorHex), RoundedCornerShape(parsed.borderRadiusDp.dp))
            .padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text("Предпросмотр CSS-темы", color = Color(parsed.textColorHex), fontWeight = FontWeight.Bold, fontSize = (parsed.fontSizeSp + 2).sp)
          Text("Метка поля (.whm-label)", color = Color(parsed.labelColorHex), fontSize = parsed.fontSizeSp.sp)
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(parsed.borderRadiusDp.dp))
              .background(Color(parsed.inputBackgroundHex))
              .border(1.dp, Color(parsed.borderColorHex), RoundedCornerShape(parsed.borderRadiusDp.dp))
              .padding(10.dp),
          ) {
            Text("Пример ввода (.whm-input)", color = Color(parsed.textColorHex))
          }
          Button(
            onClick = {},
            colors = ButtonDefaults.buttonColors(containerColor = Color(parsed.accentColorHex), contentColor = Color(parsed.buttonTextColorHex)),
            shape = RoundedCornerShape(parsed.borderRadiusDp.dp),
          ) {
            Text("Кнопка (.whm-button)")
          }
        }
      }
    }

    // Визуальные настройки + редактор CSS-правил
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Название CSS-схемы") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          Text("Акцентный цвет (.whm-button):", style = MaterialTheme.typography.labelMedium)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0xFF2563EB, 0xFF0D9488, 0xFFD97706, 0xFFDC2626, 0xFF7C3AED, 0xFF059669).forEach { hex ->
              Box(
                modifier = Modifier
                  .size(34.dp)
                  .clip(RoundedCornerShape(8.dp))
                  .background(Color(hex))
                  .border(
                    if (parsed.accentColorHex == hex) 3.dp else 1.dp,
                    MaterialTheme.colorScheme.onSurface,
                    RoundedCornerShape(8.dp),
                  )
                  .clickable {
                    cssCode = CssThemeParser.buildCss(parsed.copy(accentColorHex = hex))
                  }
              )
            }
          }
          Text("Скругление углов: ${parsed.borderRadiusDp}px", style = MaterialTheme.typography.labelMedium)
          Slider(
            value = parsed.borderRadiusDp.toFloat(),
            onValueChange = { r ->
              cssCode = CssThemeParser.buildCss(parsed.copy(borderRadiusDp = r.toInt()))
            },
            valueRange = 0f..28f,
          )
          OutlinedTextField(
            value = cssCode,
            onValueChange = { cssCode = it },
            label = { Text("CSS-код (.whm-form, .whm-card, .whm-input, .whm-button)") },
            minLines = 8,
            textStyle = MaterialTheme.typography.labelMedium,
            modifier = Modifier.fillMaxWidth().testTag("css_code_editor"),
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = {
                val saveId = selectedId ?: "css_${UUID.randomUUID().toString().take(8)}"
                onSaveCss(
                  CssSchemaEntity(
                    id = saveId,
                    name = name.ifBlank { "CSS Тема" },
                    description = "Пользовательская CSS-схема",
                    cssCode = cssCode,
                    updatedAt = System.currentTimeMillis(),
                  )
                )
                isCreatingNew = false
                selectedId = saveId
              },
              modifier = Modifier.weight(1f).testTag("save_css_btn"),
            ) {
              Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Сохранить CSS")
            }
            if (activeCss != null && cssSchemas.size > 1) {
              IconButton(onClick = { onDeleteCss(activeCss.id) }) {
                Icon(Icons.Default.Delete, contentDescription = "Удалить CSS")
              }
            }
          }
        }
      }
    }
  }
}
