package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Size
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.engine.BarcodeEngine
import java.util.concurrent.Executors

/** Компактный цветовой бейдж для типов данных, статусов и версий аддонов. */
@Composable
fun WhmBadgeChip(
  text: String,
  containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
  contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = containerColor,
    contentColor = contentColor,
    shape = RoundedCornerShape(6.dp),
    modifier = modifier,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      fontWeight = FontWeight.SemiBold,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
    )
  }
}

/** Верхний баннер рабочей среды WHM Maker с фоновой иллюстрацией и контрастной подложкой. */
@Composable
fun WorkbenchHeroBanner(
  title: String,
  subtitle: String,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier = modifier
      .fillMaxWidth()
      .height(124.dp)
      .clip(RoundedCornerShape(16.dp))
      .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
  ) {
    Image(
      painter = painterResource(id = R.drawable.img_workbench_hero_1796224106483),
      contentDescription = "WHM Maker Workbench Banner",
      contentScale = ContentScale.Crop,
      modifier = Modifier.fillMaxSize(),
    )
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(
          Brush.horizontalGradient(
            listOf(
              Color(0xE60B1120),
              Color(0x990B1120),
              Color(0x440B1120),
            )
          )
        )
    )
    Column(
      modifier = Modifier
        .align(Alignment.CenterStart)
        .padding(horizontal = 18.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleLarge,
        color = Color.White,
        fontWeight = FontWeight.Bold,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodyMedium,
        color = Color(0xFFCBD5E1),
      )
    }
  }
}

/** Универсальная заглушка пустого состояния с опциональной кнопкой действия. */
@Composable
fun EmptyStateCard(
  title: String,
  message: String,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
    shape = RoundedCornerShape(16.dp),
    modifier = modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
      horizontalAlignment = Alignment.Start,
    ) {
      Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
      Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      if (actionLabel != null && onAction != null) {
        Spacer(Modifier.height(4.dp))
        Button(onClick = onAction) {
          Text(actionLabel)
        }
      }
    }
  }
}

/**
 * Диалог сканирования штрихкодов (QR, DataMatrix, Code 128, EAN-13):
 * объединяет поток CameraX в реальном времени и распознавание фото из системного Photo Picker.
 */
@Composable
fun BarcodeScannerDialog(
  onDismiss: () -> Unit,
  onBarcodeScanned: (code: String, format: String) -> Unit,
  onDecodePhotoUri: (Uri, (String, String) -> Unit) -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  var hasPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    )
  }
  var cameraError by remember { mutableStateOf<String?>(null) }
  var retryTrigger by remember { mutableStateOf(0) }

  val permissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission()
  ) { granted ->
    hasPermission = granted
  }
  val photoPickerLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.PickVisualMedia()
  ) { uri ->
    if (uri != null) {
      onDecodePhotoUri(uri) { code, fmt ->
        onBarcodeScanned(code, fmt)
      }
    }
  }

  var scannedOnce by remember { mutableStateOf(false) }
  var isDisposed by remember { mutableStateOf(false) }
  var activeCameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
  var activeCamera by remember { mutableStateOf<Camera?>(null) }
  var cameraStateObserver by remember { mutableStateOf<Observer<CameraState>?>(null) }
  val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

  // При закрытии диалога обязательно освобождаем сессию CameraX и исполнитель анализа
  DisposableEffect(lifecycleOwner) {
    isDisposed = false
    onDispose {
      isDisposed = true
      val observer = cameraStateObserver
      if (observer != null) {
        activeCamera?.cameraInfo?.cameraState?.removeObserver(observer)
      }
      runCatching { activeCameraProvider?.unbindAll() }
      activeCamera = null
      activeCameraProvider = null
      analysisExecutor.shutdown()
    }
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surface,
      modifier = Modifier
        .fillMaxWidth(0.94f)
        .padding(8.dp),
    ) {
      Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("Сканер ШК / QR / DataMatrix", style = MaterialTheme.typography.titleMedium)
          }
          IconButton(onClick = onDismiss, modifier = Modifier.testTag("close_scanner_btn")) {
            Icon(Icons.Default.Close, contentDescription = "Закрыть сканер")
          }
        }

        if (hasPermission && cameraError == null) {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .height(290.dp)
              .clip(RoundedCornerShape(14.dp))
              .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)),
          ) {
            androidx.compose.runtime.key(retryTrigger) {
              AndroidView(
                factory = { ctx ->
                  val previewView = PreviewView(ctx).apply {
                    // Внутри Compose Dialog с скруглёнными краями TextureView (COMPATIBLE)
                    // исключает зависание DeferrableSurface (TimeoutException 5000 ms) у SurfaceView
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    layoutParams = ViewGroup.LayoutParams(
                      ViewGroup.LayoutParams.MATCH_PARENT,
                      ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                  }
                  // Ждём присоединения PreviewView к окну диалога перед связыванием CameraX
                  previewView.post {
                    if (isDisposed) return@post
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                    cameraProviderFuture.addListener({
                      if (isDisposed) return@addListener
                      runCatching {
                        val cameraProvider = cameraProviderFuture.get()
                        activeCameraProvider = cameraProvider

                        val preview = Preview.Builder().build().also {
                          it.surfaceProvider = previewView.surfaceProvider
                        }
                        val resolutionSelector = ResolutionSelector.Builder()
                          .setResolutionStrategy(
                            ResolutionStrategy(
                              Size(640, 480),
                              ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                            )
                          )
                          .build()
                        val analyzer = ImageAnalysis.Builder()
                          .setResolutionSelector(resolutionSelector)
                          .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                          .build()
                          .also { imgAnalysis ->
                            imgAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                              try {
                                if (!scannedOnce && !isDisposed) {
                                  val yBytes = extractYPlaneBytes(imageProxy)
                                  if (yBytes != null) {
                                    val decoded = BarcodeEngine.decodeYuvPlane(
                                      yBytes,
                                      imageProxy.width,
                                      imageProxy.height,
                                    )
                                    if (decoded != null) {
                                      scannedOnce = true
                                      ContextCompat.getMainExecutor(ctx).execute {
                                        if (!isDisposed) {
                                          onBarcodeScanned(decoded.text, decoded.format)
                                        }
                                      }
                                    }
                                  }
                                }
                              } finally {
                                imageProxy.close()
                              }
                            }
                          }
                        // Выбираем основную тыловую камеру, а при её отсутствии (напр., на эмуляторе) — фронтальную
                        val selector = when {
                          cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                          cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                          else -> throw IllegalStateException("На устройстве не найдена доступная камера")
                        }
                        cameraProvider.unbindAll()
                        val camera = cameraProvider.bindToLifecycle(
                          lifecycleOwner,
                          selector,
                          preview,
                          analyzer,
                        )
                        activeCamera = camera
                        val observer = Observer<CameraState> { state ->
                          val err = state.error
                          if (err != null && err.type == CameraState.ErrorType.CRITICAL) {
                            runCatching { cameraProvider.unbindAll() }
                            cameraError = when (err.code) {
                              CameraState.ERROR_CAMERA_IN_USE,
                              CameraState.ERROR_MAX_CAMERAS_IN_USE -> "Камера занята другим приложением"
                              CameraState.ERROR_CAMERA_DISABLED -> "Камера отключена политикой устройства"
                              CameraState.ERROR_STREAM_CONFIG -> "Не удалось настроить видеопоток камеры"
                              else -> "Критическая ошибка камеры (код ${err.code})"
                            }
                          }
                        }
                        cameraStateObserver = observer
                        camera.cameraInfo.cameraState.observe(lifecycleOwner, observer)
                      }.onFailure { err ->
                        cameraError = err.message ?: "Не удалось инициализировать камеру"
                      }
                    }, ContextCompat.getMainExecutor(ctx))
                  }
                  previewView
                },
                modifier = Modifier.fillMaxSize(),
              )
            }
            Box(
              modifier = Modifier
                .align(Alignment.Center)
                .size(180.dp)
                .border(2.dp, Color(0xFF2DD4BF), RoundedCornerShape(12.dp))
            )
          }
        } else if (cameraError != null) {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                "Ошибка камеры: $cameraError. Вы можете повторить запуск или распознать штрихкод с изображения ниже.",
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium,
              )
              OutlinedButton(
                onClick = {
                  cameraError = null
                  retryTrigger++
                },
              ) {
                Text("Повторить запуск камеры")
              }
            }
          }
        } else {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Text(
                "Для сканирования через камеру требуется разрешение CAMERA. Либо выберите фото со штрихкодом через системный Photo Picker.",
                style = MaterialTheme.typography.bodyMedium,
              )
              Button(
                onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                modifier = Modifier.testTag("grant_camera_btn"),
              ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Разрешить камеру")
              }
            }
          }
        }

        OutlinedButton(
          onClick = {
            photoPickerLauncher.launch(
              PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
          },
          modifier = Modifier.fillMaxWidth().testTag("scan_from_photo_btn"),
        ) {
          Icon(Icons.Default.PhotoLibrary, contentDescription = null)
          Spacer(Modifier.width(8.dp))
          Text("Распознать с изображения (Photo Picker)")
        }
      }
    }
  }
}

/**
 * Копирует Y-плоскость кадра CameraX с учётом `rowStride` и `pixelStride`,
 * возвращая плотный массив размером `width * height` для декодера ZXing.
 */
private fun extractYPlaneBytes(imageProxy: ImageProxy): ByteArray? {
  val plane = imageProxy.planes.firstOrNull() ?: return null
  val width = imageProxy.width
  val height = imageProxy.height
  val buffer = plane.buffer.duplicate().apply { rewind() }
  val rowStride = plane.rowStride
  val pixelStride = plane.pixelStride

  if (pixelStride == 1 && rowStride == width && buffer.remaining() >= width * height) {
    return ByteArray(width * height).also { buffer.get(it) }
  }

  val out = ByteArray(width * height)
  val rowBytes = ByteArray(rowStride)
  for (y in 0 until height) {
    val toRead = minOf(rowStride, buffer.remaining())
    if (toRead <= 0) break
    buffer.get(rowBytes, 0, toRead)
    val dstOffset = y * width
    if (pixelStride == 1) {
      val copyLen = minOf(width, toRead)
      System.arraycopy(rowBytes, 0, out, dstOffset, copyLen)
    } else {
      for (x in 0 until width) {
        val srcIdx = x * pixelStride
        if (srcIdx < toRead) out[dstOffset + x] = rowBytes[srcIdx]
      }
    }
  }
  return out
}
