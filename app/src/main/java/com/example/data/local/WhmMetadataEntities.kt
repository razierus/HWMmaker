package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "database_profiles")
data class DatabaseProfileEntity(
  @PrimaryKey val id: String,
  val name: String,
  val description: String,
  val sourceType: String,
  val sqliteFileName: String,
  val remoteUrl: String,
  val authHeader: String,
  val remoteResourcePath: String,
  val lastSyncAt: Long,
  val createdAt: Long,
)

@Entity(tableName = "form_definitions")
data class FormEntity(
  @PrimaryKey val id: String,
  val name: String,
  val description: String,
  val databaseId: String,
  val tableName: String,
  val cssSchemaId: String,
  val fieldsJson: String,
  val updatedAt: Long,
)

@Entity(tableName = "css_schemas")
data class CssSchemaEntity(
  @PrimaryKey val id: String,
  val name: String,
  val description: String,
  val cssCode: String,
  val updatedAt: Long,
)

@Entity(tableName = "report_definitions")
data class ReportEntity(
  @PrimaryKey val id: String,
  val name: String,
  val description: String,
  val databaseId: String,
  val tableName: String,
  val configJson: String,
  val updatedAt: Long,
)

@Entity(tableName = "table_relationships")
data class RelationshipEntity(
  @PrimaryKey val id: String,
  val databaseId: String,
  val fromTable: String,
  val fromColumn: String,
  val toTable: String,
  val toColumn: String,
  val cardinality: String,
)

@Entity(tableName = "printer_profiles")
data class PrinterProfileEntity(
  @PrimaryKey val id: String,
  val name: String,
  val host: String,
  val port: Int,
  val protocol: String,
  val isDefault: Boolean,
)

@Entity(tableName = "installed_addons")
data class InstalledAddonEntity(
  @PrimaryKey val packageId: String,
  val name: String,
  val version: String,
  val author: String,
  val description: String,
  val packageType: String,
  val targetDatabaseId: String,
  val targetTableName: String,
  val installedAt: Long,
  val rawPackageJson: String,
)
