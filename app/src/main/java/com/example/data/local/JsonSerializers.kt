package com.example.data.local

import com.example.model.ColumnSpec
import com.example.model.ColumnType
import com.example.model.FormFieldSpec
import com.example.model.FormWidgetType
import com.example.model.ReportAggregation
import com.example.model.ReportDefinition
import org.json.JSONArray
import org.json.JSONObject

/** Утилиты сериализации/десериализации списков столбцов, полей форм и настроек отчётов в JSON. */
object JsonSerializers {

  fun columnsToJson(columns: List<ColumnSpec>): String {
    val arr = JSONArray()
    columns.forEach { col ->
      arr.put(
        JSONObject().apply {
          put("name", col.name)
          put("type", col.type.name)
          put("isPrimaryKey", col.isPrimaryKey)
          put("autoGenerateUuid", col.autoGenerateUuid)
          put("isNotNull", col.isNotNull)
          put("defaultValue", col.defaultValue)
          put("formula", col.formula)
          put("referencesTable", col.referencesTable ?: JSONObject.NULL)
          put("referencesColumn", col.referencesColumn ?: JSONObject.NULL)
        }
      )
    }
    return arr.toString()
  }

  fun columnsFromJson(json: String): List<ColumnSpec> {
    if (json.isBlank()) return emptyList()
    val arr = JSONArray(json)
    return List(arr.length()) { i ->
      val o = arr.getJSONObject(i)
      ColumnSpec(
        name = o.optString("name"),
        type = runCatching { ColumnType.valueOf(o.optString("type")) }.getOrDefault(ColumnType.TEXT),
        isPrimaryKey = o.optBoolean("isPrimaryKey", false),
        autoGenerateUuid = o.optBoolean("autoGenerateUuid", false),
        isNotNull = o.optBoolean("isNotNull", false),
        defaultValue = o.optString("defaultValue", ""),
        formula = o.optString("formula", ""),
        referencesTable = o.optString("referencesTable").takeIf { it.isNotBlank() && it != "null" },
        referencesColumn = o.optString("referencesColumn").takeIf { it.isNotBlank() && it != "null" },
      )
    }
  }

  fun formFieldsToJson(fields: List<FormFieldSpec>): String {
    val arr = JSONArray()
    fields.forEach { f ->
      arr.put(
        JSONObject().apply {
          put("id", f.id)
          put("columnName", f.columnName)
          put("label", f.label)
          put("widgetType", f.widgetType.name)
          put("placeholder", f.placeholder)
          put("defaultValue", f.defaultValue)
          put("formula", f.formula)
          put("required", f.required)
          put("readOnly", f.readOnly)
          put("widthPercent", f.widthPercent)
          put("cssClass", f.cssClass)
          put("fkTable", f.fkTable ?: JSONObject.NULL)
          put("fkColumn", f.fkColumn ?: JSONObject.NULL)
        }
      )
    }
    return arr.toString()
  }

  fun formFieldsFromJson(json: String): List<FormFieldSpec> {
    if (json.isBlank()) return emptyList()
    val arr = JSONArray(json)
    return List(arr.length()) { i ->
      val o = arr.getJSONObject(i)
      FormFieldSpec(
        id = o.optString("id"),
        columnName = o.optString("columnName"),
        label = o.optString("label"),
        widgetType = runCatching { FormWidgetType.valueOf(o.optString("widgetType")) }
          .getOrDefault(FormWidgetType.TEXT_INPUT),
        placeholder = o.optString("placeholder", ""),
        defaultValue = o.optString("defaultValue", ""),
        formula = o.optString("formula", ""),
        required = o.optBoolean("required", false),
        readOnly = o.optBoolean("readOnly", false),
        widthPercent = o.optInt("widthPercent", 100),
        cssClass = o.optString("cssClass", "whm-field"),
        fkTable = o.optString("fkTable").takeIf { it.isNotBlank() && it != "null" },
        fkColumn = o.optString("fkColumn").takeIf { it.isNotBlank() && it != "null" },
      )
    }
  }

  fun reportConfigToJson(report: ReportDefinition): String =
    JSONObject().apply {
      put("selectedColumns", JSONArray(report.selectedColumns))
      put("filterColumn", report.filterColumn)
      put("filterQuery", report.filterQuery)
      put("sortColumn", report.sortColumn)
      put("sortAscending", report.sortAscending)
      put("aggregationColumn", report.aggregationColumn)
      put("aggregation", report.aggregation.name)
      put("cssSchemaId", report.cssSchemaId)
      put("includeQrInHeader", report.includeQrInHeader)
      put("headerNote", report.headerNote)
    }.toString()

  fun reportFromEntity(e: ReportEntity): ReportDefinition {
    val o = runCatching { JSONObject(e.configJson) }.getOrDefault(JSONObject())
    val colsArr = o.optJSONArray("selectedColumns") ?: JSONArray()
    val cols = List(colsArr.length()) { idx -> colsArr.optString(idx) }
    return ReportDefinition(
      id = e.id,
      name = e.name,
      description = e.description,
      databaseId = e.databaseId,
      tableName = e.tableName,
      selectedColumns = cols,
      filterColumn = o.optString("filterColumn", ""),
      filterQuery = o.optString("filterQuery", ""),
      sortColumn = o.optString("sortColumn", ""),
      sortAscending = o.optBoolean("sortAscending", true),
      aggregationColumn = o.optString("aggregationColumn", ""),
      aggregation = runCatching { ReportAggregation.valueOf(o.optString("aggregation")) }
        .getOrDefault(ReportAggregation.COUNT),
      cssSchemaId = o.optString("cssSchemaId", ""),
      includeQrInHeader = o.optBoolean("includeQrInHeader", true),
      headerNote = o.optString("headerNote", ""),
      updatedAt = e.updatedAt,
    )
  }
}
