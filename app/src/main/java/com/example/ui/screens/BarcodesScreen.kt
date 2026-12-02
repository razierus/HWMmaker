package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.engine.BarcodeEngine
import com.example.engine.NetworkPrintEngine
import com.example.model.BarcodeFormatType
import java.util.UUID

@Composable
fun BarcodesScreen(
  onShareBitmap: (Bitmap, String) -> Unit,
  onRequestCameraScan: ((String, String) -> Unit) -> Unit,
  onNotify: (String) -> Unit,
) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current

  var payload by remember { mutableStateOf("WHM-${UUID.randomUUID().toString().take(8).uppercase()}") }
  var selectedFormat by remember { mutableStateOf(BarcodeFormatType.QR_CODE) }
  var lastScannedText by remember { mutableStateOf("") }
  var lastScannedFormat by remember { mutableStateOf("") }

  val generatedBitmap = remember(payload, selectedFormat) {
    runCatching {
      BarcodeEngine.generateBitmap(payload, selectedFormat, 560, 560)
    }.getOrNull()
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("Генератор ШК / QR / DataMatrix", style = MaterialTheme.typography.titleMedium)
          }

          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            BarcodeFormatType.entries.forEach { fmt ->
              FilterChip(
                selected = selectedFormat == fmt,
                onClick = { selectedFormat = fmt },
                label = { Text(fmt.label) },
              )
            }
          }

          OutlinedTextField(
            value = payload,
            onValueChange = { payload = it },
            label = { Text("Содержимое кода (UUID, артикул, URL)") },
            trailingIcon = {
              IconButton(onClick = { payload = UUID.randomUUID().toString() }) {
                Icon(Icons.Default.AutoAwesome, contentDescription = "Случайный UUID")
              }
            },
            modifier = Modifier.fillMaxWidth().testTag("barcode_payload_input"),
          )

          Box(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(14.dp))
              .background(Color.White)
              .padding(18.dp),
            contentAlignment = Alignment.Center,
          ) {
            if (generatedBitmap != null) {
              Image(
                bitmap = generatedBitmap.asImageBitmap(),
                contentDescription = "Сгенерированный штрихкод ${selectedFormat.label}",
                modifier = Modifier
                  .size(
                    width = 240.dp,
                    height = if (selectedFormat == BarcodeFormatType.CODE_128 || selectedFormat == BarcodeFormatType.EAN_13) 120.dp else 220.dp,
                  ),
              )
            } else {
              Text("Некорректные данные для ${selectedFormat.label}", color = Color.Red)
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            FilledTonalButton(
              enabled = generatedBitmap != null,
              onClick = {
                generatedBitmap?.let { onShareBitmap(it, payload) }
              },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("PNG / Поделиться")
            }
            OutlinedButton(
              enabled = generatedBitmap != null,
              onClick = {
                generatedBitmap?.let { bmp ->
                  val b64 = BarcodeEngine.bitmapToPngBase64(bmp)
                  val html = """
                    <html><body style="text-align:center;font-family:sans-serif;padding:24px;">
                    <h3>${selectedFormat.label}</h3>
                    <img src="data:image/png;base64,$b64" style="max-width:260px;"/><br/>
                    <p style="font-family:monospace;">$payload</p>
                    </body></html>
                  """.trimIndent()
                  NetworkPrintEngine.printHtmlDocument(context, "Этикетка $payload", html, onNotify)
                }
              },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Печать этикетки")
            }
          }
        }
      }
    }

    // Scanner Card
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Сканер штрихкодов, QR и DataMatrix", style = MaterialTheme.typography.titleMedium)
          Text(
            "Поддерживает камеру в реальном времени (CameraX + ZXing) и распознавание изображений из галереи.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Button(
            onClick = {
              onRequestCameraScan { code, fmt ->
                lastScannedText = code
                lastScannedFormat = fmt
                payload = code
              }
            },
            modifier = Modifier.fillMaxWidth().testTag("open_barcode_scanner_btn"),
          ) {
            Icon(Icons.Default.QrCodeScanner, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Запустить сканер")
          }

          if (lastScannedText.isNotBlank()) {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text("Формат: $lastScannedFormat", style = MaterialTheme.typography.labelSmall)
                  Text(lastScannedText, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = {
                  clipboard.setText(AnnotatedString(lastScannedText))
                  onNotify("Скопировано в буфер обмена")
                }) {
                  Icon(Icons.Default.ContentCopy, contentDescription = "Копировать")
                }
              }
            }
          }
        }
      }
    }
  }
}
