package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DynamicForm
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.DeepLinkTarget
import com.example.ui.MainSection
import com.example.ui.WhmViewModel
import com.example.ui.screens.BarcodeScannerDialog
import com.example.ui.screens.BarcodesScreen
import com.example.ui.screens.DatabasesScreen
import com.example.ui.screens.FormAndCssScreen
import com.example.ui.screens.HelpScreen
import com.example.ui.screens.PackageInstallerScreen
import com.example.ui.screens.RelationshipsScreen
import com.example.ui.screens.ReportsAndPrintScreen
import com.example.ui.screens.shareJsonFile
import com.example.ui.theme.WhmMakerTheme

/**
 * Главная Activity приложения WHM Maker.
 * Инициализирует edge-to-edge интерфейс, обрабатывает deep-link ярлыки (`whm://open`)
 * и управляет переключением светлой/тёмной темы.
 */
class MainActivity : ComponentActivity() {

  private val viewModel: WhmViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    // Обработка ярлыка рабочего стола при холодном запуске
    viewModel.handleDeepLink(intent)
    setContent {
      val systemDark = isSystemInDarkTheme()
      var darkOverride by remember { mutableStateOf<Boolean?>(null) }
      val useDark = darkOverride ?: systemDark

      WhmMakerTheme(darkTheme = useDark) {
        WhmMakerApp(
          viewModel = viewModel,
          isDark = useDark,
          onToggleTheme = { darkOverride = !useDark },
        )
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    // Обработка повторного перехода по ярлыку, когда Activity уже открыта
    viewModel.handleDeepLink(intent)
  }
}

/** Полноэкранные наложенные разделы (ER-схема связей и встроенная справка). */
private enum class OverlayPage {
  NONE,
  RELATIONSHIPS,
  HELP,
}

/**
 * Корневой Composable интерфейса WHM Maker с адаптивной навигацией
 * (`NavigationBar` на компактных экранах и `NavigationRail` на широких экранах >= 600dp).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhmMakerApp(
  viewModel: WhmViewModel,
  isDark: Boolean,
  onToggleTheme: () -> Unit,
) {
  val context = LocalContext.current
  val databases by viewModel.databases.collectAsStateWithLifecycle()
  val forms by viewModel.forms.collectAsStateWithLifecycle()
  val cssSchemas by viewModel.cssSchemas.collectAsStateWithLifecycle()
  val reports by viewModel.reports.collectAsStateWithLifecycle()
  val relationships by viewModel.relationships.collectAsStateWithLifecycle()
  val printers by viewModel.printers.collectAsStateWithLifecycle()
  val installedAddons by viewModel.installedAddons.collectAsStateWithLifecycle()

  val selectedDbId by viewModel.selectedDatabaseId.collectAsStateWithLifecycle()
  val tables by viewModel.tables.collectAsStateWithLifecycle()
  val selectedTableName by viewModel.selectedTableName.collectAsStateWithLifecycle()
  val tableRows by viewModel.tableRows.collectAsStateWithLifecycle()
  val sqlResult by viewModel.sqlResult.collectAsStateWithLifecycle()
  val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
  val remoteTestResult by viewModel.remoteTestResult.collectAsStateWithLifecycle()
  val discoveredPrinters by viewModel.discoveredPrinters.collectAsStateWithLifecycle()
  val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
  val pendingDeepLink by viewModel.pendingDeepLink.collectAsStateWithLifecycle()

  var currentSection by remember { mutableStateOf(MainSection.DATABASES) }
  var overlayPage by remember { mutableStateOf(OverlayPage.NONE) }
  var deepLinkFormId by remember { mutableStateOf<String?>(null) }
  var deepLinkReportId by remember { mutableStateOf<String?>(null) }
  var scannerCallback by remember { mutableStateOf<((String, String) -> Unit)?>(null) }

  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(statusMessage) {
    val msg = statusMessage
    if (!msg.isNullOrBlank()) {
      snackbarHostState.showSnackbar(msg)
      viewModel.consumeStatusMessage()
    }
  }

  LaunchedEffect(pendingDeepLink) {
    when (val target = pendingDeepLink) {
      is DeepLinkTarget.OpenDatabase -> {
        overlayPage = OverlayPage.NONE
        currentSection = MainSection.DATABASES
        viewModel.selectDatabase(target.databaseId)
        viewModel.clearDeepLink()
      }
      is DeepLinkTarget.OpenTable -> {
        overlayPage = OverlayPage.NONE
        currentSection = MainSection.DATABASES
        viewModel.selectDatabase(target.databaseId, target.tableName)
        viewModel.clearDeepLink()
      }
      is DeepLinkTarget.OpenForm -> {
        overlayPage = OverlayPage.NONE
        deepLinkFormId = target.formId
        currentSection = MainSection.DESIGNER
        viewModel.clearDeepLink()
      }
      is DeepLinkTarget.OpenReport -> {
        overlayPage = OverlayPage.NONE
        deepLinkReportId = target.reportId
        currentSection = MainSection.REPORTS
        viewModel.clearDeepLink()
      }
      null -> {}
    }
  }

  if (overlayPage != OverlayPage.NONE) {
    BackHandler { overlayPage = OverlayPage.NONE }
    when (overlayPage) {
      OverlayPage.RELATIONSHIPS -> {
        val activeDb = databases.firstOrNull { it.id == selectedDbId } ?: databases.firstOrNull()
        RelationshipsScreen(
          databaseId = activeDb?.id.orEmpty(),
          databaseName = activeDb?.name ?: "База данных",
          tables = tables,
          relationships = relationships,
          onAddRelationship = { viewModel.addRelationship(it) },
          onDeleteRelationship = { viewModel.deleteRelationship(it) },
          onBack = { overlayPage = OverlayPage.NONE },
        )
      }
      OverlayPage.HELP -> {
        HelpScreen(onBack = { overlayPage = OverlayPage.NONE })
      }
      OverlayPage.NONE -> {}
    }
  } else {
    val sectionIcons = mapOf(
      MainSection.DATABASES to Icons.Default.Storage,
      MainSection.DESIGNER to Icons.Default.DynamicForm,
      MainSection.REPORTS to Icons.Default.Assessment,
      MainSection.BARCODES to Icons.Default.QrCodeScanner,
      MainSection.INSTALLER to Icons.Default.Extension,
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
      val useRail = maxWidth >= 600.dp

      Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
          TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
              containerColor = MaterialTheme.colorScheme.surface,
              titleContentColor = MaterialTheme.colorScheme.onSurface,
            ),
            title = {
              Column {
                Text("WHM Maker", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(currentSection.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
              }
            },
            actions = {
              IconButton(
                onClick = { overlayPage = OverlayPage.RELATIONSHIPS },
                modifier = Modifier.testTag("top_er_btn"),
              ) {
                Icon(Icons.Default.AccountTree, contentDescription = "Связи баз данных")
              }
              IconButton(
                onClick = onToggleTheme,
                modifier = Modifier.testTag("toggle_theme_btn"),
              ) {
                Icon(
                  if (isDark) Icons.Default.LightMode else Icons.Default.DarkMode,
                  contentDescription = "Переключить тему",
                )
              }
              IconButton(
                onClick = { overlayPage = OverlayPage.HELP },
                modifier = Modifier.testTag("top_help_btn"),
              ) {
                Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = "Справка")
              }
            },
          )
        },
        bottomBar = {
          if (!useRail) {
            NavigationBar(windowInsets = WindowInsets.navigationBars) {
              MainSection.entries.forEach { section ->
                NavigationBarItem(
                  selected = currentSection == section,
                  onClick = { currentSection = section },
                  icon = { Icon(sectionIcons[section]!!, contentDescription = section.label) },
                  label = { Text(section.label, maxLines = 1) },
                  modifier = Modifier.testTag("nav_${section.route}"),
                )
              }
            }
          }
        },
      ) { innerPadding ->
        Row(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
        ) {
          if (useRail) {
            NavigationRail {
              MainSection.entries.forEach { section ->
                NavigationRailItem(
                  selected = currentSection == section,
                  onClick = { currentSection = section },
                  icon = { Icon(sectionIcons[section]!!, contentDescription = section.label) },
                  label = { Text(section.label) },
                  modifier = Modifier.testTag("rail_${section.route}"),
                )
              }
            }
          }

          Column(modifier = Modifier.weight(1f).fillMaxSize()) {
            if (isBusy) {
              LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
              when (currentSection) {
                MainSection.DATABASES -> DatabasesScreen(
                  databases = databases,
                  selectedDatabaseId = selectedDbId,
                  tables = tables,
                  selectedTableName = selectedTableName,
                  tableRows = tableRows,
                  sqlResult = sqlResult,
                  remoteTestResult = remoteTestResult,
                  onSelectDatabase = { viewModel.selectDatabase(it) },
                  onSelectTable = { viewModel.selectTable(it) },
                  onCreateLocalDb = { name, desc -> viewModel.createLocalDatabase(name, desc) },
                  onCreateRemoteDb = { name, desc, type, url, res, auth ->
                    viewModel.createRemoteDatabase(name, desc, type, url, res, auth)
                  },
                  onDeleteDb = { viewModel.deleteDatabase(it) },
                  onTestRemote = { url, auth -> viewModel.testRemoteConnection(url, auth) },
                  onSyncPullRemote = { db, tbl -> viewModel.syncPullRemote(db, tbl) },
                  onSyncPushRemote = { db, tbl -> viewModel.syncPushRemote(db, tbl) },
                  onCreateTable = { tblName, cols -> viewModel.createTable(tblName, cols) },
                  onAddColumn = { tblName, col -> viewModel.addColumn(tblName, col) },
                  onDropTable = { tblName -> viewModel.dropTable(tblName) },
                  onInsertRow = { dbId, tbl, vals -> viewModel.insertRow(dbId, tbl, vals) },
                  onUpdateRow = { tbl, rowId, vals -> viewModel.updateRow(tbl, rowId, vals) },
                  onDeleteRow = { tbl, rowId -> viewModel.deleteRow(tbl, rowId) },
                  onExecuteSql = { sql -> viewModel.executeRawSql(sql) },
                  onExportUri = { uri, fmt -> viewModel.exportCurrentTableToUri(uri, fmt) },
                  onImportUri = { uri, tbl, fmt -> viewModel.importFileFromUri(uri, tbl, fmt) },
                  onImportGoogleUrl = { url, tbl -> viewModel.importFromGoogleUrl(url, tbl) },
                  onShareGoogle = { asDoc -> viewModel.shareTableForGoogleDocsOrSheets(context, asDoc) },
                  onOpenRelationships = { overlayPage = OverlayPage.RELATIONSHIPS },
                  onRequestBarcodeScan = { onCode ->
                    scannerCallback = { code, _ -> onCode(code) }
                  },
                  onNotify = { viewModel.postMessage(it) },
                )

                MainSection.DESIGNER -> FormAndCssScreen(
                  databases = databases,
                  forms = forms,
                  cssSchemas = cssSchemas,
                  initialFormId = deepLinkFormId,
                  loadTables = { dbId -> viewModel.loadTablesForDb(dbId) },
                  loadTableRows = { dbId, tbl -> viewModel.loadTableRowsSnapshot(dbId, tbl) },
                  onSaveForm = { viewModel.saveForm(it) },
                  onDeleteForm = { viewModel.deleteForm(it) },
                  onSaveCss = { viewModel.saveCssSchema(it) },
                  onDeleteCss = { viewModel.deleteCssSchema(it) },
                  onSubmitFormRow = { dbId, tbl, vals -> viewModel.insertRow(dbId, tbl, vals) },
                  onExportFormAddon = { f -> viewModel.buildFormAddonJson(f) },
                  onShareAddonJson = { fileName, json ->
                    shareJsonFile(context, fileName, json) { viewModel.postMessage(it) }
                  },
                  onRequestBarcodeScan = { onCode ->
                    scannerCallback = { code, _ -> onCode(code) }
                  },
                  onNotify = { viewModel.postMessage(it) },
                )

                MainSection.REPORTS -> ReportsAndPrintScreen(
                  databases = databases,
                  reports = reports,
                  cssSchemas = cssSchemas,
                  printers = printers,
                  discoveredLanIps = discoveredPrinters,
                  initialReportId = deepLinkReportId,
                  loadTables = { dbId -> viewModel.loadTablesForDb(dbId) },
                  loadTableRows = { dbId, tbl -> viewModel.loadTableRowsSnapshot(dbId, tbl) },
                  computeReport = { rep, rows -> viewModel.computeReportRows(rep, rows) },
                  onSaveReport = { viewModel.saveReport(it) },
                  onDeleteReport = { viewModel.deleteReport(it) },
                  onSavePrinter = { viewModel.savePrinter(it) },
                  onDeletePrinter = { viewModel.deletePrinter(it) },
                  onTestPrinter = { host, port -> viewModel.testTcpPrinter(host, port) },
                  onDiscoverPrinters = { viewModel.discoverLanPrinters() },
                  onPrintSystem = { rep, hdrs, rows, sum, css ->
                    viewModel.printReportSystem(context, rep, hdrs, rows, sum, css)
                  },
                  onPrintLan = { printer, rep, hdrs, rows, sum ->
                    viewModel.printReportToLanPrinter(printer, rep, hdrs, rows, sum)
                  },
                  onExportReportAddon = { r -> viewModel.buildReportAddonJson(r) },
                  onShareAddonJson = { fileName, json ->
                    shareJsonFile(context, fileName, json) { viewModel.postMessage(it) }
                  },
                  onNotify = { viewModel.postMessage(it) },
                )

                MainSection.BARCODES -> BarcodesScreen(
                  onShareBitmap = { bmp, lbl -> viewModel.shareBarcodeBitmap(context, bmp, lbl) },
                  onRequestCameraScan = { cb -> scannerCallback = cb },
                  onNotify = { viewModel.postMessage(it) },
                )

                MainSection.INSTALLER -> PackageInstallerScreen(
                  databases = databases,
                  forms = forms,
                  reports = reports,
                  installedAddons = installedAddons,
                  loadTables = { dbId -> viewModel.loadTablesForDb(dbId) },
                  onExportFormAddon = { f -> viewModel.buildFormAddonJson(f) },
                  onExportReportAddon = { r -> viewModel.buildReportAddonJson(r) },
                  onExportFullBackup = { name -> viewModel.buildFullConfigPackageJson(name) },
                  onInstallBundle = { bundle, dbId, tbl, autoCols ->
                    viewModel.installParsedPackage(bundle, dbId, tbl, autoCols)
                  },
                  onNotify = { viewModel.postMessage(it) },
                )
              }
            }
          }
        }
      }
    }
  }

  val activeScannerCb = scannerCallback
  if (activeScannerCb != null) {
    BarcodeScannerDialog(
      onDismiss = { scannerCallback = null },
      onBarcodeScanned = { code, fmt ->
        activeScannerCb(code, fmt)
        scannerCallback = null
      },
      onDecodePhotoUri = { uri, cb ->
        viewModel.decodeBarcodeFromUri(uri, cb)
      },
    )
  }
}
