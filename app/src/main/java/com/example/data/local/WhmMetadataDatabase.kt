package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Системная Room-база метаданных WHM Maker (`whm_workbench_meta.db`):
 * хранит профили подключений, формы, CSS-темы, отчёты, связи, принтеры и установленные аддоны.
 */
@Database(
  entities = [
    DatabaseProfileEntity::class,
    FormEntity::class,
    CssSchemaEntity::class,
    ReportEntity::class,
    RelationshipEntity::class,
    PrinterProfileEntity::class,
    InstalledAddonEntity::class,
  ],
  version = 1,
  exportSchema = false,
)
abstract class WhmMetadataDatabase : RoomDatabase() {
  abstract fun whmDao(): WhmMetadataDao

  companion object {
    @Volatile private var INSTANCE: WhmMetadataDatabase? = null

    fun getInstance(context: Context): WhmMetadataDatabase =
      INSTANCE ?: synchronized(this) {
        INSTANCE ?: Room.databaseBuilder(
          context.applicationContext,
          WhmMetadataDatabase::class.java,
          "whm_workbench_meta.db",
        ).build().also { INSTANCE = it }
      }
  }
}
