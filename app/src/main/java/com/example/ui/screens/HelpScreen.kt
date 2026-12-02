package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private data class HelpTopic(
  val title: String,
  val badge: String,
  val body: String,
)

/** Экран встроенной справки с поиском по возможностям БД, формулам `f(x)`, форматам экспорта и аддонам. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpScreen(onBack: () -> Unit) {
  var query by remember { mutableStateOf("") }

  val topics = remember {
    listOf(
      HelpTopic(
        title = "Локальные и удалённые базы данных",
        badge = "SQLite / REST",
        body = "В разделе «Базы» можно создавать автономные локальные базы SQLite (отдельный .db файл на диске устройства) и подключения к удалённым REST/PostgREST API или Google Таблицам. Поддерживается проверка соединения, загрузка (Pull) и отправка строк (Push), а также выполнение произвольных SQL-запросов.",
      ),
      HelpTopic(
        title = "Тип данных UUID и внешние ключи (FK)",
        badge = "UUID / FK",
        body = "Выберите тип столбца UUID в конструкторе таблицы: при создании новой записи в таблице или на форме идентификатор RFC-4122 (например 550e8400-e29b-41d4-a716-446655440000) генерируется автоматически. Связи между таблицами (1:1, 1:N, N:M) отображаются и редактируются в интерактивном графе «Связи».",
      ),
      HelpTopic(
        title = "Вычислимые поля f(x) и формулы",
        badge = "Формулы",
        body = "Столбцы с типом «Вычислимое (f(x))» автоматически рассчитываются при просмотре таблицы, вводе на форме и построении отчётов.\n" +
          "Примеры формул:\n" +
          "• {qty} * {unit_price}\n" +
          "• ROUND({qty} * {unit_price} * 1.2, 2)\n" +
          "• IF({qty} < 5, 'МАЛО', 'В НАЛИЧИИ')\n" +
          "• UPPER({sku}) || '-' || LEN({title})\n" +
          "• COALESCE({discount}, 0), NOW(), DATE(), UUID()",
      ),
      HelpTopic(
        title = "Импорт и экспорт: CSV, LibreOffice (.ods), Google",
        badge = "CSV / ODS / Google",
        body = "Во вкладке «Импорт/Экспорт» доступны:\n" +
          "• CSV (UTF-8 BOM, автоопределение разделителей , ; табуляция)\n" +
          "• LibreOffice Calc (.ods) — полноценный ZIP+XML формат OpenDocument Spreadsheet\n" +
          "• Google Документы и Таблицы — экспорт в HTML/CSV с отправкой в приложение Google и прямой импорт по ссылке на Google Таблицу или Документ.",
      ),
      HelpTopic(
        title = "Визуальный конструктор форм и CSS-схемы",
        badge = "Формы + CSS",
        body = "Создавайте формы из виджетов (текст, числа, генератор UUID, дата, флажок, выпадающий список из связанной таблицы FK, поле со сканером ШК, вычислимое поле). Во вкладке «CSS-схемы» редактируйте CSS-правила (.whm-form, .whm-card, .whm-label, .whm-input, .whm-button) с мгновенным предпросмотром.",
      ),
      HelpTopic(
        title = "Отчёты и печать в локальной сети",
        badge = "Отчёты / LAN",
        body = "Настраивайте отчёты с выбором столбцов, фильтром, сортировкой, агрегациями (COUNT, SUM, AVG, MIN, MAX) и QR-кодом. Печать поддерживается через системную службу Android Print (Wi-Fi / Mopria / PDF) и напрямую по TCP сокету (RAW 9100, ESC/POS, ZPL) с поиском принтеров в подсети.",
      ),
      HelpTopic(
        title = "Штрихкоды, QR-коды и DataMatrix",
        badge = "ZXing / CameraX",
        body = "Раздел «Штрихкоды» генерирует QR-коды, линейные штрихкоды Code 128, EAN-13 и промышленные коды DataMatrix, позволяет делиться PNG-этикетками и печатать их. Сканер работает через камеру (CameraX) или распознаёт фото через системный Photo Picker.",
      ),
      HelpTopic(
        title = "Формат аддонов (.whmpkg.json) и ярлыки на экран",
        badge = "Аддоны / Ярлыки",
        body = "Упаковывайте формы+CSS, отчёты+CSS или всю конфигурацию с базами данных в единый файл .whmpkg.json. Мастер установки позволяет привязать аддон к любой целевой БД и таблице с автодобавлением недостающих столбцов. Кнопка булавки создаёт ярлык на главный экран Android для быстрого запуска нужной БД, таблицы, формы или отчёта.",
      ),
    )
  }

  val filtered = remember(query, topics) {
    if (query.isBlank()) topics
    else topics.filter {
      it.title.contains(query, true) || it.body.contains(query, true) || it.badge.contains(query, true)
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Справка WHM Maker") },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
          }
        },
      )
    }
  ) { padding ->
    LazyColumn(
      modifier = Modifier.fillMaxSize().padding(padding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        OutlinedTextField(
          value = query,
          onValueChange = { query = it },
          leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
          label = { Text("Поиск по справке и формулам") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
      items(filtered) { topic ->
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            WhmBadgeChip(topic.badge)
            Text(topic.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(topic.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
      }
    }
  }
}
