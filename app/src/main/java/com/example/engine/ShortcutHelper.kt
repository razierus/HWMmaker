package com.example.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.MainActivity
import com.example.R
import com.example.model.DeepLinkTarget

/**
 * Помощник создания закреплённых и динамических ярлыков на рабочий стол Android
 * (`whm://open?type=...&id=...`) для быстрого открытия БД, таблиц, форм и отчётов.
 */
object ShortcutHelper {

  /** Извлекает целевой экран навигации из входящего Intent со схемой `whm://open`. */
  fun parseIntentTarget(intent: Intent?): DeepLinkTarget? {
    val uri = intent?.data ?: return null
    if (uri.scheme != "whm" || uri.host != "open") return null
    val type = uri.getQueryParameter("type") ?: return null
    val id = uri.getQueryParameter("id") ?: return null
    val table = uri.getQueryParameter("table")
    return when (type) {
      "database" -> DeepLinkTarget.OpenDatabase(id)
      "table" -> if (!table.isNullOrBlank()) DeepLinkTarget.OpenTable(id, table) else DeepLinkTarget.OpenDatabase(id)
      "form" -> DeepLinkTarget.OpenForm(id)
      "report" -> DeepLinkTarget.OpenReport(id)
      else -> null
    }
  }

  fun pinDatabaseShortcut(context: Context, databaseId: String, title: String): String =
    requestPinned(
      context = context,
      shortcutId = "whm_db_$databaseId",
      shortLabel = title.take(16),
      longLabel = "БД: $title",
      deepLink = "whm://open?type=database&id=${Uri.encode(databaseId)}",
    )

  fun pinTableShortcut(context: Context, databaseId: String, tableName: String): String =
    requestPinned(
      context = context,
      shortcutId = "whm_tbl_${databaseId}_$tableName",
      shortLabel = tableName.take(16),
      longLabel = "Таблица: $tableName",
      deepLink = "whm://open?type=table&id=${Uri.encode(databaseId)}&table=${Uri.encode(tableName)}",
    )

  fun pinFormShortcut(context: Context, formId: String, title: String): String =
    requestPinned(
      context = context,
      shortcutId = "whm_form_$formId",
      shortLabel = title.take(16),
      longLabel = "Форма: $title",
      deepLink = "whm://open?type=form&id=${Uri.encode(formId)}",
    )

  fun pinReportShortcut(context: Context, reportId: String, title: String): String =
    requestPinned(
      context = context,
      shortcutId = "whm_rep_$reportId",
      shortLabel = title.take(16),
      longLabel = "Отчёт: $title",
      deepLink = "whm://open?type=report&id=${Uri.encode(reportId)}",
    )

  private fun requestPinned(
    context: Context,
    shortcutId: String,
    shortLabel: String,
    longLabel: String,
    deepLink: String,
  ): String {
    val intent = Intent(context, MainActivity::class.java).apply {
      action = Intent.ACTION_VIEW
      data = Uri.parse(deepLink)
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val shortcut = ShortcutInfoCompat.Builder(context, shortcutId)
      .setShortLabel(shortLabel.ifBlank { "WHM" })
      .setLongLabel(longLabel)
      .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
      .setIntent(intent)
      .build()

    // Also add as dynamic launcher shortcut
    runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, shortcut) }

    return if (ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
      val ok = ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
      if (ok) "Запрос на создание ярлыка «$shortLabel» отправлен на рабочий стол"
      else "Не удалось создать ярлык на данном лаунчере"
    } else {
      "Ярлык добавлен в быстрые действия (лаунчер не поддерживает закрепление)"
    }
  }
}
