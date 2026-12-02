package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** DAO для реактивного наблюдения (Flow) и CRUD-операций над метаданными приложения в Room. */
@Dao
interface WhmMetadataDao {
  @Query("SELECT * FROM database_profiles ORDER BY createdAt ASC")
  fun observeDatabases(): Flow<List<DatabaseProfileEntity>>

  @Query("SELECT * FROM database_profiles")
  suspend fun getDatabasesSnapshot(): List<DatabaseProfileEntity>

  @Query("SELECT * FROM database_profiles WHERE id = :id LIMIT 1")
  suspend fun getDatabaseById(id: String): DatabaseProfileEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertDatabase(entity: DatabaseProfileEntity)

  @Query("DELETE FROM database_profiles WHERE id = :id")
  suspend fun deleteDatabase(id: String)

  @Query("SELECT * FROM form_definitions ORDER BY updatedAt DESC")
  fun observeForms(): Flow<List<FormEntity>>

  @Query("SELECT * FROM form_definitions")
  suspend fun getFormsSnapshot(): List<FormEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertForm(entity: FormEntity)

  @Query("DELETE FROM form_definitions WHERE id = :id")
  suspend fun deleteForm(id: String)

  @Query("SELECT * FROM css_schemas ORDER BY updatedAt DESC")
  fun observeCssSchemas(): Flow<List<CssSchemaEntity>>

  @Query("SELECT * FROM css_schemas")
  suspend fun getCssSchemasSnapshot(): List<CssSchemaEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertCssSchema(entity: CssSchemaEntity)

  @Query("DELETE FROM css_schemas WHERE id = :id")
  suspend fun deleteCssSchema(id: String)

  @Query("SELECT * FROM report_definitions ORDER BY updatedAt DESC")
  fun observeReports(): Flow<List<ReportEntity>>

  @Query("SELECT * FROM report_definitions")
  suspend fun getReportsSnapshot(): List<ReportEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertReport(entity: ReportEntity)

  @Query("DELETE FROM report_definitions WHERE id = :id")
  suspend fun deleteReport(id: String)

  @Query("SELECT * FROM table_relationships")
  fun observeRelationships(): Flow<List<RelationshipEntity>>

  @Query("SELECT * FROM table_relationships WHERE databaseId = :dbId")
  suspend fun getRelationshipsForDb(dbId: String): List<RelationshipEntity>

  @Query("SELECT * FROM table_relationships")
  suspend fun getRelationshipsSnapshot(): List<RelationshipEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertRelationship(entity: RelationshipEntity)

  @Query("DELETE FROM table_relationships WHERE id = :id")
  suspend fun deleteRelationship(id: String)

  @Query("DELETE FROM table_relationships WHERE databaseId = :dbId")
  suspend fun deleteRelationshipsForDb(dbId: String)

  @Query("SELECT * FROM printer_profiles ORDER BY isDefault DESC, name ASC")
  fun observePrinters(): Flow<List<PrinterProfileEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertPrinter(entity: PrinterProfileEntity)

  @Query("DELETE FROM printer_profiles WHERE id = :id")
  suspend fun deletePrinter(id: String)

  @Query("SELECT * FROM installed_addons ORDER BY installedAt DESC")
  fun observeInstalledAddons(): Flow<List<InstalledAddonEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertInstalledAddon(entity: InstalledAddonEntity)

  @Query("DELETE FROM installed_addons WHERE packageId = :packageId")
  suspend fun deleteInstalledAddon(packageId: String)
}
