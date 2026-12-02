package com.example.engine

import com.example.data.local.CssSchemaEntity
import com.example.data.local.DatabaseProfileEntity
import com.example.data.local.FormEntity
import com.example.data.local.JsonSerializers
import com.example.data.local.ReportEntity
import com.example.model.ColumnSpec
import com.example.model.FormDefinition
import com.example.model.ReportDefinition
import com.example.model.TableRelationship
import com.example.model.TableSchema
import com.example.model.WhmPackageManifest
import com.example.model.WhmPackageType
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/** Распакованный пакет аддона `.whmpkg.json`, готовый к установке в выбранную БД/таблицу. */
data class ParsedPackageBundle(
  val manifest: WhmPackageManifest,
  val cssSchemas: List<CssSchemaEntity>,
  val forms: List<FormDefinition>,
  val reports: List<ReportDefinition>,
  val databases: List<DatabaseBackupEntry>,
)

/** Снимок одной базы данных внутри пакета полного резервного копирования. */
data class DatabaseBackupEntry(
  val profile: DatabaseProfileEntity,
  val tables: List<TableBackupEntry>,
  val relationships: List<TableRelationship>,
)

/** Снимок одной таблицы (схема и строки) внутри резервной копии. */
data class TableBackupEntry(
  val schema: TableSchema,
  val rows: List<Map<String, String>>,
)

/**
 * Упаковщик и парсер аддонов формата `whm-pkg-v1` (`.whmpkg.json`):
 * поддерживает пакеты форм+CSS, отчётов+CSS, отдельных CSS-тем и полные дампы конфигурации.
 */
object PackageInstallerEngine {

  fun exportFormAddon(
    name: String,
    author: String,
    description: String,
    form: FormDefinition,
    cssSchema: CssSchemaEntity?,
    tableColumns: List<ColumnSpec>,
  ): String {
    val payload = JSONObject().apply {
      put("format", "whm-pkg-v1")
      put("packageId", UUID.randomUUID().toString())
      put("name", name)
      put("version", "1.0.0")
      put("author", author.ifBlank { "WHM Maker" })
      put("description", description)
      put("packageType", WhmPackageType.FORM_ADDON.name)
      put("createdAt", System.currentTimeMillis())
      put("sourceTableHint", form.tableName)
      put("requiredColumns", JSONArray(JsonSerializers.columnsToJson(tableColumns)))
      put("cssSchemas", JSONArray().apply {
        if (cssSchema != null) put(cssToJson(cssSchema))
      })
      put("forms", JSONArray().apply {
        put(formToJson(form))
      })
      put("reports", JSONArray())
      put("databases", JSONArray())
    }
    return attachChecksum(payload)
  }

  fun exportReportAddon(
    name: String,
    author: String,
    description: String,
    report: ReportDefinition,
    cssSchema: CssSchemaEntity?,
    tableColumns: List<ColumnSpec>,
  ): String {
    val payload = JSONObject().apply {
      put("format", "whm-pkg-v1")
      put("packageId", UUID.randomUUID().toString())
      put("name", name)
      put("version", "1.0.0")
      put("author", author.ifBlank { "WHM Maker" })
      put("description", description)
      put("packageType", WhmPackageType.REPORT_ADDON.name)
      put("createdAt", System.currentTimeMillis())
      put("sourceTableHint", report.tableName)
      put("requiredColumns", JSONArray(JsonSerializers.columnsToJson(tableColumns)))
      put("cssSchemas", JSONArray().apply {
        if (cssSchema != null) put(cssToJson(cssSchema))
      })
      put("forms", JSONArray())
      put("reports", JSONArray().apply {
        put(reportToJson(report))
      })
      put("databases", JSONArray())
    }
    return attachChecksum(payload)
  }

  fun exportCssAddon(cssSchema: CssSchemaEntity): String {
    val payload = JSONObject().apply {
      put("format", "whm-pkg-v1")
      put("packageId", UUID.randomUUID().toString())
      put("name", "Тема: ${cssSchema.name}")
      put("version", "1.0.0")
      put("author", "WHM Maker")
      put("description", cssSchema.description.ifBlank { "Схема оформления CSS для форм и отчётов" })
      put("packageType", WhmPackageType.THEME_ADDON.name)
      put("createdAt", System.currentTimeMillis())
      put("sourceTableHint", "")
      put("requiredColumns", JSONArray())
      put("cssSchemas", JSONArray().apply { put(cssToJson(cssSchema)) })
      put("forms", JSONArray())
      put("reports", JSONArray())
      put("databases", JSONArray())
    }
    return attachChecksum(payload)
  }

  fun exportFullConfiguration(
    name: String,
    cssSchemas: List<CssSchemaEntity>,
    forms: List<FormEntity>,
    reports: List<ReportEntity>,
    databases: List<DatabaseBackupEntry>,
  ): String {
    val payload = JSONObject().apply {
      put("format", "whm-pkg-v1")
      put("packageId", UUID.randomUUID().toString())
      put("name", name)
      put("version", "1.0.0")
      put("author", "WHM Maker Backup")
      put("description", "Полный снимок конфигурации приложения, форм, CSS-тем, отчётов и баз данных")
      put("packageType", WhmPackageType.FULL_APP_BACKUP.name)
      put("createdAt", System.currentTimeMillis())
      put("sourceTableHint", "")
      put("requiredColumns", JSONArray())
      put("cssSchemas", JSONArray().apply { cssSchemas.forEach { put(cssToJson(it)) } })
      put("forms", JSONArray().apply {
        forms.forEach { f ->
          put(
            formToJson(
              FormDefinition(
                id = f.id,
                name = f.name,
                description = f.description,
                databaseId = f.databaseId,
                tableName = f.tableName,
                cssSchemaId = f.cssSchemaId,
                fields = JsonSerializers.formFieldsFromJson(f.fieldsJson),
                updatedAt = f.updatedAt,
              )
            )
          )
        }
      })
      put("reports", JSONArray().apply {
        reports.forEach { r -> put(reportToJson(JsonSerializers.reportFromEntity(r))) }
      })
      put("databases", JSONArray().apply {
        databases.forEach { dbEntry ->
          put(
            JSONObject().apply {
              put("id", dbEntry.profile.id)
              put("name", dbEntry.profile.name)
              put("description", dbEntry.profile.description)
              put("sourceType", dbEntry.profile.sourceType)
              put("sqliteFileName", dbEntry.profile.sqliteFileName)
              put("remoteUrl", dbEntry.profile.remoteUrl)
              put("authHeader", dbEntry.profile.authHeader)
              put("remoteResourcePath", dbEntry.profile.remoteResourcePath)
              put("tables", JSONArray().apply {
                dbEntry.tables.forEach { tbl ->
                  put(
                    JSONObject().apply {
                      put("tableName", tbl.schema.name)
                      put("columns", JSONArray(JsonSerializers.columnsToJson(tbl.schema.columns)))
                      put("rows", JSONArray().apply {
                        tbl.rows.forEach { row ->
                          val rObj = JSONObject()
                          row.forEach { (k, v) -> if (k != "_whm_rowid") rObj.put(k, v) }
                          put(rObj)
                        }
                      })
                    }
                  )
                }
              })
              put("relationships", JSONArray().apply {
                dbEntry.relationships.forEach { rel ->
                  put(
                    JSONObject().apply {
                      put("id", rel.id)
                      put("fromTable", rel.fromTable)
                      put("fromColumn", rel.fromColumn)
                      put("toTable", rel.toTable)
                      put("toColumn", rel.toColumn)
                      put("cardinality", rel.cardinality.name)
                    }
                  )
                }
              })
            }
          )
        }
      })
    }
    return attachChecksum(payload)
  }

  /** Разбирает JSON-пакет `.whmpkg.json` в [ParsedPackageBundle] с манифестом и содержимым. */
  fun parsePackage(rawJson: String): ParsedPackageBundle {
    val obj = JSONObject(rawJson)
    val pkgType = runCatching { WhmPackageType.valueOf(obj.optString("packageType")) }
      .getOrDefault(WhmPackageType.FORM_ADDON)

    val reqColsArr = obj.optJSONArray("requiredColumns") ?: JSONArray()
    val reqCols = JsonSerializers.columnsFromJson(reqColsArr.toString())

    val cssArr = obj.optJSONArray("cssSchemas") ?: JSONArray()
    val cssSchemas = List(cssArr.length()) { i ->
      val c = cssArr.getJSONObject(i)
      CssSchemaEntity(
        id = c.optString("id", UUID.randomUUID().toString()),
        name = c.optString("name", "Imported Theme"),
        description = c.optString("description", ""),
        cssCode = c.optString("cssCode", ""),
        updatedAt = System.currentTimeMillis(),
      )
    }

    val formsArr = obj.optJSONArray("forms") ?: JSONArray()
    val forms = List(formsArr.length()) { i ->
      val f = formsArr.getJSONObject(i)
      FormDefinition(
        id = f.optString("id", UUID.randomUUID().toString()),
        name = f.optString("name", "Imported Form"),
        description = f.optString("description", ""),
        databaseId = f.optString("databaseId", ""),
        tableName = f.optString("tableName", ""),
        cssSchemaId = f.optString("cssSchemaId", ""),
        fields = JsonSerializers.formFieldsFromJson((f.optJSONArray("fields") ?: JSONArray()).toString()),
        updatedAt = System.currentTimeMillis(),
      )
    }

    val reportsArr = obj.optJSONArray("reports") ?: JSONArray()
    val reports = List(reportsArr.length()) { i ->
      val r = reportsArr.getJSONObject(i)
      val e = ReportEntity(
        id = r.optString("id", UUID.randomUUID().toString()),
        name = r.optString("name", "Imported Report"),
        description = r.optString("description", ""),
        databaseId = r.optString("databaseId", ""),
        tableName = r.optString("tableName", ""),
        configJson = r.optString("configJson", "{}"),
        updatedAt = System.currentTimeMillis(),
      )
      JsonSerializers.reportFromEntity(e)
    }

    val dbsArr = obj.optJSONArray("databases") ?: JSONArray()
    val dbs = List(dbsArr.length()) { i ->
      val d = dbsArr.getJSONObject(i)
      val profile = DatabaseProfileEntity(
        id = d.optString("id", UUID.randomUUID().toString()),
        name = d.optString("name", "Restored DB"),
        description = d.optString("description", ""),
        sourceType = d.optString("sourceType", "LOCAL_SQLITE"),
        sqliteFileName = d.optString("sqliteFileName", "restored_${System.currentTimeMillis()}.db"),
        remoteUrl = d.optString("remoteUrl", ""),
        authHeader = d.optString("authHeader", ""),
        remoteResourcePath = d.optString("remoteResourcePath", ""),
        lastSyncAt = System.currentTimeMillis(),
        createdAt = System.currentTimeMillis(),
      )
      val tblsArr = d.optJSONArray("tables") ?: JSONArray()
      val tables = List(tblsArr.length()) { tIdx ->
        val tObj = tblsArr.getJSONObject(tIdx)
        val tblName = tObj.optString("tableName")
        val cols = JsonSerializers.columnsFromJson((tObj.optJSONArray("columns") ?: JSONArray()).toString())
        val rowsArr = tObj.optJSONArray("rows") ?: JSONArray()
        val rows = List(rowsArr.length()) { rIdx ->
          val rObj = rowsArr.getJSONObject(rIdx)
          val map = linkedMapOf<String, String>()
          val keys = rObj.keys()
          while (keys.hasNext()) {
            val k = keys.next()
            map[k] = rObj.optString(k, "")
          }
          map
        }
        TableBackupEntry(TableSchema(tblName, cols, rows.size), rows)
      }
      val relsArr = d.optJSONArray("relationships") ?: JSONArray()
      val rels = List(relsArr.length()) { rIdx ->
        val rObj = relsArr.getJSONObject(rIdx)
        TableRelationship(
          id = rObj.optString("id", UUID.randomUUID().toString()),
          databaseId = profile.id,
          fromTable = rObj.optString("fromTable"),
          fromColumn = rObj.optString("fromColumn"),
          toTable = rObj.optString("toTable"),
          toColumn = rObj.optString("toColumn"),
          cardinality = runCatching {
            com.example.model.RelationCardinality.valueOf(rObj.optString("cardinality"))
          }.getOrDefault(com.example.model.RelationCardinality.ONE_TO_MANY),
        )
      }
      DatabaseBackupEntry(profile, tables, rels)
    }

    val manifest = WhmPackageManifest(
      packageId = obj.optString("packageId", UUID.randomUUID().toString()),
      name = obj.optString("name", "Пакет WHM"),
      version = obj.optString("version", "1.0.0"),
      author = obj.optString("author", "WHM"),
      description = obj.optString("description", ""),
      packageType = pkgType,
      createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
      sourceTableHint = obj.optString("sourceTableHint", ""),
      requiredColumns = reqCols,
      formsCount = forms.size,
      reportsCount = reports.size,
      cssCount = cssSchemas.size,
      databasesCount = dbs.size,
      checksumSha256 = obj.optString("checksumSha256", ""),
      rawJson = rawJson,
    )

    return ParsedPackageBundle(manifest, cssSchemas, forms, reports, dbs)
  }

  private fun cssToJson(c: CssSchemaEntity): JSONObject = JSONObject().apply {
    put("id", c.id)
    put("name", c.name)
    put("description", c.description)
    put("cssCode", c.cssCode)
  }

  private fun formToJson(f: FormDefinition): JSONObject = JSONObject().apply {
    put("id", f.id)
    put("name", f.name)
    put("description", f.description)
    put("databaseId", f.databaseId)
    put("tableName", f.tableName)
    put("cssSchemaId", f.cssSchemaId)
    put("fields", JSONArray(JsonSerializers.formFieldsToJson(f.fields)))
  }

  private fun reportToJson(r: ReportDefinition): JSONObject = JSONObject().apply {
    put("id", r.id)
    put("name", r.name)
    put("description", r.description)
    put("databaseId", r.databaseId)
    put("tableName", r.tableName)
    put("configJson", JsonSerializers.reportConfigToJson(r))
  }

  private fun attachChecksum(obj: JSONObject): String {
    val raw = obj.toString(2)
    val digest = MessageDigest.getInstance("SHA-256")
      .digest(raw.toByteArray(Charsets.UTF_8))
      .joinToString("") { "%02x".format(it) }
    obj.put("checksumSha256", digest.take(16))
    return obj.toString(2)
  }
}
