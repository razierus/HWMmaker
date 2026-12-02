package com.example.engine

import android.graphics.Bitmap
import android.graphics.Color
import com.example.model.BarcodeFormatType
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.MultiFormatWriter
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.datamatrix.encoder.SymbolShapeHint
import java.io.ByteArrayOutputStream
import java.util.EnumMap

/** Результат декодирования штрихкода или QR-кода. */
data class DecodedBarcode(
  val text: String,
  val format: String,
)

/**
 * Движок генерации и распознавания штрихкодов (QR, Code 128, EAN-13, DataMatrix)
 * на базе библиотеки ZXing для предпросмотра, печати этикеток и анализа кадров CameraX.
 */
object BarcodeEngine {

  /** Генерирует растровое изображение штрихкода выбранного формата [formatType]. */
  fun generateBitmap(
    content: String,
    formatType: BarcodeFormatType,
    widthPx: Int = 520,
    heightPx: Int = 520,
  ): Bitmap {
    val trimmed = content.ifBlank { "WHM-MAKER" }
    val zxingFormat = when (formatType) {
      BarcodeFormatType.QR_CODE -> BarcodeFormat.QR_CODE
      BarcodeFormatType.CODE_128 -> BarcodeFormat.CODE_128
      BarcodeFormatType.EAN_13 -> BarcodeFormat.EAN_13
      BarcodeFormatType.DATA_MATRIX -> BarcodeFormat.DATA_MATRIX
    }

    val normalizedContent = if (formatType == BarcodeFormatType.EAN_13) {
      normalizeEan13(trimmed)
    } else {
      trimmed
    }

    val targetHeight = when (formatType) {
      BarcodeFormatType.CODE_128, BarcodeFormatType.EAN_13 -> (widthPx * 0.42f).toInt().coerceAtLeast(160)
      else -> heightPx
    }

    val hints = EnumMap<EncodeHintType, Any>(EncodeHintType::class.java).apply {
      put(EncodeHintType.CHARACTER_SET, "UTF-8")
      put(EncodeHintType.MARGIN, 2)
      if (formatType == BarcodeFormatType.DATA_MATRIX) {
        put(EncodeHintType.DATA_MATRIX_SHAPE, SymbolShapeHint.FORCE_SQUARE)
      }
    }

    val matrix = MultiFormatWriter().encode(normalizedContent, zxingFormat, widthPx, targetHeight, hints)
    val w = matrix.width
    val h = matrix.height
    val pixels = IntArray(w * h)
    for (y in 0 until h) {
      val offset = y * w
      for (x in 0 until w) {
        pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
      }
    }
    return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
      setPixels(pixels, 0, w, 0, 0, w, h)
    }
  }

  fun bitmapToPngBase64(bitmap: Bitmap): String {
    val baos = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
    return android.util.Base64.encodeToString(baos.toByteArray(), android.util.Base64.NO_WRAP)
  }

  /** Декодирует штрихкод с произвольного изображения [Bitmap] (например, из галереи). */
  fun decodeBitmap(bitmap: Bitmap): DecodedBarcode? {
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val source = RGBLuminanceSource(width, height, pixels)
    return decodeBinaryBitmap(BinaryBitmap(HybridBinarizer(source)))
  }

  /** Декодирует штрихкод из Y-плоскости кадра CameraX без лишней конвертации в RGB. */
  fun decodeYuvPlane(
    yBytes: ByteArray,
    width: Int,
    height: Int,
  ): DecodedBarcode? {
    val source = PlanarYUVLuminanceSource(
      yBytes,
      width,
      height,
      0,
      0,
      width,
      height,
      false,
    )
    return decodeBinaryBitmap(BinaryBitmap(HybridBinarizer(source)))
  }

  private fun decodeBinaryBitmap(binaryBitmap: BinaryBitmap): DecodedBarcode? {
    val hints = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
      put(
        DecodeHintType.POSSIBLE_FORMATS,
        listOf(
          BarcodeFormat.QR_CODE,
          BarcodeFormat.DATA_MATRIX,
          BarcodeFormat.CODE_128,
          BarcodeFormat.CODE_39,
          BarcodeFormat.EAN_13,
          BarcodeFormat.EAN_8,
          BarcodeFormat.UPC_A,
        )
      )
      put(DecodeHintType.TRY_HARDER, true)
    }
    return try {
      val result = MultiFormatReader().decode(binaryBitmap, hints)
      DecodedBarcode(text = result.text, format = result.barcodeFormat.name)
    } catch (_: Exception) {
      null
    }
  }

  private fun normalizeEan13(raw: String): String {
    val digits = raw.filter { it.isDigit() }
    val base12 = digits.padEnd(12, '0').take(12)
    var sum = 0
    base12.forEachIndexed { idx, ch ->
      val d = ch - '0'
      sum += if (idx % 2 == 0) d else d * 3
    }
    val checkDigit = (10 - (sum % 10)) % 10
    return "$base12$checkDigit"
  }
}
