package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object SyncState {
  const val SYNCED = "SYNCED"
  const val PENDING_CREATE = "PENDING_CREATE"
  const val PENDING_UPDATE = "PENDING_UPDATE"
  const val CONFLICT = "CONFLICT"
}

object OutboxStatus {
  const val PENDING = "PENDING"
  const val IN_FLIGHT = "IN_FLIGHT"
  const val RETRY_WAIT = "RETRY_WAIT"
  const val CONFLICT = "CONFLICT"
  const val FAILED_AUTH = "FAILED_AUTH"
  const val DONE = "DONE"
}

@Entity(
  tableName = "local_students",
  indices = [Index(value = ["schoolId", "classId"]), Index(value = ["schoolId", "syncState"])],
)
data class LocalStudentEntity(
  @PrimaryKey val id: String,
  val schoolId: String,
  val classId: String,
  val fullName: String,
  val status: String,
  val version: Long,
  val updatedByUid: String,
  val syncState: String,
  val updatedAtMillis: Long,
)

@Entity(
  tableName = "local_student_billing",
  indices = [Index(value = ["schoolId", "feeStatus"])],
)
data class LocalStudentBillingEntity(
  @PrimaryKey val id: String,
  val schoolId: String,
  val studentId: String,
  val displayName: String,
  val gradeLabel: String,
  val feeStatus: String,
  val balanceIqd: Double,
  val version: Long,
  val updatedByUid: String,
  val syncState: String,
  val updatedAtMillis: Long,
)

@Entity(
  tableName = "local_classes",
  indices = [Index(value = ["schoolId"])],
)
data class LocalClassEntity(
  @PrimaryKey val id: String,
  val schoolId: String,
  val classId: String,
  val gradeName: String,
  val sectionName: String,
  val version: Long,
  val syncState: String,
  val updatedAtMillis: Long,
)

@Entity(
  tableName = "local_members",
  indices = [Index(value = ["schoolId", "role"])],
)
data class LocalMemberEntity(
  @PrimaryKey val id: String,
  val uid: String,
  val schoolId: String,
  val role: String,
  val isActive: Boolean,
  val assignedClassIdsCsv: String,
  val assignedSubjectsCsv: String,
  val version: Long,
  val updatedAtMillis: Long,
)

@Entity(
  tableName = "local_attendance",
  indices = [Index(value = ["schoolId", "classId", "dateIso"])],
)
data class LocalAttendanceEntity(
  @PrimaryKey val id: String,
  val schoolId: String,
  val classId: String,
  val studentId: String,
  val studentName: String,
  val dateIso: String,
  val state: String,
  val recordedByUid: String,
  val version: Long,
  val syncState: String,
  val updatedAtMillis: Long,
)

@Entity(
  tableName = "local_grades",
  indices = [Index(value = ["schoolId", "classId", "subject"])],
)
data class LocalGradeEntity(
  @PrimaryKey val id: String,
  val schoolId: String,
  val studentId: String,
  val studentName: String,
  val classId: String,
  val subject: String,
  val teacherUid: String,
  val score: Double,
  val isApproved: Boolean,
  val reviewNote: String,
  val version: Long,
  val updatedByUid: String,
  val syncState: String,
  val updatedAtMillis: Long,
)

@Entity(
  tableName = "local_calendar_events",
  indices = [Index(value = ["schoolId", "dateIso"])],
)
data class LocalCalendarEventEntity(
  @PrimaryKey val id: String,
  val schoolId: String,
  val title: String,
  val eventType: String,
  val dateIso: String,
  val timeSlot: String,
  val classId: String,
  val createdByUid: String,
  val version: Long,
  val syncState: String,
  val updatedAtMillis: Long,
)

@Entity(
  tableName = "local_finance_records",
  indices = [Index(value = ["schoolId", "type"])],
)
data class LocalFinanceEntity(
  @PrimaryKey val id: String,
  val schoolId: String,
  val type: String,
  val amountIqd: Double,
  val category: String,
  val description: String,
  val isApproved: Boolean,
  val approvedByUid: String,
  val createdByUid: String,
  val version: Long,
  val syncState: String,
  val updatedAtMillis: Long,
)

@Entity(
  tableName = "local_edu_materials",
  indices = [Index(value = ["schoolId", "classId", "subject"])],
)
data class LocalEduMaterialEntity(
  @PrimaryKey val id: String,
  val schoolId: String,
  val teacherUid: String,
  val classId: String,
  val subject: String,
  val materialType: String,
  val title: String,
  val body: String,
  val isSchoolWide: Boolean,
  val status: String,
  val version: Long,
  val updatedByUid: String,
  val syncState: String,
  val updatedAtMillis: Long,
)

@Entity(
  tableName = "local_digital_office_docs",
  indices = [Index(value = ["schoolId", "docType"])],
)
data class LocalDigitalOfficeDocEntity(
  @PrimaryKey val id: String,
  val schoolId: String,
  val docType: String,
  val category: String,
  val refNumber: String,
  val title: String,
  val body: String,
  val counterparty: String,
  val trackingStatus: String,
  val isCircular: Boolean,
  val createdByUid: String,
  val version: Long,
  val syncState: String,
  val updatedAtMillis: Long,
)

@Entity(
  tableName = "local_audit_logs",
  indices = [Index(value = ["schoolId", "timestampMillis"])],
)
data class LocalAuditLogEntity(
  @PrimaryKey val id: String,
  val schoolId: String,
  val actorUid: String,
  val actorName: String,
  val actorRole: String,
  val actionType: String,
  val targetCollection: String,
  val targetId: String,
  val outcome: String,
  val summary: String,
  val timestampMillis: Long,
  val isServerConfirmed: Boolean,
)

@Entity(
  tableName = "sync_outbox",
  indices = [Index(value = ["schoolId", "status", "createdAtMillis"])],
)
data class SyncOutboxEntity(
  @PrimaryKey val outboxId: String,
  val schoolId: String,
  val actorUid: String,
  val actorRole: String,
  val actorName: String,
  val entityCollection: String,
  val entityId: String,
  val operation: String,
  val expectedVersion: Long,
  val payloadJson: String,
  val auditId: String,
  val auditSummary: String,
  val status: String,
  val retryCount: Int,
  val nextRetryAtMillis: Long,
  val lastError: String?,
  val createdAtMillis: Long,
  val updatedAtMillis: Long,
)

@Entity(
  tableName = "sync_conflicts",
  indices = [Index(value = ["schoolId", "resolved"])],
)
data class SyncConflictEntity(
  @PrimaryKey val conflictId: String,
  val schoolId: String,
  val outboxId: String,
  val entityCollection: String,
  val entityId: String,
  val localExpectedVersion: Long,
  val serverVersion: Long,
  val localPayloadJson: String,
  val serverPayloadJson: String,
  val summary: String,
  val resolved: Boolean,
  val resolutionChoice: String?,
  val createdAtMillis: Long,
)
