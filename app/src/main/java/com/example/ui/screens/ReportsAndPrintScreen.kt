package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CssSchemaEntity
import com.example.data.local.DatabaseProfileEntity
import com.example.engine.BarcodeEngine
import com.example.engine.NetworkPrintEngine
import com.example.engine.ShortcutHelper
import com.example.model.BarcodeFormatType
import com.example.model.PrinterProfile
import com.example.model.PrinterProtocol
import com.example.model.ReportAggregation
import com.example.model.ReportDefinition
import com.example.model.TableSchema
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Экран конструктора отчётов и печати в локальной сети:
 * фильтрация, сортировка, агрегации (COUNT/SUM/AVG/MIN/MAX), QR-заголовок,
 * системная печать Android Print (Wi-Fi/Mopria/PDF) и прямая отправка на TCP-принтер.
 */
@Composable
fun ReportsAndPrintScreen(
  databases: List<DatabaseProfileEntity>,
  reports: List<ReportDefinition>,
  cssSchemas: List<CssSchemaEntity>,
  printers: List<PrinterProfile>,
  discoveredLanIps: List<String>,
  initialReportId: String?,
  loadTables: suspend (String) -> List<TableSchema>,
  loadTableRows: suspend (String, String) -> List<Map<String, String>>,
  computeReport: (ReportDefinition, List<Map<String, String>>) -> Pair<List<Map<String, String>>, String>,
  onSaveReport: (ReportDefinition) -> Unit,
  onDeleteReport: (String) -> Unit,
  onSavePrinter: (PrinterProfile) -> Unit,
  onDeletePrinter: (String) -> Unit,
  onTestPrinter: (String, Int) -> Unit,
  onDiscoverPrinters: () -> Unit,
  onPrintSystem: (ReportDefinition, List<String>, List<Map<String, String>>, String, String) -> Unit,
  onPrintLan: (PrinterProfile, ReportDefinition, List<String>, List<Map<String, String>>, String) -> Unit,
  onExportReportAddon: suspend (ReportDefinition) -> String,
  onShareAddonJson: (String, String) -> Unit,
  onNotify: (String) -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  var selectedReportId by remember { mutableStateOf(initialReportId ?: reports.firstOrNull()?.id) }
  var isCreatingNew by remember { mutableStateOf(false) }

  LaunchedEffect(initialReportId) {
    if (initialReportId != null) {
      isCreatingNew = false
      selectedReportId = initialReportId
    }
  }
  LaunchedEffect(reports) {
    if (!isCreatingNew && (selectedReportId == null || reports.none { it.id == selectedReportId })) {
      selectedReportId = reports.firstOrNull()?.id
    }
  }

  val activeReport = if (isCreatingNew) null else (reports.firstOrNull { it.id == selectedReportId } ?: reports.firstOrNull())

  var editId by remember(activeReport?.id, isCreatingNew) { mutableStateOf(activeReport?.id ?: UUID.randomUUID().toString()) }
  var repName by remember(activeReport?.id, isCreatingNew) { mutableStateOf(activeReport?.name ?: "Отчёт ${reports.size + 1}") }
  var repDbId by remember(activeReport?.id, isCreatingNew, databases) {
    mutableStateOf(activeReport?.databaseId?.takeIf { id -> databases.any { it.id == id } } ?: databases.firstOrNull()?.id.orEmpty())
  }
  var repTable by remember(activeReport?.id, isCreatingNew) { mutableStateOf(activeReport?.tableName.orEmpty()) }
  var selectedCols by remember(activeReport?.id, isCreatingNew) { mutableStateOf(activeReport?.selectedColumns.orEmpty()) }
  var filterCol by remember(activeReport?.id, isCreatingNew) { mutableStateOf(activeReport?.filterColumn.orEmpty()) }
  var filterQuery by remember(activeReport?.id, isCreatingNew) { mutableStateOf(activeReport?.filterQuery.orEmpty()) }
  var sortCol by remember(activeReport?.id, isCreatingNew) { mutableStateOf(activeReport?.sortColumn.orEmpty()) }
  var sortAsc by remember(activeReport?.id, isCreatingNew) { mutableStateOf(activeReport?.sortAscending ?: true) }
  var aggCol by remember(activeReport?.id, isCreatingNew) { mutableStateOf(activeReport?.aggregationColumn.orEmpty()) }
  var aggregation by remember(activeReport?.id, isCreatingNew) { mutableStateOf(activeReport?.aggregation ?: ReportAggregation.COUNT) }
  var includeQr by remember(activeReport?.id, isCreatingNew) { mutableStateOf(activeReport?.includeQrInHeader ?: true) }
  var cssId by remember(activeReport?.id, isCreatingNew) { mutableStateOf(activeReport?.cssSchemaId.orEmpty()) }

  var availableTables by remember { mutableStateOf<List<TableSchema>>(emptyList()) }
  var rawRows by remember { mutableStateOf<List<Map<String, String>>>(emptyList()) }
  var showAddPrinterDialog by remember { mutableStateOf(false) }

  LaunchedEffect(repDbId) {
    if (repDbId.isNotBlank()) {
      availableTables = loadTables(repDbId)
      if (repTable.isBlank() || availableTables.none { it.name == repTable }) {
        repTable = availableTables.firstOrNull()?.name.orEmpty()
      }
    }
  }

  val tableSchema = availableTables.firstOrNull { it.name == repTable }

  LaunchedEffect(repDbId, repTable) {
    if (repDbId.isNotBlank() && repTable.isNotBlank()) {
      rawRows = loadTableRows(repDbId, repTable)
      val schemaCols = tableSchema?.columns?.map { it.name }.orEmpty()
      if (selectedCols.isEmpty() && schemaCols.isNotEmpty()) {
        selectedCols = schemaCols
      }
    }
  }

  val currentReport = ReportDefinition(
    id = editId,
    name = repName.ifBlank { "Отчёт" },
    databaseId = repDbId,
    tableName = repTable,
    selectedColumns = selectedCols.ifEmpty { tableSchema?.columns?.map { it.name }.orEmpty() },
    filterColumn = filterCol,
    filterQuery = filterQuery,
    sortColumn = sortCol,
    sortAscending = sortAsc,
    aggregationColumn = aggCol,
    aggregation = aggregation,
    cssSchemaId = cssId,
    includeQrInHeader = includeQr,
    headerNote = "WHM Maker • Локальный / Сетевой отчёт",
  )

  val (computedRows, summaryText) = remember(currentReport, rawRows) {
    computeReport(currentReport, rawRows)
  }
  val displayHeaders = currentReport.selectedColumns.ifEmpty { tableSchema?.columns?.map { it.name }.orEmpty() }
  val cssCode = cssSchemas.firstOrNull { it.id == cssId }?.cssCode.orEmpty()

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
        Text("Отчёты (${reports.size})", style = MaterialTheme.typography.titleMedium)
        FilledTonalButton(onClick = {
          isCreatingNew = true
          selectedReportId = null
        }) {
          Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Новый отчёт")
        }
      }
      Spacer(Modifier.height(6.dp))
      Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        reports.forEach { r ->
          FilterChip(
            selected = !isCreatingNew && r.id == selectedReportId,
            onClick = {
              isCreatingNew = false
              selectedReportId = r.id
            },
            label = { Text(r.name) },
          )
        }
      }
    }

    // Карточка конструктора отчёта
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedTextField(
            value = repName,
            onValueChange = { repName = it },
            label = { Text("Название отчёта") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          Text("База и таблица:", style = MaterialTheme.typography.labelLarge)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            databases.forEach { db ->
              FilterChip(selected = repDbId == db.id, onClick = { repDbId = db.id }, label = { Text(db.name) })
            }
          }
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            availableTables.forEach { t ->
              FilterChip(
                selected = repTable == t.name,
                onClick = {
                  repTable = t.name
                  selectedCols = t.columns.map { it.name }
                  filterCol = t.columns.firstOrNull()?.name.orEmpty()
                  sortCol = ""
                },
                label = { Text(t.name) },
              )
            }
          }

          if (tableSchema != null) {
            Text("Столбцы отчёта:", style = MaterialTheme.typography.labelLarge)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              tableSchema.columns.forEach { col ->
                val isSel = col.name in selectedCols
                FilterChip(
                  selected = isSel,
                  onClick = {
                    selectedCols = if (isSel && selectedCols.size > 1) selectedCols - col.name else (selectedCols + col.name).distinct()
                  },
                  label = { Text(col.name) },
                )
              }
            }

            Text("Фильтрация по полю:", style = MaterialTheme.typography.labelLarge)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              tableSchema.columns.forEach { col ->
                FilterChip(
                  selected = filterCol == col.name,
                  onClick = { filterCol = col.name },
                  label = { Text(col.name) },
                )
              }
            }
            OutlinedTextField(
              value = filterQuery,
              onValueChange = {
                filterQuery = it
                if (filterCol.isBlank()) filterCol = displayHeaders.firstOrNull().orEmpty()
              },
              label = { Text("Фильтр по ${filterCol.ifBlank { "полю" }}") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )

            Text("Сортировка:", style = MaterialTheme.typography.labelLarge)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              FilterChip(
                selected = sortCol.isBlank(),
                onClick = { sortCol = "" },
                label = { Text("Без сортировки") },
              )
              tableSchema.columns.forEach { col ->
                FilterChip(
                  selected = sortCol == col.name,
                  onClick = {
                    if (sortCol == col.name) sortAsc = !sortAsc else { sortCol = col.name; sortAsc = true }
                  },
                  label = { Text(if (sortCol == col.name) "${col.name} ${if (sortAsc) "↑" else "↓"}" else col.name) },
                )
              }
            }

            Text("Агрегация и поле:", style = MaterialTheme.typography.labelLarge)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              ReportAggregation.entries.forEach { agg ->
                FilterChip(selected = aggregation == agg, onClick = { aggregation = agg }, label = { Text(agg.label) })
              }
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              tableSchema.columns.forEach { c ->
                FilterChip(selected = aggCol == c.name, onClick = { aggCol = c.name }, label = { Text("Σ ${c.name}") })
              }
            }
          }

          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = includeQr, onCheckedChange = { includeQr = it })
            Text("Включать QR-код в заголовок отчёта", style = MaterialTheme.typography.bodyMedium)
          }

          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = {
                onSaveReport(currentReport)
                isCreatingNew = false
                selectedReportId = currentReport.id
              },
              modifier = Modifier.weight(1f).testTag("save_report_btn"),
            ) {
              Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Сохранить")
            }
            OutlinedButton(
              onClick = {
                onNotify(ShortcutHelper.pinReportShortcut(context, currentReport.id, currentReport.name))
              },
            ) {
              Icon(Icons.Default.PushPin, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Ярлык")
            }
            OutlinedButton(
              onClick = {
                scope.launch {
                  val json = onExportReportAddon(currentReport)
                  onShareAddonJson("${currentReport.name}.whmpkg.json", json)
                }
              },
            ) {
              Icon(Icons.Default.Extension, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Аддон")
            }
            if (!isCreatingNew && activeReport != null && reports.size > 1) {
              IconButton(onClick = { onDeleteReport(activeReport.id) }) {
                Icon(Icons.Default.Delete, contentDescription = "Удалить отчёт")
              }
            }
          }
        }
      }
    }

    // Live Report Preview
    item {
      val qrBitmap = remember(currentReport.name, computedRows.size) {
        if (includeQr) BarcodeEngine.generateBitmap("WHM:${currentReport.name}|rows=${computedRows.size}", BarcodeFormatType.QR_CODE, 140, 140)
        else null
      }
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Предпросмотр: ${currentReport.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
              Text(summaryText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            if (qrBitmap != null) {
              Image(
                bitmap = qrBitmap.asImageBitmap(),
                contentDescription = "QR отчёта",
                modifier = Modifier.size(56.dp),
              )
            }
          }
          HorizontalDivider()
          Column(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Row(modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant).padding(6.dp)) {
              displayHeaders.forEach { h ->
                Text(h, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.width(105.dp).padding(horizontal = 4.dp))
              }
            }
            computedRows.take(20).forEach { row ->
              Row(modifier = Modifier.border(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)).padding(6.dp)) {
                displayHeaders.forEach { h ->
                  Text(row[h] ?: "", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(105.dp).padding(horizontal = 4.dp))
                }
              }
            }
          }
        }
      }
    }

    // Local Network Printing Panel
    item {
      val localIp = remember { NetworkPrintEngine.getLocalIpv4Address() ?: "нет Wi-Fi" }
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
              Text("Печать в локальной сети", style = MaterialTheme.typography.titleMedium)
              Text("Локальный IP: $localIp", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledTonalButton(onClick = { showAddPrinterDialog = true }, modifier = Modifier.testTag("add_printer_btn")) {
              Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Принтер")
            }
          }

          Button(
            onClick = { onPrintSystem(currentReport, displayHeaders, computedRows, summaryText, cssCode) },
            modifier = Modifier.fillMaxWidth().testTag("system_print_btn"),
          ) {
            Icon(Icons.Default.Print, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Системная печать Wi-Fi / Mopria / PDF")
          }

          OutlinedButton(
            onClick = onDiscoverPrinters,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Default.Search, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Сканировать подсеть (порт 9100)")
          }

          if (discoveredLanIps.isNotEmpty()) {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              discoveredLanIps.forEach { ip ->
                WhmBadgeChip(text = "Найден: $ip:9100")
              }
            }
          }

          printers.forEach { printer ->
            Surface(
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(printer.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                  Text("${printer.host}:${printer.port} • ${printer.protocol.label}", style = MaterialTheme.typography.labelSmall)
                }
                IconButton(onClick = { onTestPrinter(printer.host, printer.port) }) {
                  Icon(Icons.Default.Wifi, contentDescription = "Проверить порт")
                }
                FilledTonalButton(onClick = {
                  onPrintLan(printer, currentReport, displayHeaders, computedRows, summaryText)
                }) {
                  Text("Печать")
                }
                IconButton(onClick = { onDeletePrinter(printer.id) }) {
                  Icon(Icons.Default.Delete, contentDescription = "Удалить принтер", modifier = Modifier.size(18.dp))
                }
              }
            }
          }
        }
      }
    }
  }

  if (showAddPrinterDialog) {
    var pName by remember { mutableStateOf("Сетевой принтер LAN") }
    var pHost by remember { mutableStateOf("192.168.1.50") }
    var pPort by remember { mutableStateOf("9100") }
    var pProtocol by remember { mutableStateOf(PrinterProtocol.TCP_RAW_TEXT) }

    AlertDialog(
      onDismissRequest = { showAddPrinterDialog = false },
      title = { Text("Добавить сетевой принтер") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(value = pName, onValueChange = { pName = it }, label = { Text("Название") }, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = pHost, onValueChange = { pHost = it }, label = { Text("IP-адрес в локальной сети") }, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = pPort, onValueChange = { pPort = it }, label = { Text("TCP Порт (9100 / 631)") }, modifier = Modifier.fillMaxWidth())
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PrinterProtocol.entries.filter { it != PrinterProtocol.ANDROID_PRINT }.forEach { proto ->
              FilterChip(selected = pProtocol == proto, onClick = { pProtocol = proto }, label = { Text(proto.label) })
            }
          }
        }
      },
      confirmButton = {
        Button(onClick = {
          onSavePrinter(
            PrinterProfile(
              name = pName,
              host = pHost,
              port = pPort.toIntOrNull() ?: 9100,
              protocol = pProtocol,
            )
          )
          showAddPrinterDialog = false
        }) { Text("Сохранить") }
      },
      dismissButton = { TextButton(onClick = { showAddPrinterDialog = false }) { Text("Отмена") } },
    )
  }
}
