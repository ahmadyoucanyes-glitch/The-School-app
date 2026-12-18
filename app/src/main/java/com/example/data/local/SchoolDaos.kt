package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SchoolDataDao {
  // --- Students (STD) ---
  @Query("SELECT * FROM local_students WHERE schoolId = :schoolId ORDER BY updatedAtMillis DESC")
  fun observeStudents(schoolId: String): Flow<List<LocalStudentEntity>>

  @Query("SELECT * FROM local_students WHERE schoolId = :schoolId")
  suspend fun getStudentsSnapshot(schoolId: String): List<LocalStudentEntity>

  @Query("SELECT * FROM local_students WHERE id = :id LIMIT 1")
  suspend fun getStudentById(id: String): LocalStudentEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertStudent(item: LocalStudentEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertStudents(items: List<LocalStudentEntity>)

  @Query("DELETE FROM local_students WHERE schoolId = :schoolId AND syncState = 'SYNCED' AND id NOT IN (:activeIds)")
  suspend fun pruneSyncedStudentsNotIn(schoolId: String, activeIds: List<String>)

  @Query("DELETE FROM local_students WHERE schoolId = :schoolId AND syncState = 'SYNCED'")
  suspend fun clearAllSyncedStudents(schoolId: String)

  // --- Student Billing Profiles (FIN - Accountant isolation) ---
  @Query("SELECT * FROM local_student_billing WHERE schoolId = :schoolId ORDER BY updatedAtMillis DESC")
  fun observeBillingProfiles(schoolId: String): Flow<List<LocalStudentBillingEntity>>

  @Query("SELECT * FROM local_student_billing WHERE schoolId = :schoolId")
  suspend fun getBillingSnapshot(schoolId: String): List<LocalStudentBillingEntity>

  @Query("SELECT * FROM local_student_billing WHERE id = :id LIMIT 1")
  suspend fun getBillingById(id: String): LocalStudentBillingEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertBillingProfile(item: LocalStudentBillingEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertBillingProfiles(items: List<LocalStudentBillingEntity>)

  // --- Classes (ADM / STD / TCH) ---
  @Query("SELECT * FROM local_classes WHERE schoolId = :schoolId ORDER BY gradeName ASC, sectionName ASC")
  fun observeClasses(schoolId: String): Flow<List<LocalClassEntity>>

  @Query("SELECT * FROM local_classes WHERE schoolId = :schoolId")
  suspend fun getClassesSnapshot(schoolId: String): List<LocalClassEntity>

  @Query("SELECT * FROM local_classes WHERE id = :id LIMIT 1")
  suspend fun getClassById(id: String): LocalClassEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertClass(item: LocalClassEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertClasses(items: List<LocalClassEntity>)

  // --- Members (ADM / TCH) ---
  @Query("SELECT * FROM local_members WHERE schoolId = :schoolId ORDER BY role ASC")
  fun observeMembers(schoolId: String): Flow<List<LocalMemberEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertMembers(items: List<LocalMemberEntity>)

  // --- Attendance (ATT - student attendance only) ---
  @Query("SELECT * FROM local_attendance WHERE schoolId = :schoolId ORDER BY updatedAtMillis DESC")
  fun observeAttendance(schoolId: String): Flow<List<LocalAttendanceEntity>>

  @Query("SELECT * FROM local_attendance WHERE schoolId = :schoolId")
  suspend fun getAttendanceSnapshot(schoolId: String): List<LocalAttendanceEntity>

  @Query("SELECT * FROM local_attendance WHERE id = :id LIMIT 1")
  suspend fun getAttendanceById(id: String): LocalAttendanceEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAttendance(item: LocalAttendanceEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAttendances(items: List<LocalAttendanceEntity>)

  // --- Grades (GRD) ---
  @Query("SELECT * FROM local_grades WHERE schoolId = :schoolId ORDER BY updatedAtMillis DESC")
  fun observeGrades(schoolId: String): Flow<List<LocalGradeEntity>>

  @Query("SELECT * FROM local_grades WHERE schoolId = :schoolId")
  suspend fun getGradesSnapshot(schoolId: String): List<LocalGradeEntity>

  @Query("SELECT * FROM local_grades WHERE id = :id LIMIT 1")
  suspend fun getGradeById(id: String): LocalGradeEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertGrade(item: LocalGradeEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertGrades(items: List<LocalGradeEntity>)

  // --- Calendar Events (CAL) ---
  @Query("SELECT * FROM local_calendar_events WHERE schoolId = :schoolId ORDER BY dateIso ASC, timeSlot ASC")
  fun observeCalendarEvents(schoolId: String): Flow<List<LocalCalendarEventEntity>>

  @Query("SELECT * FROM local_calendar_events WHERE schoolId = :schoolId")
  suspend fun getCalendarSnapshot(schoolId: String): List<LocalCalendarEventEntity>

  @Query("SELECT * FROM local_calendar_events WHERE id = :id LIMIT 1")
  suspend fun getCalendarById(id: String): LocalCalendarEventEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertCalendarEvent(item: LocalCalendarEventEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertCalendarEvents(items: List<LocalCalendarEventEntity>)

  // --- Finance Records (FIN) ---
  @Query("SELECT * FROM local_finance_records WHERE schoolId = :schoolId ORDER BY updatedAtMillis DESC")
  fun observeFinanceRecords(schoolId: String): Flow<List<LocalFinanceEntity>>

  @Query("SELECT * FROM local_finance_records WHERE schoolId = :schoolId")
  suspend fun getFinanceSnapshot(schoolId: String): List<LocalFinanceEntity>

  @Query("SELECT * FROM local_finance_records WHERE id = :id LIMIT 1")
  suspend fun getFinanceById(id: String): LocalFinanceEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertFinanceRecord(item: LocalFinanceEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertFinanceRecords(items: List<LocalFinanceEntity>)

  // --- Educational Materials (EDU) ---
  @Query("SELECT * FROM local_edu_materials WHERE schoolId = :schoolId ORDER BY updatedAtMillis DESC")
  fun observeEduMaterials(schoolId: String): Flow<List<LocalEduMaterialEntity>>

  @Query("SELECT * FROM local_edu_materials WHERE schoolId = :schoolId")
  suspend fun getEduSnapshot(schoolId: String): List<LocalEduMaterialEntity>

  @Query("SELECT * FROM local_edu_materials WHERE id = :id LIMIT 1")
  suspend fun getEduById(id: String): LocalEduMaterialEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertEduMaterial(item: LocalEduMaterialEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertEduMaterials(items: List<LocalEduMaterialEntity>)

  // --- Digital Office Phase-1 (DSO) ---
  @Query("SELECT * FROM local_digital_office_docs WHERE schoolId = :schoolId ORDER BY updatedAtMillis DESC")
  fun observeDigitalOfficeDocs(schoolId: String): Flow<List<LocalDigitalOfficeDocEntity>>

  @Query("SELECT * FROM local_digital_office_docs WHERE schoolId = :schoolId")
  suspend fun getDigitalOfficeSnapshot(schoolId: String): List<LocalDigitalOfficeDocEntity>

  @Query("SELECT * FROM local_digital_office_docs WHERE id = :id LIMIT 1")
  suspend fun getDigitalOfficeById(id: String): LocalDigitalOfficeDocEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertDigitalOfficeDoc(item: LocalDigitalOfficeDocEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertDigitalOfficeDocs(items: List<LocalDigitalOfficeDocEntity>)

  // --- Audit Logs (ANA / Activity Log) ---
  @Query("SELECT * FROM local_audit_logs WHERE schoolId = :schoolId ORDER BY timestampMillis DESC LIMIT 120")
  fun observeAuditLogs(schoolId: String): Flow<List<LocalAuditLogEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAuditLogs(items: List<LocalAuditLogEntity>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAuditLog(item: LocalAuditLogEntity)

  // --- Tenant Safety Wipe (on school/account switch) ---
  @Query("DELETE FROM local_students WHERE schoolId != :keepSchoolId")
  suspend fun purgeOtherSchoolStudents(keepSchoolId: String)

  @Query("DELETE FROM local_student_billing WHERE schoolId != :keepSchoolId")
  suspend fun purgeOtherSchoolBilling(keepSchoolId: String)

  @Query("DELETE FROM local_classes WHERE schoolId != :keepSchoolId")
  suspend fun purgeOtherSchoolClasses(keepSchoolId: String)

  @Query("DELETE FROM local_members WHERE schoolId != :keepSchoolId")
  suspend fun purgeOtherSchoolMembers(keepSchoolId: String)

  @Query("DELETE FROM local_attendance WHERE schoolId != :keepSchoolId")
  suspend fun purgeOtherSchoolAttendance(keepSchoolId: String)

  @Query("DELETE FROM local_grades WHERE schoolId != :keepSchoolId")
  suspend fun purgeOtherSchoolGrades(keepSchoolId: String)

  @Query("DELETE FROM local_calendar_events WHERE schoolId != :keepSchoolId")
  suspend fun purgeOtherSchoolCalendar(keepSchoolId: String)

  @Query("DELETE FROM local_finance_records WHERE schoolId != :keepSchoolId")
  suspend fun purgeOtherSchoolFinance(keepSchoolId: String)

  @Query("DELETE FROM local_edu_materials WHERE schoolId != :keepSchoolId")
  suspend fun purgeOtherSchoolEdu(keepSchoolId: String)

  @Query("DELETE FROM local_digital_office_docs WHERE schoolId != :keepSchoolId")
  suspend fun purgeOtherSchoolDso(keepSchoolId: String)

  @Query("DELETE FROM local_audit_logs WHERE schoolId != :keepSchoolId")
  suspend fun purgeOtherSchoolAudits(keepSchoolId: String)
}

@Dao
interface SyncQueueDao {
  @Query("SELECT * FROM sync_outbox WHERE schoolId = :schoolId AND status != 'DONE' ORDER BY createdAtMillis ASC")
  fun observeActiveOutbox(schoolId: String): Flow<List<SyncOutboxEntity>>

  @Query(
    """
    SELECT * FROM sync_outbox
    WHERE schoolId = :schoolId
      AND status IN ('PENDING', 'RETRY_WAIT')
      AND nextRetryAtMillis <= :nowMillis
    ORDER BY createdAtMillis ASC
    LIMIT :limit
    """
  )
  suspend fun getReadyBatch(schoolId: String, nowMillis: Long, limit: Int): List<SyncOutboxEntity>

  @Query("SELECT COUNT(*) FROM sync_outbox WHERE schoolId = :schoolId AND status IN ('PENDING', 'RETRY_WAIT', 'IN_FLIGHT')")
  fun observePendingCount(schoolId: String): Flow<Int>

  @Query("SELECT COUNT(*) FROM sync_outbox WHERE schoolId = :schoolId AND status = 'FAILED_AUTH'")
  fun observeFailedCount(schoolId: String): Flow<Int>

  @Query("SELECT * FROM sync_outbox WHERE outboxId = :outboxId LIMIT 1")
  suspend fun getOutboxById(outboxId: String): SyncOutboxEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertOutbox(item: SyncOutboxEntity)

  @Query("DELETE FROM sync_outbox WHERE outboxId = :outboxId")
  suspend fun deleteOutbox(outboxId: String)

  // Reset any IN_FLIGHT leftover from process death back to PENDING
  @Query("UPDATE sync_outbox SET status = 'PENDING' WHERE schoolId = :schoolId AND status = 'IN_FLIGHT'")
  suspend fun recoverInFlight(schoolId: String)

  @Query(
    """
    SELECT COUNT(*) FROM sync_outbox
    WHERE schoolId = :schoolId
      AND entityCollection = :collection
      AND entityId = :entityId
      AND status IN ('PENDING', 'RETRY_WAIT', 'IN_FLIGHT')
      AND operation != 'CREATE'
    """
  )
  suspend fun countPendingUpdatesForEntity(schoolId: String, collection: String, entityId: String): Int

  @Query("DELETE FROM sync_outbox WHERE schoolId != :keepSchoolId")
  suspend fun purgeOtherSchoolOutbox(keepSchoolId: String)

  @Query("DELETE FROM sync_conflicts WHERE schoolId != :keepSchoolId")
  suspend fun purgeOtherSchoolConflicts(keepSchoolId: String)

  // --- Conflicts ---
  @Query("SELECT * FROM sync_conflicts WHERE schoolId = :schoolId AND resolved = 0 ORDER BY createdAtMillis DESC")
  fun observeOpenConflicts(schoolId: String): Flow<List<SyncConflictEntity>>

  @Query("SELECT * FROM sync_conflicts WHERE conflictId = :conflictId LIMIT 1")
  suspend fun getConflictById(conflictId: String): SyncConflictEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertConflict(conflict: SyncConflictEntity)
}
