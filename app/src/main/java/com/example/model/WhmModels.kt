package com.example.model

import java.util.UUID

/** Поддерживаемые типы столбцов локальных и удалённых таблиц, включая UUID и вычисляемые f(x). */
enum class ColumnType(val sqlType: String, val displayLabel: String) {
  UUID("TEXT", "UUID"),
  TEXT("TEXT", "Текст"),
  INTEGER("INTEGER", "Целое (INT)"),
  REAL("REAL", "Дробное (REAL)"),
  BOOLEAN("INTEGER", "Логический (BOOL)"),
  DATE("TEXT", "Дата/Время"),
  BARCODE("TEXT", "Штрихкод / QR"),
  COMPUTED("TEXT", "Вычислимое (f(x))"),
}

/** Источник данных базы: автономный SQLite-файл, внешний REST API или Google Таблица/Документ. */
enum class DatabaseSourceType(val displayLabel: String) {
  LOCAL_SQLITE("Локальная SQLite"),
  REMOTE_REST("Удалённая REST / API"),
  GOOGLE_SHEET("Google Таблица"),
}

/** Мощность (кардинальность) связи между таблицами на ER-диаграмме. */
enum class RelationCardinality(val label: String) {
  ONE_TO_ONE("1:1"),
  ONE_TO_MANY("1:N"),
  MANY_TO_MANY("N:M"),
}

/** Описание одного столбца таблицы БД (включая формулу вычисляемого поля и внешний ключ FK). */
data class ColumnSpec(
  val name: String,
  val type: ColumnType,
  val isPrimaryKey: Boolean = false,
  val autoGenerateUuid: Boolean = false,
  val isNotNull: Boolean = false,
  val defaultValue: String = "",
  val formula: String = "",
  val referencesTable: String? = null,
  val referencesColumn: String? = null,
)

/** Схема таблицы SQLite вместе с текущим количеством строк. */
data class TableSchema(
  val name: String,
  val columns: List<ColumnSpec>,
  val rowCount: Int = 0,
)

/** Описанная связь между двумя таблицами одной базы данных. */
data class TableRelationship(
  val id: String = UUID.randomUUID().toString(),
  val databaseId: String,
  val fromTable: String,
  val fromColumn: String,
  val toTable: String,
  val toColumn: String,
  val cardinality: RelationCardinality = RelationCardinality.ONE_TO_MANY,
)

/** Доступные виды визуальных виджетов в конструкторе форм. */
enum class FormWidgetType(val displayLabel: String) {
  TEXT_INPUT("Текстовое поле"),
  NUMBER_INPUT("Числовое поле"),
  UUID_GENERATOR("Генератор UUID"),
  DATE_PICKER("Дата и время"),
  CHECKBOX("Флажок (Да/Нет)"),
  DROPDOWN_FK("Список из связи (FK)"),
  BARCODE_SCAN_INPUT("Поле со сканером ШК"),
  COMPUTED_DISPLAY("Вычислимое поле"),
  SECTION_HEADER("Заголовок секции"),
  ACTION_BUTTON("Кнопка сохранения"),
}

/** Конфигурация отдельного элемента (поля или декоративного блока) визуальной формы. */
data class FormFieldSpec(
  val id: String = UUID.randomUUID().toString(),
  val columnName: String,
  val label: String,
  val widgetType: FormWidgetType,
  val placeholder: String = "",
  val defaultValue: String = "",
  val formula: String = "",
  val required: Boolean = false,
  val readOnly: Boolean = false,
  val widthPercent: Int = 100,
  val cssClass: String = "whm-field",
  val fkTable: String? = null,
  val fkColumn: String? = null,
)

/** Описание пользовательской формы ввода, привязанной к БД, таблице и CSS-схеме оформления. */
data class FormDefinition(
  val id: String = UUID.randomUUID().toString(),
  val name: String,
  val description: String = "",
  val databaseId: String,
  val tableName: String,
  val cssSchemaId: String,
  val fields: List<FormFieldSpec>,
  val updatedAt: Long = System.currentTimeMillis(),
)

/** Исходная CSS-схема оформления для форм и HTML-отчётов. */
data class CssStyleSchema(
  val id: String = UUID.randomUUID().toString(),
  val name: String,
  val description: String = "",
  val cssCode: String,
  val updatedAt: Long = System.currentTimeMillis(),
)

/** Разобранные параметры CSS-темы, применяемые к Compose-формам и печати. */
data class ParsedCssTheme(
  val formBackgroundHex: Long = 0xFF0F172A,
  val cardBackgroundHex: Long = 0xFF1E293B,
  val textColorHex: Long = 0xFFF8FAFC,
  val labelColorHex: Long = 0xFF94A3B8,
  val inputBackgroundHex: Long = 0xFF0B1220,
  val borderColorHex: Long = 0xFF334155,
  val accentColorHex: Long = 0xFF2563EB,
  val buttonTextColorHex: Long = 0xFFFFFFFF,
  val borderRadiusDp: Int = 14,
  val borderWidthDp: Int = 1,
  val paddingDp: Int = 16,
  val gapDp: Int = 12,
  val fontSizeSp: Int = 15,
  val headerBold: Boolean = true,
)

/** Агрегатная функция по итогам отчёта. */
enum class ReportAggregation(val label: String) {
  NONE("Без агрегации"),
  COUNT("Количество (COUNT)"),
  SUM("Сумма (SUM)"),
  AVG("Среднее (AVG)"),
  MIN("Минимум (MIN)"),
  MAX("Максимум (MAX)"),
}

/** Настройки табличного отчёта: выборка, фильтр, сортировка, агрегация и оформление печати. */
data class ReportDefinition(
  val id: String = UUID.randomUUID().toString(),
  val name: String,
  val description: String = "",
  val databaseId: String,
  val tableName: String,
  val selectedColumns: List<String>,
  val filterColumn: String = "",
  val filterQuery: String = "",
  val sortColumn: String = "",
  val sortAscending: Boolean = true,
  val aggregationColumn: String = "",
  val aggregation: ReportAggregation = ReportAggregation.COUNT,
  val cssSchemaId: String = "",
  val includeQrInHeader: Boolean = true,
  val headerNote: String = "",
  val updatedAt: Long = System.currentTimeMillis(),
)

/** Поддерживаемые протоколы локальной и системной печати. */
enum class PrinterProtocol(val label: String) {
  ANDROID_PRINT("Системная печать / Wi-Fi / PDF"),
  TCP_RAW_TEXT("Сеть TCP RAW (порт 9100)"),
  TCP_ESCPOS("Термопринтер ESC/POS (TCP)"),
  TCP_ZPL("Принтер этикеток ZPL (TCP)"),
}

/** Профиль сетевого или системного принтера. */
data class PrinterProfile(
  val id: String = UUID.randomUUID().toString(),
  val name: String,
  val host: String,
  val port: Int = 9100,
  val protocol: PrinterProtocol = PrinterProtocol.TCP_RAW_TEXT,
  val isDefault: Boolean = false,
)

/** Тип пакета-аддона формата `.whmpkg.json`. */
enum class WhmPackageType(val label: String) {
  FORM_ADDON("Аддон формы + CSS"),
  REPORT_ADDON("Аддон отчёта + CSS"),
  THEME_ADDON("CSS-тема оформления"),
  FULL_APP_BACKUP("Полная конфигурация и БД"),
}

/** Заголовок (манифест) пакета установщика аддонов WHM Maker. */
data class WhmPackageManifest(
  val packageId: String,
  val name: String,
  val version: String,
  val author: String,
  val description: String,
  val packageType: WhmPackageType,
  val createdAt: Long,
  val sourceTableHint: String = "",
  val requiredColumns: List<ColumnSpec> = emptyList(),
  val formsCount: Int = 0,
  val reportsCount: Int = 0,
  val cssCount: Int = 0,
  val databasesCount: Int = 0,
  val checksumSha256: String = "",
  val rawJson: String = "",
)

/** Форматы штрихкодов, поддерживаемые встроенным генератором этикеток. */
enum class BarcodeFormatType(val label: String) {
  QR_CODE("QR-код"),
  CODE_128("Штрихкод Code 128"),
  EAN_13("Штрихкод EAN-13"),
  DATA_MATRIX("DataMatrix"),
}

/** Цель навигации при запуске приложения через ярлык рабочего стола (`whm://open`). */
sealed class DeepLinkTarget {
  data class OpenDatabase(val databaseId: String) : DeepLinkTarget()
  data class OpenTable(val databaseId: String, val tableName: String) : DeepLinkTarget()
  data class OpenForm(val formId: String) : DeepLinkTarget()
  data class OpenReport(val reportId: String) : DeepLinkTarget()
}
