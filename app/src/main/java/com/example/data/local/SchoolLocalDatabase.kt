package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
  entities =
    [
      LocalStudentEntity::class,
      LocalStudentBillingEntity::class,
      LocalClassEntity::class,
      LocalMemberEntity::class,
      LocalAttendanceEntity::class,
      LocalGradeEntity::class,
      LocalCalendarEventEntity::class,
      LocalFinanceEntity::class,
      LocalEduMaterialEntity::class,
      LocalDigitalOfficeDocEntity::class,
      LocalAuditLogEntity::class,
      SyncOutboxEntity::class,
      SyncConflictEntity::class,
    ],
  version = 1,
  exportSchema = false,
)
abstract class SchoolLocalDatabase : RoomDatabase() {
  abstract fun schoolDataDao(): SchoolDataDao

  abstract fun syncQueueDao(): SyncQueueDao

  companion object {
    @Volatile private var instance: SchoolLocalDatabase? = null

    fun getInstance(context: Context): SchoolLocalDatabase {
      return instance
        ?: synchronized(this) {
          instance
            ?: Room.databaseBuilder(
                context.applicationContext,
                SchoolLocalDatabase::class.java,
                "iraqi_school_platform.db",
              )
              .fallbackToDestructiveMigration(dropAllTables = true)
              .build()
              .also { instance = it }
        }
    }
  }
}
