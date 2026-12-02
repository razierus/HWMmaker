package com.example.ui.screens

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.data.local.DatabaseProfileEntity
import com.example.data.local.InstalledAddonEntity
import com.example.engine.PackageInstallerEngine
import com.example.engine.ParsedPackageBundle
import com.example.model.FormDefinition
import com.example.model.ReportDefinition
import com.example.model.TableSchema
import com.example.model.WhmPackageType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Экран установщика аддонов (`.whmpkg.json`):
 * загрузка и парсинг пакетов, мастер привязки к целевой БД/таблице,
 * экспорт отдельных форм/отчётов и полной конфигурации приложения.
 */
@Composable
fun PackageInstallerScreen(
  databases: List<DatabaseProfileEntity>,
  forms: List<FormDefinition>,
  reports: List<ReportDefinition>,
  installedAddons: List<InstalledAddonEntity>,
  loadTables: suspend (String) -> List<TableSchema>,
  onExportFormAddon: suspend (FormDefinition) -> String,
  onExportReportAddon: suspend (ReportDefinition) -> String,
  onExportFullBackup: suspend (String) -> String,
  onInstallBundle: (ParsedPackageBundle, String, String, Boolean) -> Unit,
  onNotify: (String) -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  var rawPackageJson by remember { mutableStateOf("") }
  var parsedBundle by remember { mutableStateOf<ParsedPackageBundle?>(null) }
  var parseError by remember { mutableStateOf<String?>(null) }

  var targetDbId by remember { mutableStateOf(databases.firstOrNull()?.id.orEmpty()) }
  var targetTable by remember { mutableStateOf("") }
  var availableTables by remember { mutableStateOf<List<TableSchema>>(emptyList()) }
  var autoCreateMissingCols by remember { mutableStateOf(true) }

  // Инициализируем или корректируем targetDbId, не сбрасывая ручной выбор пользователя
  LaunchedEffect(databases) {
    if (targetDbId.isBlank() || databases.none { it.id == targetDbId }) {
      targetDbId = databases.firstOrNull()?.id.orEmpty()
    }
  }

  var pendingSaveJson by remember { mutableStateOf("") }
  val savePkgLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/json")
  ) { uri ->
    if (uri != null && pendingSaveJson.isNotEmpty()) {
      scope.launch(Dispatchers.IO) {
        runCatching {
          context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(pendingSaveJson.toByteArray(Charsets.UTF_8))
          } ?: error("Не удалось открыть файл для записи")
        }.onSuccess {
          withContext(Dispatchers.Main) { onNotify("Пакет .whmpkg.json сохранён") }
        }.onFailure { e ->
          withContext(Dispatchers.Main) { onNotify("Ошибка сохранения пакета: ${e.message}") }
        }
      }
    }
  }

  val openPkgLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument()
  ) { uri ->
    if (uri != null) {
      scope.launch(Dispatchers.IO) {
        runCatching {
          context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText().orEmpty()
        }.onSuccess { text ->
          withContext(Dispatchers.Main) {
            rawPackageJson = text
            runCatching { PackageInstallerEngine.parsePackage(text) }
              .onSuccess {
                parsedBundle = it
                parseError = null
                if (it.manifest.sourceTableHint.isNotBlank()) {
                  targetTable = it.manifest.sourceTableHint
                }
              }
              .onFailure { parseError = it.message }
          }
        }.onFailure { e ->
          withContext(Dispatchers.Main) { parseError = e.message }
        }
      }
    }
  }

  LaunchedEffect(targetDbId) {
    if (targetDbId.isNotBlank()) {
      availableTables = loadTables(targetDbId)
      val hasHint = !parsedBundle?.manifest?.sourceTableHint.isNullOrBlank()
      if (targetTable.isBlank() || (!hasHint && availableTables.none { it.name == targetTable })) {
        targetTable = availableTables.firstOrNull()?.name.orEmpty()
      }
    }
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      WorkbenchHeroBanner(
        title = "Установщик аддонов (.whmpkg)",
        subtitle = "Установка форм, CSS-тем, отчётов и полной конфигурации БД",
      )
    }

    // Step 1: Load or Paste Package
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("1. Выбор пакета аддона / резервной копии", style = MaterialTheme.typography.titleMedium)
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = { openPkgLauncher.launch(arrayOf("application/json", "text/*", "*/*")) },
              modifier = Modifier.weight(1f).testTag("open_whmpkg_btn"),
            ) {
              Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Открыть .whmpkg")
            }
            OutlinedButton(
              onClick = {
                scope.launch {
                  val sample = forms.firstOrNull()?.let { onExportFormAddon(it) }
                    ?: onExportFullBackup("WHM Demo Bundle")
                  rawPackageJson = sample
                  parsedBundle = PackageInstallerEngine.parsePackage(sample)
                  parseError = null
                }
              },
              modifier = Modifier.weight(1f),
            ) {
              Text("Демо-пакет")
            }
          }

          OutlinedTextField(
            value = rawPackageJson,
            onValueChange = { txt ->
              rawPackageJson = txt
              if (txt.isNotBlank()) {
                runCatching { PackageInstallerEngine.parsePackage(txt) }
                  .onSuccess { parsedBundle = it; parseError = null }
                  .onFailure { parseError = it.message; parsedBundle = null }
              } else {
                parsedBundle = null
                parseError = null
              }
            },
            label = { Text("JSON пакета .whmpkg") },
            minLines = 4,
            maxLines = 8,
            textStyle = MaterialTheme.typography.labelSmall,
            modifier = Modifier.fillMaxWidth(),
          )
          if (parseError != null) {
            Text("Ошибка формата: $parseError", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
          }
        }
      }
    }

    // Step 2: Wizard Target Binding & Install
    val bundle = parsedBundle
    if (bundle != null) {
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Default.Extension, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Spacer(Modifier.width(8.dp))
              Text("2. Мастер установки: ${bundle.manifest.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              WhmBadgeChip(bundle.manifest.packageType.label)
              WhmBadgeChip("v${bundle.manifest.version}", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
              if (bundle.manifest.checksumSha256.isNotBlank()) {
                WhmBadgeChip("SHA:${bundle.manifest.checksumSha256.take(8)}")
              }
            }
            Text(
              "Содержимое: форм ${bundle.manifest.formsCount}, отчётов ${bundle.manifest.reportsCount}, CSS-тем ${bundle.manifest.cssCount}, БД ${bundle.manifest.databasesCount}",
              style = MaterialTheme.typography.bodyMedium,
            )

            if (bundle.manifest.packageType != WhmPackageType.FULL_APP_BACKUP && bundle.manifest.packageType != WhmPackageType.THEME_ADDON) {
              Text("Привязать к базе данных:", style = MaterialTheme.typography.labelLarge)
              Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                databases.forEach { db ->
                  FilterChip(selected = targetDbId == db.id, onClick = { targetDbId = db.id }, label = { Text(db.name) })
                }
              }
              Text("Целевая таблица (выберите или введите имя):", style = MaterialTheme.typography.labelLarge)
              Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                availableTables.forEach { t ->
                  FilterChip(selected = targetTable == t.name, onClick = { targetTable = t.name }, label = { Text(t.name) })
                }
              }
              OutlinedTextField(
                value = targetTable,
                onValueChange = { targetTable = it },
                label = { Text("Имя таблицы для установки") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
              )
              Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = autoCreateMissingCols, onCheckedChange = { autoCreateMissingCols = it })
                Text("Автосоздание таблицы / недостающих столбцов", style = MaterialTheme.typography.bodyMedium)
              }
            }

            Button(
              onClick = {
                onInstallBundle(bundle, targetDbId, targetTable, autoCreateMissingCols)
              },
              modifier = Modifier.fillMaxWidth().testTag("install_package_btn"),
            ) {
              Icon(Icons.Default.InstallMobile, contentDescription = null)
              Spacer(Modifier.width(8.dp))
              Text("Установить аддон в WHM Maker")
            }
          }
        }
      }
    }

    // Step 3: Package Builder & Full App Backup
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Упаковка и экспорт конфигурации", style = MaterialTheme.typography.titleMedium)
          Button(
            onClick = {
              scope.launch {
                val json = onExportFullBackup("WHM Full Backup")
                pendingSaveJson = json
                savePkgLauncher.launch("whm_full_config.whmpkg.json")
              }
            },
            modifier = Modifier.fillMaxWidth().testTag("export_full_backup_btn"),
          ) {
            Icon(Icons.Default.Backup, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Сохранить всю конфигурацию и БД (.whmpkg.json)")
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
              enabled = forms.isNotEmpty(),
              onClick = {
                scope.launch {
                  val f = forms.first()
                  val json = onExportFormAddon(f)
                  shareJsonFile(context, "${f.name}.whmpkg.json", json)
                }
              },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Экспорт формы")
            }
            FilledTonalButton(
              enabled = reports.isNotEmpty(),
              onClick = {
                scope.launch {
                  val r = reports.first()
                  val json = onExportReportAddon(r)
                  shareJsonFile(context, "${r.name}.whmpkg.json", json)
                }
              },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Экспорт отчёта")
            }
          }
        }
      }
    }

    // Installed Addons Log
    item {
      Text("Установленные аддоны (${installedAddons.size})", style = MaterialTheme.typography.titleMedium)
    }
    if (installedAddons.isEmpty()) {
      item {
        EmptyStateCard(
          title = "Журнал установок пуст",
          message = "После установки пакета .whmpkg.json здесь появится история с привязкой к БД и таблице.",
        )
      }
    } else {
      items(installedAddons, key = { it.packageId }) { addon ->
        Surface(
          color = MaterialTheme.colorScheme.surface,
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
            Column(modifier = Modifier.weight(1f)) {
              Text("${addon.name} (v${addon.version})", style = MaterialTheme.typography.titleMedium)
              Text(
                "Тип: ${addon.packageType} • Таблица: ${addon.targetTableName.ifBlank { "—" }}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }
  }
}

/** Сохраняет JSON-пакет во временный кэш и открывает системный Share-диалог через FileProvider. */
fun shareJsonFile(context: Context, fileName: String, content: String, onError: ((String) -> Unit)? = null) {
  runCatching {
    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
    val safe = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
    val file = File(dir, safe)
    file.writeText(content)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
      type = "application/json"
      putExtra(Intent.EXTRA_STREAM, uri)
      putExtra(Intent.EXTRA_SUBJECT, fileName)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Отправить аддон .whmpkg.json"))
  }.onFailure { e ->
    onError?.invoke("Не удалось отправить файл: ${e.message}")
  }
}
