package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.model.ColumnType
import com.example.model.RelationCardinality
import com.example.model.TableRelationship
import com.example.model.TableSchema
import kotlin.math.roundToInt

/**
 * Интерактивный просмотрщик и редактор ER-связей между таблицами выбранной базы данных.
 * Поддерживает панорамирование, масштабирование жестами (pinch-zoom) и перетаскивание карточек таблиц.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RelationshipsScreen(
  databaseId: String,
  databaseName: String,
  tables: List<TableSchema>,
  relationships: List<TableRelationship>,
  onAddRelationship: (TableRelationship) -> Unit,
  onDeleteRelationship: (String) -> Unit,
  onBack: () -> Unit,
) {
  var scale by remember { mutableFloatStateOf(1f) }
  var panOffset by remember { mutableStateOf(Offset.Zero) }
  var showAddDialog by remember { mutableStateOf(false) }

  val dbRels = remember(relationships, databaseId) {
    relationships.filter { it.databaseId == databaseId }
  }

  val density = LocalDensity.current
  val nodeWidthDp = 210.dp
  val nodeWidthPx = with(density) { nodeWidthDp.toPx() }
  val colGapPx = with(density) { 260.dp.toPx() }
  val rowGapPx = with(density) { 250.dp.toPx() }

  val nodePositions = remember { mutableStateMapOf<String, Offset>() }

  // Расставляем новые таблицы в сетку, сохраняя вручную перемещённые координаты
  LaunchedEffect(databaseId, tables) {
    val activeNames = tables.map { it.name }.toSet()
    nodePositions.keys.toList().filter { it !in activeNames }.forEach { nodePositions.remove(it) }
    tables.forEachIndexed { idx, schema ->
      if (!nodePositions.containsKey(schema.name)) {
        val col = idx % 2
        val row = idx / 2
        nodePositions[schema.name] = Offset(32f + col * colGapPx, 40f + row * rowGapPx)
      }
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text("Связи БД (ER-схема)", style = MaterialTheme.typography.titleMedium)
            Text(databaseName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
          }
        },
        actions = {
          IconButton(onClick = {
            scale = 1f
            panOffset = Offset.Zero
            tables.forEachIndexed { idx, schema ->
              val col = idx % 2
              val row = idx / 2
              nodePositions[schema.name] = Offset(32f + col * colGapPx, 40f + row * rowGapPx)
            }
          }) {
            Icon(Icons.Default.CenterFocusStrong, contentDescription = "Сбросить масштаб и раскладку")
          }
          IconButton(
            enabled = tables.isNotEmpty(),
            onClick = { showAddDialog = true },
            modifier = Modifier.testTag("add_relationship_btn"),
          ) {
            Icon(Icons.Default.Add, contentDescription = "Добавить связь")
          }
        },
      )
    }
  ) { padding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding),
    ) {
      // Лента активных связей
      if (dbRels.isNotEmpty()) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          dbRels.forEach { rel ->
            Surface(
              color = MaterialTheme.colorScheme.secondaryContainer,
              shape = RoundedCornerShape(10.dp),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
              ) {
                Text(
                  "${rel.fromTable}.${rel.fromColumn} → ${rel.toTable}.${rel.toColumn} (${rel.cardinality.label})",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                IconButton(
                  onClick = { onDeleteRelationship(rel.id) },
                  modifier = Modifier.size(28.dp),
                ) {
                  Icon(Icons.Default.Delete, contentDescription = "Удалить связь", modifier = Modifier.size(16.dp))
                }
              }
            }
          }
        }
      }

      if (tables.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
          EmptyStateCard(
            title = "В базе пока нет таблиц",
            message = "Создайте хотя бы две таблицы в разделе «Базы», чтобы настроить внешние ключи и увидеть ER-диаграмму.",
          )
        }
        return@Column
      }

      // Интерактивное полотно ER-диаграммы (pinch-zoom, панорамирование и перетаскивание таблиц)
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(MaterialTheme.colorScheme.background)
          .pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
              scale = (scale * zoom).coerceIn(0.55f, 2.2f)
              panOffset += pan
            }
          },
      ) {
        val lineColor = MaterialTheme.colorScheme.primary
        val accentColor = MaterialTheme.colorScheme.secondary

        Box(
          modifier = Modifier
            .fillMaxSize()
            .graphicsLayer(
              scaleX = scale,
              scaleY = scale,
              translationX = panOffset.x,
              translationY = panOffset.y,
            ),
        ) {
          Canvas(modifier = Modifier.fillMaxSize()) {
            // Фоновая сетка чертежа
            val step = 48f
            var x = 0f
            while (x < size.width) {
              drawLine(Color.Gray.copy(alpha = 0.08f), Offset(x, 0f), Offset(x, size.height), 1f)
              x += step
            }
            var y = 0f
            while (y < size.height) {
              drawLine(Color.Gray.copy(alpha = 0.08f), Offset(0f, y), Offset(size.width, y), 1f)
              y += step
            }

            // Кривые Безье для связей между таблицами
            dbRels.forEach { rel ->
              val fromPos = nodePositions[rel.fromTable]
              val toPos = nodePositions[rel.toTable]
              if (fromPos != null && toPos != null) {
                val start = Offset(fromPos.x + nodeWidthPx * 0.5f, fromPos.y + 70f)
                val end = Offset(toPos.x + nodeWidthPx * 0.5f, toPos.y + 70f)
                val midX = (start.x + end.x) / 2f
                val path = Path().apply {
                  moveTo(start.x, start.y)
                  cubicTo(midX, start.y - 60f, midX, end.y + 60f, end.x, end.y)
                }
                drawPath(path, color = lineColor, style = Stroke(width = 4f, cap = StrokeCap.Round))
                drawCircle(color = accentColor, radius = 9f, center = start)
                drawCircle(color = lineColor, radius = 11f, center = end)
              }
            }
          }

          tables.forEach { table ->
            val pos = nodePositions[table.name] ?: Offset.Zero
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
              modifier = Modifier
                .offset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()) }
                .width(nodeWidthDp)
                .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                .pointerInput(table.name) {
                  detectDragGestures { change, dragAmount ->
                    change.consume()
                    val current = nodePositions[table.name] ?: Offset.Zero
                    nodePositions[table.name] = current + dragAmount
                  }
                },
              shape = RoundedCornerShape(12.dp),
            ) {
              Column {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(
                    table.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Bold,
                  )
                  Text(
                    "${table.rowCount}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                  )
                }
                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                  table.columns.take(8).forEach { col ->
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                      val tag = when {
                        col.isPrimaryKey -> "PK "
                        !col.referencesTable.isNullOrBlank() -> "FK "
                        col.type == ColumnType.COMPUTED -> "f(x) "
                        else -> ""
                      }
                      Text(
                        "$tag${col.name}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (col.isPrimaryKey) FontWeight.Bold else FontWeight.Normal,
                      )
                      Text(
                        col.type.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  if (showAddDialog && tables.size >= 1) {
    var fromTable by remember { mutableStateOf(tables.first().name) }
    var fromCol by remember { mutableStateOf(tables.first().columns.firstOrNull()?.name.orEmpty()) }
    var toTable by remember { mutableStateOf(tables.last().name) }
    var toCol by remember { mutableStateOf(tables.last().columns.firstOrNull { it.isPrimaryKey }?.name ?: tables.last().columns.firstOrNull()?.name.orEmpty()) }
    var cardinality by remember { mutableStateOf(RelationCardinality.ONE_TO_MANY) }

    AlertDialog(
      onDismissRequest = { showAddDialog = false },
      title = { Text("Новая связь между таблицами") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Дочерняя таблица (откуда):", style = MaterialTheme.typography.labelMedium)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tables.forEach { t ->
              FilterChip(
                selected = fromTable == t.name,
                onClick = {
                  fromTable = t.name
                  fromCol = t.columns.firstOrNull()?.name.orEmpty()
                },
                label = { Text(t.name) },
              )
            }
          }
          val fromCols = tables.firstOrNull { it.name == fromTable }?.columns.orEmpty()
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            fromCols.forEach { c ->
              FilterChip(selected = fromCol == c.name, onClick = { fromCol = c.name }, label = { Text(c.name) })
            }
          }

          Spacer(Modifier.height(4.dp))
          Text("Родительская таблица (куда):", style = MaterialTheme.typography.labelMedium)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tables.forEach { t ->
              FilterChip(
                selected = toTable == t.name,
                onClick = {
                  toTable = t.name
                  toCol = t.columns.firstOrNull { it.isPrimaryKey }?.name ?: t.columns.firstOrNull()?.name.orEmpty()
                },
                label = { Text(t.name) },
              )
            }
          }
          val toCols = tables.firstOrNull { it.name == toTable }?.columns.orEmpty()
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            toCols.forEach { c ->
              FilterChip(selected = toCol == c.name, onClick = { toCol = c.name }, label = { Text(c.name) })
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RelationCardinality.entries.forEach { card ->
              FilterChip(selected = cardinality == card, onClick = { cardinality = card }, label = { Text(card.label) })
            }
          }
        }
      },
      confirmButton = {
        Button(
          enabled = fromTable.isNotBlank() && fromCol.isNotBlank() && toTable.isNotBlank() && toCol.isNotBlank(),
          onClick = {
            onAddRelationship(
              TableRelationship(
                databaseId = databaseId,
                fromTable = fromTable,
                fromColumn = fromCol,
                toTable = toTable,
                toColumn = toCol,
                cardinality = cardinality,
              )
            )
            showAddDialog = false
          },
        ) { Text("Создать связь") }
      },
      dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Отмена") } },
    )
  }
}
